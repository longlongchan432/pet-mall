package com.petmall.service.impl;

import com.petmall.entity.Order;
import com.petmall.entity.Payment;
import com.petmall.entity.PaymentAnomaly;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.PaymentAnomalyMapper;
import com.petmall.mapper.PaymentMapper;
import com.petmall.pay.UnionpayGateway;
import com.petmall.service.UnionpayService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Date;
import java.util.Map;

/**
 * 银联支付业务层。入账逻辑与支付宝同构（金额校验→幂等→条件状态机），
 * 但不改已验证的支付宝代码——银联独立一套，只复用 orderMapper.payIfUnpaid 原子状态机。
 */
@Service
public class UnionpayServiceImpl implements UnionpayService {
    private static final Logger log = LoggerFactory.getLogger(UnionpayServiceImpl.class);
    private static final int METHOD_UNIONPAY = 5;  // payment.payment_method: 1支付宝/4余额/5银联

    @Autowired private UnionpayGateway gateway;
    @Autowired private OrderMapper orderMapper;
    @Autowired private PaymentMapper paymentMapper;
    @Autowired private PaymentAnomalyMapper anomalyMapper;
    @Autowired private com.petmall.service.NotifyService notifyService;
    @Autowired private com.petmall.common.CacheListHelper cacheListHelper;

    @Override
    public String buildPayForm(Long orderId, Long userId) throws Exception {
        if (!gateway.isReady()) throw new IllegalStateException("银联证书未配置或加载失败");
        Order order = orderMapper.selectById(orderId);
        if (order == null || !userId.equals(order.getUserId())) {
            throw new IllegalArgumentException("订单不存在或无权限");
        }
        if (order.getStatus() == null || order.getStatus() != 0) {
            throw new IllegalArgumentException("订单不是待支付状态");
        }
        // 复用同一条待支付记录（paymentNo 用订单号派生，与支付宝共用一张表）
        Payment payment = paymentMapper.selectByOrderId(order.getId());
        if (payment == null) {
            payment = new Payment();
            payment.setPaymentNo("UP" + order.getOrderNo());
            payment.setOrderId(order.getId());
            payment.setOrderNo(order.getOrderNo());
            payment.setAmount(order.getTotalAmount());
            payment.setPaymentMethod(METHOD_UNIONPAY);
            payment.setStatus(0);
            payment.setCreateTime(new Date());
            paymentMapper.insert(payment);
        }
        return gateway.buildPayForm(order.getOrderNo(), order.getTotalAmount(), "宠旅驿站订单 " + order.getOrderNo());
    }

    @Override
    @Transactional
    public UnionpayPayResult confirmPayment(String orderNo, String queryId, BigDecimal amount) {
        Order order = orderMapper.selectByOrderNo(orderNo);
        if (order == null) {
            log.warn("银联通知：订单不存在 orderNo={}", orderNo);
            recordAnomaly(orderNo, queryId, amount, "订单不存在");
            return UnionpayPayResult.ANOMALY;
        }
        if (order.getTotalAmount() == null || order.getTotalAmount().compareTo(amount) != 0) {
            log.error("银联通知金额不一致 orderNo={} 订单={} 回调={}", orderNo, order.getTotalAmount(), amount);
            recordAnomaly(orderNo, queryId, amount, "金额与订单不一致");
            return UnionpayPayResult.ANOMALY;
        }
        Payment payment = paymentMapper.selectByOrderId(order.getId());
        if (payment != null && Integer.valueOf(1).equals(payment.getStatus())) {
            if (queryId != null && queryId.equals(payment.getTradeNo())) {
                return UnionpayPayResult.DUPLICATE;  // 同一笔重复通知
            }
            log.warn("订单 {} 已支付（渠道{}），又收到银联通知 queryId={}", orderNo, payment.getPaymentMethod(), queryId);
            recordAnomaly(orderNo, queryId, amount, "订单已通过其它方式支付");
            return UnionpayPayResult.ANOMALY;
        }
        if (order.getStatus() == null || order.getStatus() != 0) {
            log.warn("订单 {} 状态{}，收到银联通知 queryId={}", orderNo, order.getStatus(), queryId);
            recordAnomaly(orderNo, queryId, amount, "订单状态异常");
            return UnionpayPayResult.ANOMALY;
        }
        if (payment == null) {
            payment = new Payment();
            payment.setPaymentNo("UP" + orderNo);
            payment.setOrderId(order.getId());
            payment.setOrderNo(orderNo);
            payment.setPaymentMethod(METHOD_UNIONPAY);
            payment.setCreateTime(new Date());
        }
        payment.setAmount(amount);
        payment.setTradeNo(queryId);
        payment.setStatus(1);
        payment.setPaymentMethod(METHOD_UNIONPAY);
        payment.setPayTime(new Date());
        payment.setNotifyTime(new Date());
        if (payment.getId() != null) paymentMapper.update(payment);
        else paymentMapper.insert(payment);

        // 与超时取消互斥：只有仍是待支付(0)才置为待发货(1)
        if (orderMapper.payIfUnpaid(order.getId(), new Date()) == 0) {
            throw new RuntimeException("订单状态已变更，请人工核对 orderNo=" + orderNo);
        }
        log.info("银联支付成功 orderNo={} queryId={} amount={}", orderNo, queryId, amount);
        // 通知商家有新订单待发货（与余额/支付宝两条链路保持一致）
        notifyService.publish(com.petmall.notify.NotifyType.ORDER_PAID_TO_MERCHANT, "order", order.getId());
        // 与支付宝同一条纪律：入账后清订单列表缓存，否则刷新还是"待支付"
        cacheListHelper.invalidateAfterCommit("order");
        return UnionpayPayResult.PAID;
    }

    @Override
    public boolean syncFromUnionpay(String orderNo) {
        try {
            Map<String, String> resp = gateway.query(orderNo);
            if (resp == null) return false;
            // 银联金额单位是分；respCode=00 由 gateway.query 保证
            BigDecimal amount = new BigDecimal(resp.get("txnAmt")).divide(new BigDecimal("100"));
            UnionpayPayResult result = confirmPayment(orderNo, resp.get("queryId"), amount);
            if (result == UnionpayPayResult.PAID) {
                log.info("银联查单补偿入账 orderNo={} queryId={}", orderNo, resp.get("queryId"));
                return true;
            }
            return false;
        } catch (Exception e) {
            log.debug("银联查单补偿失败 orderNo={}: {}", orderNo, e.getMessage());
            return false;
        }
    }

    /** 落异常流水。银联侧自动退款接口本次不接（明确不做），handled=0 等人工核对。 */
    private void recordAnomaly(String orderNo, String queryId, BigDecimal amount, String reason) {
        PaymentAnomaly a = new PaymentAnomaly();
        a.setOrderNo(orderNo == null ? "" : orderNo);
        a.setTradeNo(queryId);
        a.setAmount(amount);
        a.setReason("[银联] " + reason);
        a.setAutoRefunded(0);
        a.setHandled(0);
        a.setCreateTime(new Date());
        anomalyMapper.insert(a);
        // 钱的问题必须有人盯：通知管理员
        if (a.getId() != null) {
            notifyService.publish(com.petmall.notify.NotifyType.PAYMENT_ANOMALY,
                    "payment_anomaly", a.getId());
        }
    }
}
