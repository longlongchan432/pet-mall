package com.petmall.service.impl;

import com.petmall.dto.SeckillUpdateRequest;
import com.petmall.entity.Order;
import com.petmall.entity.OrderItem;
import com.petmall.entity.SeckillActivity;
import com.petmall.entity.SeckillDlq;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.ProductMapper;
import com.petmall.mapper.SeckillActivityMapper;
import com.petmall.mapper.SeckillOpsMapper;
import com.petmall.service.OrderService;
import com.petmall.service.SeckillService;
import org.redisson.api.*;
import org.redisson.api.stream.StreamAddArgs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * 秒杀：Redis 原子抢占 + 库存预扣 + Redis Stream 异步落库（P2）。
 *
 * <p>P1 是同步落库；P2 把建单挪到消费者：
 * <ol>
 *   <li>buy()：抢资格 → 扣 Redis 库存 → 写 result 占位 → XADD 消息 → 返回 QUEUED；</li>
 *   <li>consumePendingOrders()：XREADGROUP 读新消息 + XAUTOCLAIM 认领超时消息，
 *       逐条加锁、幂等校验后调 createOrder()（DB 库存条件更新是第二道门）。</li>
 * </ol>
 *
 * <p>一致性：DB 是库存最终真相源；任何一步失败用 Lua 原子回滚（删 claim + 回补 Redis 库存）。
 * 三层幂等：claim.putIfAbsent（接口层）→ result 终态（消息层）→ uk_user_activity（DB 层）。
 */
@Service
public class SeckillServiceImpl implements SeckillService {
    private static final Logger log = LoggerFactory.getLogger(SeckillServiceImpl.class);

    private static final String PREFIX = "petmall:seckill:";
    private static final String CLAIM = PREFIX + "claim:";
    private static final String STOCK = PREFIX + "stock:";
    private static final String INIT = PREFIX + "init:";
    private static final String RESULT = PREFIX + "result:";
    private static final String ACTIVITY = PREFIX + "activity:";
    private static final String WINNERS = PREFIX + "winners:";
    private static final String STREAM = PREFIX + "stream";
    private static final String GROUP = PREFIX + "group";
    private static final String CONSUMER = "seckill-consumer-1";

    /** 回滚 Lua：ARGV[1]=1 时回补库存，然后删 claim（原子）。 */
    private static final String ROLLBACK_LUA =
            "if redis.call('EXISTS', KEYS[1]) == 1 then " +
            "  if ARGV[1] == '1' then redis.call('INCR', KEYS[2]) end " +
            "  return redis.call('DEL', KEYS[1]) " +
            "else return 0 end";

    @Autowired private RedissonClient redisson;
    @Autowired private SeckillActivityMapper activityMapper;
    @Autowired private ProductMapper productMapper;
    @Autowired private OrderMapper orderMapper;
    @Autowired private OrderService orderService;
    @Autowired private SeckillOpsMapper opsMapper;

    @Override
    public boolean initActivity(Long activityId) {
        SeckillActivity act = activityMapper.selectById(activityId);
        if (act == null) {
            throw new RuntimeException("活动不存在");
        }
        RLock lock = redisson.getLock(PREFIX + "init-lock:" + activityId);
        try {
            lock.lock(10, TimeUnit.SECONDS);
            RMapCache<String, String> initMap = redisson.getMapCache(INIT + activityId);
            if (initMap.putIfAbsent("done", "1", 7, TimeUnit.DAYS) != null) {
                return false;
            }
            redisson.getAtomicLong(STOCK + activityId).set(act.getStock());
            RMapCache<String, String> meta = redisson.getMapCache(ACTIVITY + activityId);
            meta.put("productId", String.valueOf(act.getProductId()));
            meta.put("total", String.valueOf(act.getStock()));
            meta.put("status", String.valueOf(act.getStatus()));
            // §13 性能优化：时间也写进 Redis，buy() 不再查 DB 判断活动时间
            meta.put("startTime", String.valueOf(act.getStartTime().getTime()));
            meta.put("endTime", String.valueOf(act.getEndTime().getTime()));
            // P2：确保消费组存在（stream 不存在时自动创建）
            RStream<String, String> stream = redisson.getStream(STREAM);
            try {
                stream.createGroup(GROUP);
            } catch (Exception ignored) {
                // 组已存在，正常
            }
            log.info("秒杀活动初始化完成 actId={} stock={}", activityId, act.getStock());
            return true;
        } finally {
            lock.unlock();
        }
    }

    @Override
    public Map<String, Object> buy(Long activityId, Long userId) {
        long now = System.currentTimeMillis();

        // ── §13 快速拒绝：只读 Redis，不查 DB、不写任何 key ────────
        RMapCache<String, String> claim = redisson.getMapCache(CLAIM + activityId + ":" + userId);
        if (claim.isExists()) {
            return fail("每人限购一次");           // 1 次 Redis，语义优先
        }
        RAtomicLong stock = redisson.getAtomicLong(STOCK + activityId);
        if (!stock.isExists() || stock.get() <= 0) {
            return fail("已抢完");                 // 1 次 Redis，挡掉绝大多数后来者
        }

        // ── 活动信息：优先读 Redis 元数据，未初始化时回退 DB ──────
        SeckillActivity act = activityFromRedis(activityId);
        if (act == null) {
            act = activityMapper.selectById(activityId);
        }
        if (act == null || act.getStatus() == null || act.getStatus() != 1
                || now < act.getStartTime().getTime() || now > act.getEndTime().getTime()) {
            return fail("活动未开始或已结束");
        }

        // ① 原子抢占资格（并发临界点仍需它兜底）
        long claimTtl = Math.max(60, (act.getEndTime().getTime() - now) / 1000 + 600);
        if (claim.putIfAbsent("status", "CLAIMED", claimTtl, TimeUnit.SECONDS) != null) {
            return fail("每人限购一次");
        }
        claim.put("claimTime", String.valueOf(now), claimTtl, TimeUnit.SECONDS);

        boolean stockTaken = false;
        String messageId = UUID.randomUUID().toString().replace("-", "");
        try {
            // ② 原子扣库存（最终防线：快速检查通过后仍可能被别人抢走）
            if (stock.decrementAndGet() < 0) {
                stock.incrementAndGet();
                rollback(claim, activityId, false);
                return fail("已抢完");
            }
            stockTaken = true;

            // ③ result 占位（前端轮询用）
            RMapCache<String, String> result = redisson.getMapCache(RESULT + messageId);
            result.put("status", "QUEUED", 2, TimeUnit.HOURS);
            result.put("claimTime", String.valueOf(now), 2, TimeUnit.HOURS);
            claim.put("messageId", messageId, claimTtl, TimeUnit.SECONDS);

            // ④ 发 Stream 消息（P2：不再同步建单）
            RStream<String, String> stream = redisson.getStream(STREAM);
            // MAXLEN ~ 10000：近似裁剪，防止 ACK 后的消息永久堆积撑爆 Redis 内存（§5.2）
            stream.add(StreamAddArgs.entries(
                    "uid", String.valueOf(userId),
                    "actId", String.valueOf(activityId),
                    "msgId", messageId)
                    .trim(org.redisson.api.stream.TrimStrategy.MAXLEN, 10000));

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("status", "QUEUED");
            data.put("messageId", messageId);
            return data;
        } catch (Exception e) {
            log.warn("秒杀抢购失败 actId={} uid={}: {}", activityId, userId, e.getMessage());
            rollback(claim, activityId, stockTaken);
            markFailed(messageId, e.getMessage() != null ? e.getMessage() : "系统繁忙");
            return fail(e.getMessage() != null ? e.getMessage() : "系统繁忙，请重试");
        }
    }

    /**
     * 消费 Stream：新消息 + 超时认领。每 200ms 一轮，每条最多 20 条，避免长事务。
     */
    @Override
    @Scheduled(initialDelay = 2_000L, fixedDelay = 200L)
    public int consumePendingOrders() {
        RStream<String, String> stream = redisson.getStream(STREAM);
        // 组可能还没初始化（活动未创建），跳过本轮
        try {
            stream.createGroup(GROUP);
        } catch (Exception ignored) {
            // 组已存在
        }
        int processed = 0;

        // 1) 新消息
        Map<StreamMessageId, Map<String, String>> fresh =
                stream.readGroup(GROUP, CONSUMER, 20, StreamMessageId.NEVER_DELIVERED);
        if (fresh != null) {
            for (Map.Entry<StreamMessageId, Map<String, String>> e : fresh.entrySet()) {
                if (processOne(stream, e.getKey(), e.getValue())) processed++;
            }
        }

        // 2) XAUTOCLAIM：消费者崩溃后 60 秒认领其 pending 消息
        try {
            AutoClaimResult<String, String> claimed =
                    stream.autoClaim(GROUP, CONSUMER, 60, TimeUnit.SECONDS, StreamMessageId.MIN, 20);
            if (claimed != null && claimed.getMessages() != null) {
                for (Map.Entry<StreamMessageId, Map<String, String>> e : claimed.getMessages().entrySet()) {
                    if (processOne(stream, e.getKey(), e.getValue())) processed++;
                }
            }
        } catch (Exception e) {
            log.debug("XAUTOCLAIM 跳过: {}", e.getMessage());
        }
        return processed;
    }

    /** 处理单条消息：终态跳过 → RLock → 二次检查 → 建单 → 回执 → ACK。 */
    private boolean processOne(RStream<String, String> stream, StreamMessageId id, Map<String, String> fields) {
        if (fields == null || fields.get("msgId") == null) {
            stream.ack(GROUP, id); // 脏消息直接丢弃
            return false;
        }
        String messageId = fields.get("msgId");
        RMapCache<String, String> result = redisson.getMapCache(RESULT + messageId);
        String status = result.get("status");
        if ("SUCCESS".equals(status) || "FAILED".equals(status)) {
            stream.ack(GROUP, id); // 消息层幂等
            return false;
        }

        RLock lock = redisson.getLock(PREFIX + "consume:" + messageId);
        try {
            lock.lock(10, TimeUnit.SECONDS);
            status = result.get("status"); // 双重检查：等锁期间可能已被处理
            if ("SUCCESS".equals(status) || "FAILED".equals(status)) {
                stream.ack(GROUP, id);
                return false;
            }

            Long activityId = Long.valueOf(fields.get("actId"));
            Long userId = Long.valueOf(fields.get("uid"));
            SeckillActivity act = activityMapper.selectById(activityId);
            RMapCache<String, String> claim = redisson.getMapCache(CLAIM + activityId + ":" + userId);
            long claimTtl = act != null
                    ? Math.max(60, (act.getEndTime().getTime() - System.currentTimeMillis()) / 1000 + 600)
                    : 3600;

            if (act == null) {
                failAndRollback(result, claim, activityId, userId, "活动不存在", messageId, false);
                stream.ack(GROUP, id);
                return false;
            }

            Order order = new Order();
            order.setActivityId(activityId);
            order.setUserId(userId);
            OrderItem item = new OrderItem();
            item.setProductId(act.getProductId());
            item.setQuantity(1);
            // 秒杀价（NULL 时 createOrder 自动回退到商品原价）
            item.setOverridePrice(act.getSeckillPrice());
            order.setOrderItems(Collections.singletonList(item));

            try {
                Order created = orderService.createOrder(order);
                succeed(result, claim, messageId, created.getOrderNo(), claimTtl);
                redisson.getScoredSortedSet(WINNERS + activityId)
                        .add(System.currentTimeMillis(), userId + ":" + created.getOrderNo());
                stream.ack(GROUP, id);
                log.info("秒杀异步落库成功 msgId={} actId={} uid={} orderNo={}",
                        messageId, activityId, userId, created.getOrderNo());
                return true;
            } catch (DuplicateKeyException dup) {
                // DB 唯一索引生效：用户已有订单 → 幂等成功，不能回补库存（否则库存对不上）
                Order existing = orderMapper.selectByUserAndActivity(userId, activityId);
                String orderNo = existing == null ? "" : existing.getOrderNo();
                succeed(result, claim, messageId, orderNo, claimTtl);
                stream.ack(GROUP, id);
                log.info("秒杀重复消息按幂等成功处理 msgId={} uid={} actId={}", messageId, userId, activityId);
                return false;
            } catch (Exception e) {
                // DB 条件更新（第二道门）失败或库存不足 → 回补 Redis 名额
                failAndRollback(result, claim, activityId, userId,
                        e.getMessage() != null ? e.getMessage() : "落库失败", messageId, true);
                stream.ack(GROUP, id);
                log.warn("秒杀异步落库失败 msgId={} uid={}: {}", messageId, userId, e.getMessage());
                return false;
            }
        } catch (Exception e) {
            log.error("秒杀消费异常 msgId={}: {}", messageId, e.getMessage());
            // 不 ACK，留给 XAUTOCLAIM 重试
            return false;
        } finally {
            try { lock.unlock(); } catch (Exception ignored) { }
        }
    }

    private void succeed(RMapCache<String, String> result, RMapCache<String, String> claim,
                         String messageId, String orderNo, long claimTtl) {
        result.put("status", "SUCCESS", 2, TimeUnit.HOURS);
        result.put("orderNo", orderNo, 2, TimeUnit.HOURS);
        claim.put("status", "PAID", claimTtl, TimeUnit.SECONDS);
        claim.put("orderNo", orderNo, claimTtl, TimeUnit.SECONDS);
    }

    private void failAndRollback(RMapCache<String, String> result, RMapCache<String, String> claim,
                                 Long activityId, Long userId, String reason, String messageId, boolean stockTaken) {
        rollback(claim, activityId, stockTaken);
        markFailed(messageId, reason);
        // P3：落库最终失败的消息落 DLQ，运营可在后台查看/重试
        try {
            SeckillDlq dlq = new SeckillDlq();
            dlq.setActivityId(activityId);
            dlq.setUserId(userId);
            dlq.setMessageId(messageId);
            dlq.setReason(reason);
            dlq.setRetryCount(0);
            opsMapper.insertDlq(dlq);
        } catch (Exception e) {
            log.error("DLQ 落库失败 msgId={}: {}", messageId, e.getMessage());
        }
    }

    private void markFailed(String messageId, String reason) {
        try {
            RMapCache<String, String> result = redisson.getMapCache(RESULT + messageId);
            if (result.isExists()) {
                result.put("status", "FAILED", 2, TimeUnit.HOURS);
                result.put("reason", reason, 2, TimeUnit.HOURS);
            }
        } catch (Exception ignored) { }
    }

    @Override
    public Map<String, Object> result(String messageId) {
        RMapCache<String, String> result = redisson.getMapCache(RESULT + messageId);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("messageId", messageId);
        if (!result.isExists()) {
            data.put("status", "UNKNOWN");
            return data;
        }
        for (Map.Entry<String, String> e : result.readAllMap().entrySet()) {
            data.put(e.getKey(), e.getValue());
        }
        return data;
    }

    /**
     * 从 Redis 元数据还原活动（§13：buy() 不再查 DB）。
     * 未初始化 / 字段缺失 / 解析失败都返回 null，调用方回退到 DB，保证正确性。
     */
    private SeckillActivity activityFromRedis(Long activityId) {
        try {
            RMapCache<String, String> meta = redisson.getMapCache(ACTIVITY + activityId);
            if (!meta.isExists()) return null;
            String pid = meta.get("productId");
            String st = meta.get("startTime");
            String et = meta.get("endTime");
            String status = meta.get("status");
            if (pid == null || st == null || et == null || status == null) return null;
            SeckillActivity act = new SeckillActivity();
            act.setId(activityId);
            act.setProductId(Long.valueOf(pid));
            act.setStartTime(new Date(Long.valueOf(st)));
            act.setEndTime(new Date(Long.valueOf(et)));
            act.setStatus(Integer.valueOf(status));
            return act;
        } catch (Exception e) {
            log.debug("活动 Redis 元数据不可用 actId={}: {}", activityId, e.getMessage());
            return null;
        }
    }

    /** 原子回滚：删 claim + 可选回补库存。 */
    private void rollback(RMapCache<String, String> claim, Long activityId, boolean stockTaken) {
        try {
            redisson.getScript().eval(
                    org.redisson.api.RScript.Mode.READ_WRITE, ROLLBACK_LUA,
                    org.redisson.api.RScript.ReturnType.INTEGER,
                    Arrays.asList(claim.getName(), STOCK + activityId), stockTaken ? "1" : "0");
        } catch (Exception e) {
            log.error("秒杀回滚失败 actId={}: {}", activityId, e.getMessage());
        }
    }

    // ── §15 活动编辑与取消 ────────────────────────────────────────

    @Override
    public boolean updateActivity(Long activityId, SeckillUpdateRequest req) {
        SeckillActivity act = activityMapper.selectById(activityId);
        if (act == null) throw new IllegalArgumentException("活动不存在");
        if (act.getStatus() != null && act.getStatus() == 2) {
            throw new IllegalArgumentException("已结束的活动不可编辑");
        }
        boolean running = act.getStatus() != null && act.getStatus() == 1;
        long now = System.currentTimeMillis();

        // 校验字段约束（§15.2）
        if (running && req.getStartTime() != null) {
            throw new IllegalArgumentException("进行中的活动不可修改开始时间");
        }
        if (running && req.getSeckillPrice() != null) {
            throw new IllegalArgumentException("进行中的活动不可修改秒杀价（涉及已下单资金）");
        }
        Date newEnd = req.getEndTime() != null ? req.getEndTime() : act.getEndTime();
        Date newStart = req.getStartTime() != null ? req.getStartTime() : act.getStartTime();
        if (newEnd == null || newStart == null || newEnd.getTime() <= newStart.getTime()) {
            throw new IllegalArgumentException("结束时间必须晚于开始时间");
        }
        if (running && newEnd.getTime() <= now) {
            // 缩短到已过去 = 变相结束，允许（下次 buy 会被活动时间校验挡住）
            log.info("进行中活动结束时间被调到过去 actId={}，等同提前结束", activityId);
        }
        if (req.getStock() != null) {
            if (req.getStock() < 1) throw new IllegalArgumentException("活动库存至少 1 件");
            if (running && req.getStock() < act.getStock()) {
                throw new IllegalArgumentException("进行中的活动只能增加库存，不能减少");
            }
            com.petmall.entity.Product product = productMapper.selectById(act.getProductId());
            if (product != null && product.getStock() != null && req.getStock() > product.getStock()) {
                throw new IllegalArgumentException("活动库存超过商品实际库存 " + product.getStock());
            }
        }

        // 先记旧值，Redis 同步失败时回滚 DB
        Integer oldStock = act.getStock();
        Date oldStart = act.getStartTime(), oldEnd = act.getEndTime();
        BigDecimal oldPrice = act.getSeckillPrice();

        SeckillActivity patch = new SeckillActivity();
        patch.setId(activityId);
        patch.setStartTime(req.getStartTime());
        patch.setEndTime(req.getEndTime());
        patch.setSeckillPrice(req.getSeckillPrice());
        patch.setStock(req.getStock());
        if (activityMapper.updateSelective(patch) <= 0) {
            throw new RuntimeException("活动更新失败");
        }

        try {
            // Redis 元数据同步（未初始化时 key 不存在，跳过；下次 init 重建）
            RMapCache<String, String> meta = redisson.getMapCache(ACTIVITY + activityId);
            if (meta.isExists()) {
                if (req.getStartTime() != null) meta.put("startTime", String.valueOf(req.getStartTime().getTime()));
                if (req.getEndTime() != null) meta.put("endTime", String.valueOf(req.getEndTime().getTime()));
                if (req.getStock() != null) meta.put("total", String.valueOf(req.getStock()));
            }
            // 库存：INCR 差额，绝不 SET（SET 会把已扣减的名额还回去）
            if (req.getStock() != null && meta.isExists()) {
                RAtomicLong stock = redisson.getAtomicLong(STOCK + activityId);
                if (stock.isExists()) {
                    long delta = (long) req.getStock() - oldStock;
                    if (delta > 0) stock.addAndGet(delta);
                    else if (delta < 0) stock.addAndGet(delta); // 未开始时减少：直接调差额
                }
            }
            log.info("秒杀活动已更新 actId={} newEnd={} newStock={}", activityId, newEnd, req.getStock());
            return true;
        } catch (Exception e) {
            // Redis 同步失败 → 回滚 DB，避免两边不一致
            SeckillActivity rollback = new SeckillActivity();
            rollback.setId(activityId);
            rollback.setStartTime(oldStart);
            rollback.setEndTime(oldEnd);
            rollback.setSeckillPrice(oldPrice);
            rollback.setStock(oldStock);
            activityMapper.updateSelective(rollback);
            log.error("活动编辑 Redis 同步失败，DB 已回滚 actId={}: {}", activityId, e.getMessage());
            throw new RuntimeException("缓存同步失败，活动未修改：" + e.getMessage());
        }
    }

    @Override
    public boolean cancelActivity(Long activityId) {
        SeckillActivity act = activityMapper.selectById(activityId);
        if (act == null) throw new IllegalArgumentException("活动不存在");
        if (act.getStatus() != null && act.getStatus() == 2) {
            throw new IllegalArgumentException("活动已结束，不能重复取消");
        }
        if (activityMapper.updateStatus(activityId, 2) <= 0) {
            throw new RuntimeException("取消活动失败");
        }
        try {
            // Redis 元数据 status 改 2 → buy() 快速校验挡住新请求
            RMapCache<String, String> meta = redisson.getMapCache(ACTIVITY + activityId);
            if (meta.isExists()) meta.put("status", "2");
            // 名额作废（已下单用户的 claim 保留，供历史查询）
            redisson.getAtomicLong(STOCK + activityId).delete();
            log.info("秒杀活动已取消 actId={} 已下单数={}", activityId, orderMapper.countByActivity(activityId));
            return true;
        } catch (Exception e) {
            // Redis 失败时 DB 已是 2，buy() 的 activityFromRedis 读旧 status=1 仍可能放行；
            // 但 buy() 有一段活动时间校验，且 Redis key 有 TTL 会过期重建。记录 error 供排查。
            log.error("取消活动 Redis 同步失败 actId={}: {}", activityId, e.getMessage());
            return true; // DB 已取消，不抛异常给用户
        }
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", "FAILED");
        data.put("reason", message);
        return data;
    }
}
