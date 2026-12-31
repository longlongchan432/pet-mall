package com.petmall.service;

import java.math.BigDecimal;
import java.util.Map;

/** 银联支付（docs/payment/unionpay-v1.md）：发起表单 + 异步通知确认。 */
public interface UnionpayService {
    /** 生成订单支付的自动提交表单。 */
    String buildPayForm(Long orderId, Long userId) throws Exception;

    /**
     * 银联后台通知确认：金额校验、幂等、条件更新余额/订单状态。
     * 返回 PAID / DUPLICATE / ANOMALY，语义与支付宝一致。
     */
    UnionpayPayResult confirmPayment(String orderNo, String queryId, BigDecimal amount);

    /** 主动向银联查单并同步；通知丢失时前端轮询/定时任务调用。返回是否确认入账。 */
    boolean syncFromUnionpay(String orderNo);

    enum UnionpayPayResult { PAID, DUPLICATE, ANOMALY }
}
