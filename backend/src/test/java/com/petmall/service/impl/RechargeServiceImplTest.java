package com.petmall.service.impl;

import com.petmall.config.AlipayProperties;
import com.petmall.entity.PaymentAnomaly;
import com.petmall.entity.RechargeRecord;
import com.petmall.mapper.PaymentAnomalyMapper;
import com.petmall.mapper.RechargeRecordMapper;
import com.petmall.mapper.UserMapper;
import com.petmall.pay.AlipayGateway;
import com.petmall.pay.AlipayPayResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 支付宝充值单测（docs/recharge-alipay-v1.md）。 */
class RechargeServiceImplTest {

    private RechargeServiceImpl service;
    private RechargeRecordMapper rechargeMapper;
    private UserMapper userMapper;
    private PaymentAnomalyMapper anomalyMapper;
    private AlipayGateway gateway;
    private AlipayProperties props;

    @BeforeEach
    void setUp() {
        rechargeMapper = mock(RechargeRecordMapper.class);
        userMapper = mock(UserMapper.class);
        anomalyMapper = mock(PaymentAnomalyMapper.class);
        gateway = mock(AlipayGateway.class);
        props = mock(AlipayProperties.class);

        service = new RechargeServiceImpl();
        ReflectionTestUtils.setField(service, "rechargeMapper", rechargeMapper);
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "anomalyMapper", anomalyMapper);
        ReflectionTestUtils.setField(service, "alipayGateway", gateway);
        ReflectionTestUtils.setField(service, "alipayProperties", props);
        ReflectionTestUtils.setField(service, "maxAmount", new BigDecimal("5000"));
        // 站内信旁路：mock 即可（到账逻辑不应依赖通知是否写成功）
        ReflectionTestUtils.setField(service, "notifyService",
                mock(com.petmall.service.NotifyService.class));
    }

    private RechargeRecord record(String status, String amount, String tradeNo) {
        RechargeRecord r = new RechargeRecord();
        r.setRechargeNo("RC123");
        r.setUserId(1L);
        r.setStatus(status == null ? null : Integer.valueOf(status));
        r.setAmount(new BigDecimal(amount));
        r.setTradeNo(tradeNo);
        return r;
    }

    @Test
    void createRecharge_amountValidation() {
        assertThrows(IllegalArgumentException.class, () -> service.createAlipayRecharge(1L, BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> service.createAlipayRecharge(1L, new BigDecimal("6000")));

        String no = service.createAlipayRecharge(1L, new BigDecimal("100.00"));
        assertTrue(no.startsWith("RC"));
        verify(rechargeMapper).insert(any(RechargeRecord.class));
    }

    @Test
    void confirm_normalPayment_paid() {
        when(rechargeMapper.selectByRechargeNo("RC123")).thenReturn(record("0", "100.00", null));
        when(rechargeMapper.confirmPaid(eq("RC123"), eq("T1"), eq(1))).thenReturn(1);
        when(userMapper.updateBalance(eq(1L), any(BigDecimal.class))).thenReturn(1);

        assertEquals(AlipayPayResult.PAID,
                service.confirmAlipayPayment("RC123", "T1", new BigDecimal("100.00")));
        verify(rechargeMapper).confirmPaid(eq("RC123"), eq("T1"), eq(1));
        verify(userMapper).updateBalance(eq(1L), any(BigDecimal.class));
    }

    @Test
    void confirm_duplicateCallback_neverAddBalanceTwice() {
        when(rechargeMapper.selectByRechargeNo("RC123")).thenReturn(record("1", "100.00", "T1"));

        assertEquals(AlipayPayResult.DUPLICATE,
                service.confirmAlipayPayment("RC123", "T1", new BigDecimal("100.00")));
        verify(userMapper, never()).updateBalance(anyLong(), any(BigDecimal.class));
        verify(rechargeMapper, never()).confirmPaid(anyString(), anyString(), anyInt());
    }

    @Test
    void confirm_concurrentDuplicate_noSecondCredit() {
        when(rechargeMapper.selectByRechargeNo("RC123")).thenReturn(record("0", "100.00", null));
        when(rechargeMapper.confirmPaid(anyString(), anyString(), anyInt())).thenReturn(0); // 被别人抢先

        assertEquals(AlipayPayResult.DUPLICATE,
                service.confirmAlipayPayment("RC123", "T1", new BigDecimal("100.00")));
        verify(userMapper, never()).updateBalance(anyLong(), any(BigDecimal.class)); // 关键：不加第二次
    }

    @Test
    void confirm_amountMismatch_refundAndAnomaly() {
        when(rechargeMapper.selectByRechargeNo("RC123")).thenReturn(record("0", "100.00", null));
        when(gateway.refund(anyString(), anyString(), any(BigDecimal.class))).thenReturn(true);

        assertEquals(AlipayPayResult.ANOMALY,
                service.confirmAlipayPayment("RC123", "T1", new BigDecimal("1.00"))); // 回调金额被篡改
        verify(rechargeMapper).markAbnormal("RC123", "T1");
        verify(anomalyMapper).insert(any(PaymentAnomaly.class));
        verify(gateway).refund(eq("T1"), eq("RC123"), any(BigDecimal.class)); // 原路退款
        verify(userMapper, never()).updateBalance(anyLong(), any(BigDecimal.class));
    }

    @Test
    void confirm_missingRecharge_recordAnomaly() {
        when(rechargeMapper.selectByRechargeNo("NOPE")).thenReturn(null);

        assertEquals(AlipayPayResult.ANOMALY,
                service.confirmAlipayPayment("NOPE", "T1", new BigDecimal("100.00")));
        verify(anomalyMapper).insert(any(PaymentAnomaly.class));
    }

    @Test
    void confirm_paidWithDifferentTradeNo_anomaly() {
        when(rechargeMapper.selectByRechargeNo("RC123")).thenReturn(record("1", "100.00", "T1"));

        assertEquals(AlipayPayResult.ANOMALY,
                service.confirmAlipayPayment("RC123", "T2", new BigDecimal("100.00")));
        verify(anomalyMapper).insert(any(PaymentAnomaly.class));
    }
}
