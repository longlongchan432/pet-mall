package com.petmall.service.impl;

import com.petmall.entity.Order;
import com.petmall.entity.SeckillActivity;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.ProductMapper;
import com.petmall.mapper.SeckillActivityMapper;
import com.petmall.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.*;
import org.redisson.api.stream.StreamAddArgs;
import org.springframework.dao.DuplicateKeyException;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 秒杀 P2 单测：P1 的抢占/回滚 + P2 的异步消费幂等。
 * Redisson 全部 mock，不连真实 Redis。
 */
@ExtendWith(MockitoExtension.class)
class SeckillServiceImplTest {

    @Mock private RedissonClient redisson;
    @Mock private SeckillActivityMapper activityMapper;
    @Mock private ProductMapper productMapper;
    @Mock private OrderMapper orderMapper;
    @Mock private OrderService orderService;
    @Mock private RMapCache<String, String> claim;
    @Mock private RMapCache<String, String> result;
    @Mock private RMapCache<String, String> meta;
    @Mock private RAtomicLong stock;
    @Mock private RScoredSortedSet<String> winners;
    @Mock private RStream<String, String> stream;
    @Mock private RLock lock;
    @Mock private RScript script;

    @InjectMocks private SeckillServiceImpl seckillService;

    private SeckillActivity activity;

    @BeforeEach
    void setUp() {
        activity = new SeckillActivity();
        activity.setId(1001L);
        activity.setProductId(1L);
        activity.setStock(100);
        activity.setStatus(1);
        activity.setStartTime(new Date(System.currentTimeMillis() - 60000));
        activity.setEndTime(new Date(System.currentTimeMillis() + 3600000));

        Mockito.lenient().when(activityMapper.selectById(1001L)).thenReturn(activity);
        // claim / result / activity 元数据按 key 返回不同 mock
        Mockito.lenient().when(redisson.getMapCache(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            if (key.startsWith("petmall:seckill:result:")) return result;
            if (key.startsWith("petmall:seckill:activity:")) return meta;
            return claim;
        });
        // §13 快速拒绝：默认库存充足、claim 不存在、activity 元数据不存在（回退 DB）
        Mockito.lenient().when(stock.isExists()).thenReturn(true);
        Mockito.lenient().when(stock.get()).thenReturn(100L);
        Mockito.lenient().when(meta.isExists()).thenReturn(false);
        Mockito.lenient().when(redisson.getAtomicLong(anyString())).thenReturn(stock);
        Mockito.lenient().doReturn(winners).when(redisson).getScoredSortedSet(anyString());
        Mockito.lenient().doReturn(stream).when(redisson).getStream(anyString());
        Mockito.lenient().doReturn(lock).when(redisson).getLock(anyString());
        Mockito.lenient().when(redisson.getScript()).thenReturn(script);
    }

    // ── P1 行为：抢占与回滚 ──────────────────────────────────────

    @Test
    void buy_rejectsDuplicateUserBeforeTouchingStock() {
        when(claim.putIfAbsent(eq("status"), eq("CLAIMED"), anyLong(), any())).thenReturn("CLAIMED");

        Map<String, Object> r = seckillService.buy(1001L, 7L);

        assertEquals("FAILED", r.get("status"));
        assertEquals("每人限购一次", r.get("reason"));
        verify(stock, never()).decrementAndGet();
        verify(stream, never()).add(any(StreamAddArgs.class));
    }

    @Test
    void buy_rollsBackClaimWhenStockExhausted() {
        when(claim.putIfAbsent(eq("status"), eq("CLAIMED"), anyLong(), any())).thenReturn(null);
        when(stock.decrementAndGet()).thenReturn(-1L);

        Map<String, Object> r = seckillService.buy(1001L, 7L);

        assertEquals("FAILED", r.get("status"));
        assertEquals("已抢完", r.get("reason"));
        verify(stock).incrementAndGet();
        verify(script).eval(any(), anyString(), any(), anyList(), eq("0"));
        verify(stream, never()).add(any(StreamAddArgs.class));
    }

    @Test
    void buy_enqueuesAndReturnsQueued() {
        // P2 核心：抢到名额后只发消息，不同步建单
        when(claim.putIfAbsent(eq("status"), eq("CLAIMED"), anyLong(), any())).thenReturn(null);
        when(stock.decrementAndGet()).thenReturn(99L);

        Map<String, Object> r = seckillService.buy(1001L, 7L);

        assertEquals("QUEUED", r.get("status"));
        assertNotNull(r.get("messageId"));
        verify(stream).add(any(StreamAddArgs.class));
        verify(orderService, never()).createOrder(any());
        verify(result).put(eq("status"), eq("QUEUED"), anyLong(), any()); // result 占位
    }

    @Test
    void buy_rollsBackStockWhenEnqueueFails() {
        when(claim.putIfAbsent(eq("status"), eq("CLAIMED"), anyLong(), any())).thenReturn(null);
        when(stock.decrementAndGet()).thenReturn(0L);
        doThrow(new RuntimeException("redis down")).when(stream).add(any(StreamAddArgs.class));

        Map<String, Object> r = seckillService.buy(1001L, 7L);

        assertEquals("FAILED", r.get("status"));
        verify(script).eval(any(), anyString(), any(), anyList(), eq("1")); // 回补库存 + 删 claim
        verify(orderService, never()).createOrder(any());
    }

    // ── P2 行为：异步消费 ────────────────────────────────────────

    @Test
    void consume_createsOrderAndMarksSuccess() {
        // 正常消费：读新消息 → 建单 → result=SUCCESS → ACK
        when(result.get("status")).thenReturn(null);
        when(stream.readGroup(anyString(), anyString(), anyInt(), any(StreamMessageId.class)))
                .thenReturn(Collections.singletonMap(new StreamMessageId(1, 0), fields()));
        when(stream.autoClaim(anyString(), anyString(), anyLong(), any(), any(StreamMessageId.class), anyInt()))
                .thenReturn(null);
        Order created = new Order();
        created.setOrderNo("PT-ASYNC-1");
        when(orderService.createOrder(any(Order.class))).thenReturn(created);

        int n = seckillService.consumePendingOrders();

        assertEquals(1, n);
        verify(orderService).createOrder(argThat(o -> o.getActivityId() == 1001L && o.getUserId() == 7L));
        verify(result).put(eq("status"), eq("SUCCESS"), anyLong(), any());
        verify(result).put(eq("orderNo"), eq("PT-ASYNC-1"), anyLong(), any());
        verify(stream).ack(eq("petmall:seckill:group"), any(StreamMessageId.class));
        verify(winners).add(anyDouble(), contains("7:PT-ASYNC-1"));
    }

    @Test
    void consume_skipsMessageAlreadyTerminal() {
        // 消息层幂等：result 已 SUCCESS → 不建单，只 ACK
        when(result.get("status")).thenReturn("SUCCESS");
        when(stream.readGroup(anyString(), anyString(), anyInt(), any(StreamMessageId.class)))
                .thenReturn(Collections.singletonMap(new StreamMessageId(2, 0), fields()));
        when(stream.autoClaim(anyString(), anyString(), anyLong(), any(), any(StreamMessageId.class), anyInt()))
                .thenReturn(null);

        int n = seckillService.consumePendingOrders();

        assertEquals(0, n);
        verify(orderService, never()).createOrder(any());
        verify(stream).ack(eq("petmall:seckill:group"), any(StreamMessageId.class));
    }

    @Test
    void consume_duplicateKeyIsIdempotentSuccess() {
        // DB 唯一索引兜底：已有订单 → 幂等成功，不回补库存
        when(result.get("status")).thenReturn(null);
        when(stream.readGroup(anyString(), anyString(), anyInt(), any(StreamMessageId.class)))
                .thenReturn(Collections.singletonMap(new StreamMessageId(3, 0), fields()));
        when(stream.autoClaim(anyString(), anyString(), anyLong(), any(), any(StreamMessageId.class), anyInt()))
                .thenReturn(null);
        when(orderService.createOrder(any(Order.class))).thenThrow(new DuplicateKeyException("uk_user_activity"));
        Order existing = new Order();
        existing.setOrderNo("PT-EXISTING");
        when(orderMapper.selectByUserAndActivity(7L, 1001L)).thenReturn(existing);

        int n = seckillService.consumePendingOrders();

        assertEquals(0, n);
        verify(result).put(eq("status"), eq("SUCCESS"), anyLong(), any());
        verify(result).put(eq("orderNo"), eq("PT-EXISTING"), anyLong(), any());
        verify(script, never()).eval(any(), anyString(), any(), anyList(), anyString()); // 不回补库存
        verify(stream).ack(eq("petmall:seckill:group"), any(StreamMessageId.class));
    }

    @Test
    void consume_dbFailureRollsBackAndMarksFailed() {
        when(result.get("status")).thenReturn(null);
        when(stream.readGroup(anyString(), anyString(), anyInt(), any(StreamMessageId.class)))
                .thenReturn(Collections.singletonMap(new StreamMessageId(4, 0), fields()));
        when(stream.autoClaim(anyString(), anyString(), anyLong(), any(), any(StreamMessageId.class), anyInt()))
                .thenReturn(null);
        when(orderService.createOrder(any(Order.class))).thenThrow(new RuntimeException("库存不足"));
        when(result.isExists()).thenReturn(true); // markFailed 要能写 FAILED

        int n = seckillService.consumePendingOrders();

        assertEquals(0, n);
        verify(result).put(eq("status"), eq("FAILED"), anyLong(), any());
        verify(script).eval(any(), anyString(), any(), anyList(), eq("1")); // 回补 Redis 库存
        verify(stream).ack(eq("petmall:seckill:group"), any(StreamMessageId.class));
    }

    // ── §13 快速拒绝 ──────────────────────────────────────────────

    @Test
    void buy_rejectsExistingClaimBeforeTouchingStockOrDb() {
        // 已抢过：claim.isExists() 命中就直接返回，不碰库存、不查活动
        when(claim.isExists()).thenReturn(true);

        Map<String, Object> r = seckillService.buy(1001L, 7L);

        assertEquals("FAILED", r.get("status"));
        assertEquals("每人限购一次", r.get("reason"));
        verify(stock, never()).get();
        verify(stock, never()).decrementAndGet();
        verify(activityMapper, never()).selectById(anyLong());
    }

    @Test
    void buy_rejectsSoldOutBeforeTouchingDbOrClaimWrite() {
        // 库存卖完：stock.get()<=0 直接返回，不写 claim、不查活动
        when(stock.get()).thenReturn(0L);

        Map<String, Object> r = seckillService.buy(1001L, 7L);

        assertEquals("FAILED", r.get("status"));
        assertEquals("已抢完", r.get("reason"));
        verify(claim, never()).putIfAbsent(anyString(), anyString(), anyLong(), any());
        verify(activityMapper, never()).selectById(anyLong());
    }

    @Test
    void buy_readsActivityFromRedisMetaWithoutDb() {
        // 活动元数据在 Redis：buy 不再查 DB
        when(meta.isExists()).thenReturn(true);
        when(meta.get("productId")).thenReturn("1");
        when(meta.get("startTime")).thenReturn(String.valueOf(System.currentTimeMillis() - 60000));
        when(meta.get("endTime")).thenReturn(String.valueOf(System.currentTimeMillis() + 3600000));
        when(meta.get("status")).thenReturn("1");
        when(stock.decrementAndGet()).thenReturn(99L);

        Map<String, Object> r = seckillService.buy(1001L, 7L);

        assertEquals("QUEUED", r.get("status"));
        verify(activityMapper, never()).selectById(anyLong());
    }

    @Test
    void buy_fallsBackToDbWhenRedisMetaMissing() {
        // Redis 元数据缺失 → 回退 DB（未初始化也能抢，保证正确性）
        when(meta.isExists()).thenReturn(false);
        when(stock.decrementAndGet()).thenReturn(99L);

        Map<String, Object> r = seckillService.buy(1001L, 7L);

        assertEquals("QUEUED", r.get("status"));
        verify(activityMapper).selectById(1001L);
    }

    private Map<String, String> fields() {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("uid", "7");
        f.put("actId", "1001");
        f.put("msgId", "msg-1");
        return f;
    }
}
