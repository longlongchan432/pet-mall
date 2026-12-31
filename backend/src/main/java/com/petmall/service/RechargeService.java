package com.petmall.service;

import com.petmall.pay.AlipayPayResult;
import java.math.BigDecimal;
import java.util.Map;

/** 支付宝充值（docs/payment/recharge-alipay-v1.md）：全自动到账，无人工审核。 */
public interface RechargeService {

    /** 发起充值，返回充值单号（Controller 拿它 buildPagePayForm）。 */
    String createAlipayRecharge(Long userId, BigDecimal amount);

    /** 回调确认到账：幂等 + 金额核对 + 异常退款。 */
    AlipayPayResult confirmAlipayPayment(String rechargeNo, String tradeNo, BigDecimal amount);

    /** 查单状态（前端轮询，必要时主动向支付宝查单）。 */
    Map<String, Object> queryStatus(Long userId, String rechargeNo);

    /** 定时查单补偿：扫描待支付充值单，主动核对支付宝。 */
    int reconcilePendingRecharges();

    /** 支付宝充值查单补偿链：查这笔充值单，仍未支付则投下一条退避消息（step=第几次，0 起）。 */
    void reconcileRecharge(Long recordId, int step);
}
