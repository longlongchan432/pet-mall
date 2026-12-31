package com.petmall.service.impl;

import com.petmall.service.AuthService;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

/**
 * 认证 Redis 操作（设计文档 docs/account/auth-redis-optimization-v1.md）。
 *
 * <p>所有方法都不抛异常：Redis 是安全增强依赖，故障时降级放行，
 * 不能因为缓存挂了就把全部用户挡在门外。</p>
 */
@Service
public class AuthServiceImpl implements AuthService {
    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);

    private static final String PREFIX = "petmall:auth:";
    private static final String FAIL = PREFIX + "fail:";
    private static final String LOCK = PREFIX + "lock:";
    private static final String VER = PREFIX + "ver:";

    @Autowired
    private RedissonClient redisson;

    @Value("${auth.login.max-fail:5}")
    private int maxFail;

    @Value("${auth.login.lock-minutes:30}")
    private int lockMinutes;

    @Value("${auth.login.fail-window-minutes:15}")
    private int failWindowMinutes;

    private String dimension(String ip, String username) {
        return (ip == null ? "unknown" : ip) + ":" + (username == null ? "unknown" : username);
    }

    @Override
    public boolean isLocked(String ip, String username) {
        try {
            RBucket<String> bucket = redisson.getBucket(LOCK + dimension(ip, username));
            return bucket.isExists();
        } catch (Exception e) {
            log.warn("Redis 不可用，登录锁定检查降级: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public boolean recordFailure(String ip, String username) {
        try {
            String d = dimension(ip, username);
            RAtomicLong counter = redisson.getAtomicLong(FAIL + d);
            long n = counter.incrementAndGet();
            counter.expire(failWindowMinutes, TimeUnit.MINUTES); // 滑动窗口，防慢慢试
            if (n >= maxFail) {
                RBucket<String> lock = redisson.getBucket(LOCK + d);
                lock.set("1", lockMinutes, TimeUnit.MINUTES);
                counter.delete(); // 锁定期内计数无意义，解锁后重新计
                log.warn("登录爆破锁定 ip={} username={} failures={}", ip, username, n);
                return true;
            }
        } catch (Exception e) {
            log.warn("Redis 不可用，登录失败计数降级: {}", e.getMessage());
        }
        return false;
    }

    @Override
    public void clearFailures(String ip, String username) {
        try {
            String d = dimension(ip, username);
            redisson.getAtomicLong(FAIL + d).delete();
            redisson.getBucket(LOCK + d).delete();
        } catch (Exception e) {
            log.warn("Redis 不可用，登录失败计数清零降级: {}", e.getMessage());
        }
    }

    @Override
    public long getVersion(Long userId) {
        if (userId == null) return 1L;
        try {
            RAtomicLong v = redisson.getAtomicLong(VER + userId);
            if (!v.isExists()) {
                v.set(1L);
                v.expire(30, TimeUnit.DAYS);
                return 1L;
            }
            return v.get();
        } catch (Exception e) {
            log.warn("Redis 不可用，token 版本号无法读取（返回 -1 让拦截器放行）: {}", e.getMessage());
            return -1L;
        }
    }

    @Override
    public void bumpVersion(Long userId) {
        if (userId == null) return;
        try {
            RAtomicLong v = redisson.getAtomicLong(VER + userId);
            if (!v.isExists()) v.set(1L);
            v.incrementAndGet();
            v.expire(30, TimeUnit.DAYS);
        } catch (Exception e) {
            log.error("Redis 不可用，token 版本号自增失败 userId={}: {}", userId, e.getMessage());
        }
    }
}
