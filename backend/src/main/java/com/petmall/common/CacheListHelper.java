package com.petmall.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.redisson.api.RBucket;
import org.redisson.api.RKeys;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * 列表查询的 Redis 缓存 + Redisson 锁防击穿（docs/infra/list-pagination-cache-v1.md）。
 *
 * 流程：读缓存 → miss → tryLock → 双重检查 → 查DB → 写缓存；
 * 没拿到锁则短暂等待后重试读缓存，仍 miss 则降级查 DB。
 * Redis 异常一律降级 DB——缓存层绝不能让接口不可用。
 */
@Component
public class CacheListHelper {
    private static final Logger log = LoggerFactory.getLogger(CacheListHelper.class);
    private static final String PREFIX = "petmall:cache:list:";
    private static final String LOCK = "petmall:cache:lock:";
    private static final int TTL_SECONDS = 300;   // 5 分钟

    @Autowired private RedissonClient redisson;
    @Autowired private ObjectMapper objectMapper;

    /** 读缓存，miss 时用 loader 查 DB 并回填。失败一律降级 loader。 */
    public <T> T get(String scope, Map<String, Object> filters, TypeReference<T> type, Supplier<T> loader) {
        String key = key(scope, filters);
        // ① 读缓存
        try {
            RBucket<String> bucket = redisson.getBucket(key);
            String cached = bucket.get();
            if (cached != null) {
                T value = objectMapper.readValue(cached, type);
                log.debug("列表缓存命中 key={}", key);
                return value;
            }
        } catch (Exception e) {
            log.debug("列表缓存读失败，降级DB key={}: {}", key, e.getMessage());
            return loader.get();
        }

        // ② 缓存 miss：抢锁
        RLock lock = redisson.getLock(LOCK + key);
        boolean locked = false;
        try {
            locked = lock.tryLock(3, 10, TimeUnit.SECONDS);
            if (!locked) {
                // 没拿到锁：别人正在查 DB，短暂等待后重试读缓存
                for (int i = 0; i < 3; i++) {
                    Thread.sleep(50L);
                    String cached = redisson.<String>getBucket(key).get();
                    if (cached != null) return objectMapper.readValue(cached, type);
                }
                log.debug("列表缓存等待超时，降级DB key={}", key);
                return loader.get();
            }
            // ③ 双重检查：等锁期间可能已被别的请求回填
            String cached = redisson.<String>getBucket(key).get();
            if (cached != null) return objectMapper.readValue(cached, type);

            // ④ 查 DB + 写缓存
            T value = loader.get();
            int jitter = (int) (Math.random() * 60) - 30;   // ±30秒抖动，防雪崩
            redisson.getBucket(key).set(objectMapper.writeValueAsString(value),
                                        TTL_SECONDS + jitter, TimeUnit.SECONDS);
            log.debug("列表缓存已写 key={} ttl={}s", key, TTL_SECONDS + jitter);
            return value;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return loader.get();
        } catch (Exception e) {
            log.debug("列表缓存层异常，降级DB key={}: {}", key, e.getMessage());
            return loader.get();
        } finally {
            if (locked && lock.isHeldByCurrentThread()) lock.unlock();
        }
    }

    /** 按前缀批量失效缓存（SCAN，不用 KEYS 阻塞 Redis）。 */
    public void invalidate(String scope) {
        try {
            RKeys keys = redisson.getKeys();
            Iterable<String> found = keys.getKeysByPattern(PREFIX + scope + ":*");
            List<String> batch = new ArrayList<>();
            for (String k : found) {
                batch.add(k);
                if (batch.size() >= 100) {
                    keys.delete(batch.toArray(new String[0]));
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) keys.delete(batch.toArray(new String[0]));
            log.info("列表缓存已失效 scope={}", scope);
        } catch (Exception e) {
            log.debug("列表缓存失效失败 scope={}: {}", scope, e.getMessage());
        }
    }

    /**
     * 事务提交后再失效。服务层改完数据通常还在事务里，若在这里立即删缓存，
     * 并发读可能在提交前又把旧数据回填，缓存就带着旧状态再活 5 分钟
     * （表现就是"付了款刷新还是待支付"）。放在 afterCommit 里删，读到的必然是提交后的数据。
     * 无事务时立即失效。
     */
    public void invalidateAfterCommit(String scope) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    invalidate(scope);
                }
            });
            return;
        }
        invalidate(scope);
    }

    /** 参数规范化：按 key 排序后拼接，MD5 作为 key 的一部分。 */
    private String key(String scope, Map<String, Object> filters) {
        StringBuilder sb = new StringBuilder(scope).append("|");
        if (filters != null) {
            filters.entrySet().stream()
                   .sorted(Map.Entry.comparingByKey())
                   .forEach(e -> sb.append(e.getKey()).append('=').append(e.getValue()).append('|'));
        }
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(sb.toString().getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format("%02x", b & 0xff));
            return PREFIX + scope + ":" + hex.substring(0, 16);
        } catch (Exception e) {
            return PREFIX + scope + ":" + Integer.toHexString(sb.toString().hashCode());
        }
    }
}
