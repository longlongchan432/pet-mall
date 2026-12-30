package com.petmall.notify;

import com.petmall.entity.Order;
import com.petmall.entity.RechargeRecord;
import com.petmall.entity.Review;
import com.petmall.mapper.CouponUserMapper;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.RechargeRecordMapper;
import com.petmall.mapper.ReviewMapper;
import com.petmall.service.NotifyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 站内信定时任务：补漏只重放"有对应通知类型"的状态，券到期提醒幂等键稳定。 */
class NotifyTasksTest {

    @Mock private NotifyService notifyService;
    @Mock private OrderMapper orderMapper;
    @Mock private ReviewMapper reviewMapper;
    @Mock private RechargeRecordMapper rechargeRecordMapper;
    @Mock private CouponUserMapper couponUserMapper;
    @InjectMocks private NotifyTasks tasks;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        ReflectionTestUtils.setField(tasks, "repairEnabled", true);
        ReflectionTestUtils.setField(tasks, "couponWarnHours", 24);
    }

    private Order order(Long id, int status) {
        Order o = new Order();
        o.setId(id);
        o.setStatus(status);
        return o;
    }

    @Test
    void repairMissed_replaysOnlyStatusesThatHaveNotification() {
        when(orderMapper.selectRepairCandidates(any(), anyInt())).thenReturn(Arrays.asList(
                order(1L, 1), order(2L, 2), order(3L, 5), order(4L, 6),
                order(5L, 3),   // 正常收货：没有对应通知类型，不该补
                order(6L, 4))); // 已取消：分不清超时还是买家主动，补了会误报，不补
        when(rechargeRecordMapper.selectPaidSince(any(), anyInt())).thenReturn(Collections.emptyList());
        when(reviewMapper.selectAuditedForRepair(any(), anyInt())).thenReturn(Collections.emptyList());

        tasks.repairMissed();

        ArgumentCaptor<NotifyEvent> cap = ArgumentCaptor.forClass(NotifyEvent.class);
        verify(notifyService, times(4)).handle(cap.capture());
        List<String> types = cap.getAllValues().stream().map(NotifyEvent::getType).collect(Collectors.toList());
        assertEquals(Arrays.asList("ORDER_PAID_TO_MERCHANT", "ORDER_SHIPPED", "REFUND_APPLIED", "REFUND_FINISHED"), types);
        // eventId 必须与正常链路一致，否则唯一键挡不住重复
        assertEquals("ORDER_PAID_TO_MERCHANT:1", cap.getAllValues().get(0).getEventId());
    }

    @Test
    void repairMissed_includesRechargeAndReview() {
        RechargeRecord r = new RechargeRecord();
        r.setId(9L);
        Review rv = new Review();
        rv.setId(7L);
        when(orderMapper.selectRepairCandidates(any(), anyInt())).thenReturn(Collections.emptyList());
        when(rechargeRecordMapper.selectPaidSince(any(), anyInt())).thenReturn(Collections.singletonList(r));
        when(reviewMapper.selectAuditedForRepair(any(), anyInt())).thenReturn(Collections.singletonList(rv));

        tasks.repairMissed();

        verify(notifyService).handle(argThat(e -> "RECHARGE_SUCCESS".equals(e.getType()) && e.getBizId() == 9L));
        verify(notifyService).handle(argThat(e -> "REVIEW_AUDITED".equals(e.getType()) && e.getBizId() == 7L));
    }

    @Test
    void repairMissed_limitsReviewScanToTimeWindow() {
        // 不带时间窗会把历史存量评价一次性补发（线上实测刷了 46 条骚扰通知）
        when(orderMapper.selectRepairCandidates(any(), anyInt())).thenReturn(Collections.emptyList());
        when(rechargeRecordMapper.selectPaidSince(any(), anyInt())).thenReturn(Collections.emptyList());
        when(reviewMapper.selectAuditedForRepair(any(), anyInt())).thenReturn(Collections.emptyList());

        tasks.repairMissed();

        ArgumentCaptor<java.util.Date> since = ArgumentCaptor.forClass(java.util.Date.class);
        verify(reviewMapper).selectAuditedForRepair(since.capture(), anyInt());
        long ageMinutes = (System.currentTimeMillis() - since.getValue().getTime()) / 60000L;
        assertEquals(120, ageMinutes, 3);   // 最近 2 小时窗口
    }

    @Test
    void repairMissed_canBeDisabled() {
        ReflectionTestUtils.setField(tasks, "repairEnabled", false);
        tasks.repairMissed();
        verifyNoInteractions(orderMapper);
    }

    @Test
    void expiringCoupon_usesStableEventIdSoItOnlyFiresOnce() {
        Map<String, Object> row = new HashMap<>();
        row.put("couponUserId", 99);
        row.put("userId", 3);
        row.put("couponName", "满100减20");
        row.put("endTime", "2026-12-31 23:59");
        when(couponUserMapper.selectExpiringUnused(any(), anyInt())).thenReturn(Collections.singletonList(row));
        when(notifyService.create(any(), any(), any(), any(), any(), any(), any())).thenReturn(true);

        tasks.notifyExpiringCoupons();

        verify(notifyService).create(eq(3L), eq(NotifyType.COUPON_EXPIRING), eq("优惠券即将过期"),
                argThat(c -> c.contains("满100减20") && c.contains("2026-12-31 23:59")),
                eq("coupon"), eq(99L), eq("COUPON_EXPIRING:99"));
    }
}
