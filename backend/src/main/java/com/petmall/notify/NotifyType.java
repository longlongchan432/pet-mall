package com.petmall.notify;

/**
 * 站内信事件类型（docs/trade/in-site-notification-v1.md §6）。
 *
 * <p>枚举名同时作为 RocketMQ 的 tag 和通知的 `type` 字段，便于按类型排障与筛选。
 */
public enum NotifyType {
    /** 买家付款成功 → 通知商家待发货 */
    ORDER_PAID_TO_MERCHANT,
    /** 商家发货 → 通知买家 */
    ORDER_SHIPPED,
    /** 买家申请退款 → 通知商家处理 */
    REFUND_APPLIED,
    /** 商家处理退款完成（同意/拒绝）→ 通知买家 */
    REFUND_FINISHED,
    /** 待支付即将超时（延时消息） */
    ORDER_PAY_REMIND,
    /** 订单因超时被自动取消 */
    ORDER_TIMEOUT_CANCELLED,
    /** 评价审核结果 */
    REVIEW_AUDITED,
    /** 物流已签收 */
    ORDER_SIGNED,
    /** 买家取消订单 → 通知商家 */
    ORDER_CANCELLED_TO_MERCHANT,
    /** 充值到账 */
    RECHARGE_SUCCESS,
    /** AI 额度用到 80% */
    AI_QUOTA_WARNING,
    /** AI 额度用尽 */
    AI_QUOTA_EXHAUSTED,
    /** 收货后邀评（延时 3 天，到点回查是否已评价） */
    ORDER_REVIEW_INVITE,
    /** 优惠券 24 小时内过期（定时任务扫，不走 MQ） */
    COUPON_EXPIRING,
    /** 商品库存不足（商家侧，按商品合并，1 小时最多 1 条） */
    STOCK_LOW,
    /** 评价被管理员删除（买家侧；数据已删，由删除接口直接写，不走 MQ 回源） */
    REVIEW_DELETED,
    /** 支付异常待处理（管理员侧：钱的问题必须有人盯） */
    PAYMENT_ANOMALY;

    public boolean isAiQuota() {
        return this == AI_QUOTA_WARNING || this == AI_QUOTA_EXHAUSTED;
    }

    public static NotifyType of(String code) {
        if (code == null) {
            return null;
        }
        for (NotifyType t : values()) {
            if (t.name().equals(code)) {
                return t;
            }
        }
        return null;
    }
}
