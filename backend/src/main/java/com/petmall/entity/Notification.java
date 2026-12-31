package com.petmall.entity;

import lombok.Data;

import java.util.Date;

/**
 * 站内信（docs/trade/in-site-notification-v1.md §5）。
 *
 * <p>唯一键 `(event_id, user_id)` 是幂等的唯一依靠：MQ 重投、补漏任务重发都靠它挡住重复。
 * `event_id` 用「类型:业务ID」（AI 额度类带日期），**不用 MQ 的 msgId** —— 重发时 msgId 会变。
 */
@Data
public class Notification {
    private Long id;
    private Long userId;
    private String type;
    private String title;
    private String content;
    private String bizType;
    private Long bizId;
    private String eventId;
    private Integer isRead;
    private Date readAt;
    private Date createTime;
}
