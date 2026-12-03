package com.petmall.service.impl;

import com.petmall.entity.SeckillActivity;
import com.petmall.entity.SeckillDlq;
import com.petmall.entity.SeckillReconcile;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.ProductMapper;
import com.petmall.mapper.SeckillActivityMapper;
import com.petmall.mapper.SeckillOpsMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RStream;
import org.redisson.api.RedissonClient;

import java.util.Collections;
import java.util.Date;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** P3 对账与监控单测。 */
@ExtendWith(MockitoExtension.class)
class SeckillOpsServiceImplTest {

    @Mock private RedissonClient redisson;
    @Mock private SeckillActivityMapper activityMapper;
    @Mock private OrderMapper orderMapper;
    @Mock private ProductMapper productMapper;
    @Mock private SeckillOpsMapper opsMapper;
    @Mock private RAtomicLong stock;
    @Mock private RStream<String, String> stream;

    @InjectMocks private SeckillOpsServiceImpl opsService;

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
    }

    @Test
    void reconcile_detectsLeakedStock() {
        // Redis 剩 95，DB 已下单 3 → 应为 97，差 -2（名额泄漏）
        when(activityMapper.selectActive()).thenReturn(Collections.singletonList(activity));
        when(redisson.getAtomicLong(anyString())).thenReturn(stock);
        when(stock.isExists()).thenReturn(true);
        when(stock.get()).thenReturn(95L);
        when(orderMapper.countByActivity(1001L)).thenReturn(3);

        int diffs = opsService.reconcile();

        assertEquals(1, diffs);
        verify(opsMapper).insertReconcile(argThat(rec ->
                rec.getActivityId() == 1001L && rec.getRedisStock() == 95
                        && rec.getDbOrders() == 3 && rec.getExpectedStock() == 97
                        && rec.getDiff() == -2));
    }

    @Test
    void reconcile_noDiffWhenConsistent() {
        when(activityMapper.selectActive()).thenReturn(Collections.singletonList(activity));
        when(redisson.getAtomicLong(anyString())).thenReturn(stock);
        when(stock.isExists()).thenReturn(true);
        when(stock.get()).thenReturn(97L);
        when(orderMapper.countByActivity(1001L)).thenReturn(3);

        assertEquals(0, opsService.reconcile());
        verify(opsMapper, never()).insertReconcile(any());
    }

    @Test
    void reconcile_skipsUninitializedActivity() {
        when(activityMapper.selectActive()).thenReturn(Collections.singletonList(activity));
        when(redisson.getAtomicLong(anyString())).thenReturn(stock);
        when(stock.isExists()).thenReturn(false);

        assertEquals(0, opsService.reconcile());
        verify(orderMapper, never()).countByActivity(anyLong());
    }

    @Test
    void monitor_returnsQueueAndPendingStats() {
        Mockito.doReturn(stream).when(redisson).getStream(anyString());
        when(stream.size()).thenReturn(12L);
        when(stream.getPendingInfo("petmall:seckill:group")).thenReturn(null); // 触发 NPE → 0
        when(opsMapper.countPendingDlq()).thenReturn(2);
        when(opsMapper.countPendingReconcile()).thenReturn(1);
        when(activityMapper.selectActive()).thenReturn(Collections.singletonList(activity));

        Map<String, Object> m = opsService.monitor();

        assertEquals(12L, m.get("streamLength"));
        assertEquals(2, m.get("pendingDlq"));
        assertEquals(1, m.get("pendingReconcile"));
        assertEquals(1, m.get("activityCount"));
    }
}
