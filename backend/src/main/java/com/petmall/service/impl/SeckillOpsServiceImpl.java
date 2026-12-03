package com.petmall.service.impl;

import com.petmall.entity.SeckillActivity;
import com.petmall.entity.SeckillDlq;
import com.petmall.entity.SeckillReconcile;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.ProductMapper;
import com.petmall.mapper.SeckillActivityMapper;
import com.petmall.mapper.SeckillOpsMapper;
import com.petmall.service.SeckillOpsService;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RMapCache;
import org.redisson.api.RStream;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * P3 运营与稳定性：定时对账 + DLQ 管理 + 监控快照。
 *
 * <p>对账原理：Redis 剩余名额应 = 活动初始库存 - DB 已下单数。
 * 不等说明有名额泄漏（消息丢了/回滚没生效/手动改了 Redis），落一条待处理记录。
 * DB 商品库存是最终真相源，但它是全局库存（含非秒杀销售），所以只做参考不做自动修复。
 */
@Service
public class SeckillOpsServiceImpl implements SeckillOpsService {
    private static final Logger log = LoggerFactory.getLogger(SeckillOpsServiceImpl.class);

    private static final String PREFIX = "petmall:seckill:";
    private static final String STOCK = PREFIX + "stock:";
    private static final String STREAM = PREFIX + "stream";

    @Autowired private RedissonClient redisson;
    @Autowired private SeckillActivityMapper activityMapper;
    @Autowired private OrderMapper orderMapper;
    @Autowired private ProductMapper productMapper;
    @Autowired private SeckillOpsMapper opsMapper;

    /** 每 5 分钟对账一次；只记差异，不自动改 Redis/DB（避免掩盖 bug）。 */
    @Override
    @Scheduled(initialDelay = 60_000L, fixedDelay = 300_000L)
    public int reconcile() {
        List<SeckillActivity> acts = activityMapper.selectActive();
        if (acts == null || acts.isEmpty()) return 0;
        int diffs = 0;
        for (SeckillActivity act : acts) {
            try {
                RAtomicLong stock = redisson.getAtomicLong(STOCK + act.getId());
                if (!stock.isExists()) continue; // 活动未初始化
                int redisStock = (int) stock.get();
                int dbOrders = countOrders(act.getId());
                int expected = act.getStock() - dbOrders;
                int diff = redisStock - expected;
                if (diff != 0) {
                    SeckillReconcile rec = new SeckillReconcile();
                    rec.setActivityId(act.getId());
                    rec.setRedisStock(redisStock);
                    rec.setDbOrders(dbOrders);
                    rec.setDbStock(0); // 全局商品库存参考值在监控里给，对账表不强制
                    rec.setExpectedStock(expected);
                    rec.setDiff(diff);
                    opsMapper.insertReconcile(rec);
                    diffs++;
                    log.warn("秒杀对账差异 actId={} redis={} expected={} diff={}", act.getId(), redisStock, expected, diff);
                }
            } catch (Exception e) {
                log.error("对账异常 actId={}: {}", act.getId(), e.getMessage());
            }
        }
        return diffs;
    }

    private int countOrders(Long activityId) {
        // 复用 orderMapper 的 selectByUserId 不合适；用 SQL 计数接口
        return orderMapper.countByActivity(activityId);
    }

    @Override
    public List<SeckillDlq> listDlq(Integer status) {
        return opsMapper.selectDlq(status);
    }

    @Override
    public boolean handleDlq(Long id, Integer status) {
        return opsMapper.markDlqHandled(id, status) > 0;
    }

    @Override
    public List<SeckillReconcile> listReconcile(Integer status) {
        return opsMapper.selectReconcile(status);
    }

    @Override
    public boolean handleReconcile(Long id, Integer status) {
        return opsMapper.markReconcile(id, status) > 0;
    }

    @Override
    public Map<String, Object> monitor() {
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            RStream<String, String> stream = redisson.getStream(STREAM);
            m.put("streamLength", stream.size());
            // 消费组 pending 数（未被 ACK 的消息）
            try {
                m.put("pendingCount", stream.getPendingInfo("petmall:seckill:group").getTotal());
            } catch (Exception e) {
                m.put("pendingCount", 0); // 组未创建
            }
        } catch (Exception e) {
            m.put("streamLength", -1);
            m.put("pendingCount", -1);
        }
        m.put("pendingDlq", opsMapper.countPendingDlq());
        m.put("pendingReconcile", opsMapper.countPendingReconcile());
        m.put("activityCount", activityMapper.selectActive().size());
        return m;
    }
}
