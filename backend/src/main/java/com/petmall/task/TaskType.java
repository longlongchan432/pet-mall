package com.petmall.task;

/** 延时任务类型（docs/TODO.md 第 7 项的三条链路）。 */
public enum TaskType {
    /** 订单超时取消：下单时投"支付超时"时刻的定时消息，消费端复用 cancelIfUnpaid */
    ORDER_TIMEOUT_CANCEL,
    /** 支付宝订单查单补偿：支付单创建后 30s/1m/2m/5m/10m 退避链 */
    ORDER_RECONCILE,
    /** 支付宝充值查单补偿：充值单创建后同一条退避链 */
    RECHARGE_RECONCILE,
    /** 物流节点推进：发货建单后逐节点定时消息（step=节点 seq） */
    LOGISTICS_ADVANCE
}
