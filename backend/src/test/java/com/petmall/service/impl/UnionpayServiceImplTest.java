package com.petmall.service.impl;

import com.petmall.entity.Order;
import com.petmall.entity.Payment;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.PaymentAnomalyMapper;
import com.petmall.mapper.PaymentMapper;
import com.petmall.pay.UnionpayGateway;
import com.petmall.service.UnionpayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.math.BigDecimal;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 银联入账逻辑单测：金额校验、幂等、状态互斥（docs/payment/unionpay-v1.md）。 */
class UnionpayServiceImplTest {
    @Mock private UnionpayGateway gateway;
    @Mock private OrderMapper orderMapper;
    @Mock private PaymentMapper paymentMapper;
    @Mock private PaymentAnomalyMapper anomalyMapper;
    /** 站内信旁路：mock，避免银联入账依赖通知链路 */
    @Mock private com.petmall.service.NotifyService notifyService;
    /** 列表缓存旁路：入账后只负责失效 */
    @Mock private com.petmall.common.CacheListHelper cacheListHelper;
    @InjectMocks private UnionpayServiceImpl service;

    private Order paidOrder() {
        Order o = new Order();
        o.setId(1L); o.setOrderNo("PT123"); o.setUserId(1L);
        o.setTotalAmount(new BigDecimal("100.00")); o.setStatus(0);
        return o;
    }

    @BeforeEach
    void setUp() { MockitoAnnotations.openMocks(this); }

    @Test
    void confirm_normalPaid() {
        Order o = paidOrder();
        when(orderMapper.selectByOrderNo("PT123")).thenReturn(o);
        when(paymentMapper.selectByOrderId(1L)).thenReturn(null);
        when(orderMapper.payIfUnpaid(eq(1L), any(Date.class))).thenReturn(1);
        assertEquals(UnionpayService.UnionpayPayResult.PAID,
                     service.confirmPayment("PT123", "QUERY1", new BigDecimal("100.00")));
        verify(paymentMapper).insert(any(Payment.class));
    }

    @Test
    void confirm_duplicateNoSecondCredit() {
        Order o = paidOrder();
        Payment paid = new Payment(); paid.setStatus(1); paid.setTradeNo("QUERY1");
        when(orderMapper.selectByOrderNo("PT123")).thenReturn(o);
        when(paymentMapper.selectByOrderId(1L)).thenReturn(paid);
        assertEquals(UnionpayService.UnionpayPayResult.DUPLICATE,
                     service.confirmPayment("PT123", "QUERY1", new BigDecimal("100.00")));
        verify(orderMapper, never()).payIfUnpaid(anyLong(), any(Date.class));
    }

    @Test
    void confirm_amountMismatch_anomaly() {
        Order o = paidOrder();
        when(orderMapper.selectByOrderNo("PT123")).thenReturn(o);
        assertEquals(UnionpayService.UnionpayPayResult.ANOMALY,
                     service.confirmPayment("PT123", "QUERY1", new BigDecimal("1.00")));
        verify(anomalyMapper).insert(any());
        verify(orderMapper, never()).payIfUnpaid(anyLong(), any(Date.class));
    }

    @Test
    void confirm_cancelledOrder_anomaly() {
        Order o = paidOrder(); o.setStatus(4);
        when(orderMapper.selectByOrderNo("PT123")).thenReturn(o);
        assertEquals(UnionpayService.UnionpayPayResult.ANOMALY,
                     service.confirmPayment("PT123", "QUERY1", new BigDecimal("100.00")));
        verify(anomalyMapper).insert(any());
    }
}
