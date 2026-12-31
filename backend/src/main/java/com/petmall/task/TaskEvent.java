package com.petmall.task;

import lombok.Data;

/**
 * 延时任务事件体。
 *
 * <p>与站内信事件同一纪律：**只带"该做什么 + 哪个业务对象"**，消费端回源查最新状态再决定动作
 * （消息在队列里多躺一会儿也不会做出过期决定——订单已支付/已取消，消费端查到就直接跳过）。
 */
@Data
public class TaskEvent {
    /** {@link TaskType} 枚举名 */
    private String type;
    /** 业务主键：订单 id / 支付单 id / 充值单 id */
    private Long bizId;
    /** 链路步号：查单退避链是第几次（0 起）；物流链是目标节点 seq */
    private int step;
    private long ts;

    public static TaskEvent of(TaskType type, Long bizId, int step) {
        TaskEvent e = new TaskEvent();
        e.setType(type.name());
        e.setBizId(bizId);
        e.setStep(step);
        e.setTs(System.currentTimeMillis());
        return e;
    }
}
