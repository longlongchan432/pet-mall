package com.petmall.notify;

import lombok.Data;

/**
 * 站内信事件体（docs/trade/in-site-notification-v1.md §6）。
 *
 * <p>纪律：**只带"发生了什么 + 哪个业务对象"**，不带接收人、不带业务文案。
 * 接收人与文案都由消费端回源查库生成 —— 消息在队列里躺一会儿也不会带出过期信息
 * （和 RAG 那条「只传 productId、文本回源拉」同一个原则）。
 */
@Data
public class NotifyEvent {
    /** 幂等键：`类型:业务ID`；延时类事件必须显式给，避免重投时重复 */
    private String eventId;
    private String type;
    private String bizType;
    private Long bizId;
    /** 延时秒数：>0 时用 RocketMQ 定时消息；0 表示立即投递 */
    private long delaySeconds;
    private long ts;

    public static NotifyEvent of(NotifyType type, String bizType, Long bizId) {
        NotifyEvent e = new NotifyEvent();
        e.setType(type.name());
        e.setBizType(bizType);
        e.setBizId(bizId);
        e.setEventId(type.name() + ":" + bizId);
        e.setTs(System.currentTimeMillis());
        return e;
    }
}
