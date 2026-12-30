package com.petmall.service.impl;

import com.petmall.entity.Order;
import com.petmall.entity.Review;
import com.petmall.mapper.NotificationMapper;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.RechargeRecordMapper;
import com.petmall.mapper.ReviewMapper;
import com.petmall.notify.NotifyEvent;
import com.petmall.notify.NotifyProducer;
import com.petmall.notify.NotifyType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Collections;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 邀评延时消息到点后的回查：已评价不再催、状态不是已完成不催。 */
class NotifyServiceImplTest {

    @Mock private NotificationMapper notificationMapper;
    @Mock private NotifyProducer producer;
    @Mock private OrderMapper orderMapper;
    @Mock private ReviewMapper reviewMapper;
    @Mock private RechargeRecordMapper rechargeRecordMapper;
    @InjectMocks private NotifyServiceImpl notifyService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
    }

    private NotifyEvent inviteEvent(Long orderId) {
        NotifyEvent e = NotifyEvent.of(NotifyType.ORDER_REVIEW_INVITE, "order", orderId);
        return e;
    }

    private Order completedOrder() {
        Order o = new Order();
        o.setId(1L);
        o.setUserId(3L);
        o.setOrderNo("PT1");
        o.setStatus(3);
        return o;
    }

    @Test
    void reviewInvite_createsWhenOrderCompletedAndNotReviewedYet() {
        when(orderMapper.selectById(1L)).thenReturn(completedOrder());
        when(reviewMapper.selectByOrderId(1L)).thenReturn(Collections.emptyList());
        when(notificationMapper.insertIgnore(any())).thenReturn(1);

        notifyService.handle(inviteEvent(1L));

        verify(notificationMapper).insertIgnore(argThat(n ->
                "ORDER_REVIEW_INVITE".equals(n.getType()) && n.getUserId() == 3L
                        && "ORDER_REVIEW_INVITE:1".equals(n.getEventId())));
    }

    @Test
    void reviewInvite_skipsWhenAlreadyReviewed() {
        when(orderMapper.selectById(1L)).thenReturn(completedOrder());
        Review r = new Review();
        r.setId(5L);
        when(reviewMapper.selectByOrderId(1L)).thenReturn(Collections.singletonList(r));

        notifyService.handle(inviteEvent(1L));

        verify(notificationMapper, never()).insertIgnore(any());
    }

    @Test
    void reviewInvite_skipsWhenOrderNotCompleted() {
        Order o = completedOrder();
        o.setStatus(2);   // 还没确认收货
        when(orderMapper.selectById(1L)).thenReturn(o);

        notifyService.handle(inviteEvent(1L));

        verify(notificationMapper, never()).insertIgnore(any());
    }
}
