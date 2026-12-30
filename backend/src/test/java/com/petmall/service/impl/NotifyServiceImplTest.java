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
    @Mock private com.petmall.mapper.ProductMapper productMapper;
    @Mock private com.petmall.mapper.PaymentAnomalyMapper anomalyMapper;
    @Mock private com.petmall.mapper.UserMapper userMapper;
    @InjectMocks private NotifyServiceImpl notifyService;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        org.springframework.test.util.ReflectionTestUtils.setField(notifyService, "lowStockThreshold", 5);
    }

    @Test
    void stockLow_notifiesMerchantWhenStockAtThreshold() {
        com.petmall.entity.Product p = new com.petmall.entity.Product();
        p.setId(9L);
        p.setName("猫砂");
        p.setStock(3);
        p.setMerchantId(2L);
        when(productMapper.selectById(9L)).thenReturn(p);

        notifyService.handle(NotifyEvent.of(NotifyType.STOCK_LOW, "product", 9L));

        verify(notificationMapper).insertIgnore(argThat(n ->
                "STOCK_LOW".equals(n.getType()) && n.getUserId() == 2L && "STOCK_LOW:9".equals(n.getEventId())));
    }

    @Test
    void stockLow_skipsWhenAlreadyRestocked() {
        // 延时/重投到点时已经补过货：不能再催商家补货
        com.petmall.entity.Product p = new com.petmall.entity.Product();
        p.setId(9L);
        p.setName("猫砂");
        p.setStock(50);
        p.setMerchantId(2L);
        when(productMapper.selectById(9L)).thenReturn(p);

        notifyService.handle(NotifyEvent.of(NotifyType.STOCK_LOW, "product", 9L));

        verify(notificationMapper, never()).insertIgnore(any());
    }

    @Test
    void paymentAnomaly_notifiesEveryAdmin() {
        com.petmall.entity.PaymentAnomaly a = new com.petmall.entity.PaymentAnomaly();
        a.setId(11L);
        a.setOrderNo("PT1");
        a.setAmount(new java.math.BigDecimal("299"));
        a.setReason("订单已通过其它方式支付");
        a.setHandled(1);
        when(anomalyMapper.selectById(11L)).thenReturn(a);
        com.petmall.entity.User admin1 = new com.petmall.entity.User();
        admin1.setId(1L);
        com.petmall.entity.User admin2 = new com.petmall.entity.User();
        admin2.setId(99L);
        when(userMapper.selectAll(2, 1)).thenReturn(java.util.Arrays.asList(admin1, admin2));

        notifyService.handle(NotifyEvent.of(NotifyType.PAYMENT_ANOMALY, "payment_anomaly", 11L));

        verify(notificationMapper).insertIgnore(argThat(n -> "PAYMENT_ANOMALY".equals(n.getType()) && n.getUserId() == 1L));
        verify(notificationMapper).insertIgnore(argThat(n -> "PAYMENT_ANOMALY".equals(n.getType()) && n.getUserId() == 99L));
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

    @Test
    void refundFinished_notifiesBuyerWhenRejectedAfterShipped() {
        // 待收货订单被商家拒绝退款：状态回到 2，买家也必须收到"未通过"回执
        Order o = new Order();
        o.setId(734L);
        o.setUserId(7L);
        o.setOrderNo("PT734");
        o.setStatus(2);
        when(orderMapper.selectById(734L)).thenReturn(o);

        notifyService.handle(NotifyEvent.of(NotifyType.REFUND_FINISHED, "order", 734L));

        verify(notificationMapper).insertIgnore(argThat(n ->
                "REFUND_FINISHED".equals(n.getType()) && n.getUserId() == 7L
                        && n.getContent().contains("待收货")
                        && "REFUND_FINISHED:734".equals(n.getEventId())));
    }

    @Test
    void refundFinished_notifiesBuyerWhenRejectedBeforeShipping() {
        Order o = new Order();
        o.setId(735L);
        o.setUserId(7L);
        o.setOrderNo("PT735");
        o.setStatus(1);
        when(orderMapper.selectById(735L)).thenReturn(o);

        notifyService.handle(NotifyEvent.of(NotifyType.REFUND_FINISHED, "order", 735L));

        verify(notificationMapper).insertIgnore(argThat(n ->
                "REFUND_FINISHED".equals(n.getType()) && n.getContent().contains("待发货")));
    }

    @Test
    void reviewAudited_fallsBackToProductNameWhenQueryHasNoJoin() {
        Review r = new Review();
        r.setId(190L);
        r.setUserId(7L);
        r.setProductId(170L);
        r.setStatus("1");
        when(reviewMapper.selectById(190L)).thenReturn(r);
        com.petmall.entity.Product p = new com.petmall.entity.Product();
        p.setId(170L);
        p.setName("狗狗卫衣");
        when(productMapper.selectById(170L)).thenReturn(p);

        notifyService.handle(NotifyEvent.of(NotifyType.REVIEW_AUDITED, "review", 190L));

        verify(notificationMapper).insertIgnore(argThat(n ->
                "REVIEW_AUDITED".equals(n.getType()) && n.getContent().contains("狗狗卫衣")));
    }
}
