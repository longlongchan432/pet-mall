package com.petmall.pay;

/**
 * 支付宝回调的处理结果。
 *
 * <p>三种情况都要给支付宝回 {@code success}（避免它反复重试），区别只在本地怎么记：
 * 正常入账、重复通知、以及“这笔钱不该收”（已落异常流水并尽量原路退回）。
 */
public enum AlipayPayResult {
    /** 正常入账，订单已置为待发货 */
    PAID,
    /** 同一笔交易的重复通知，已处理过 */
    DUPLICATE,
    /** 订单不该收这笔钱（已支付/已取消/金额不符），已记异常流水 */
    ANOMALY
}
