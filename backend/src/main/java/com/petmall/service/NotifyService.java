package com.petmall.service;

import com.petmall.entity.Notification;
import com.petmall.notify.NotifyEvent;
import com.petmall.notify.NotifyType;

import java.util.List;

/**
 * 站内信（docs/trade/in-site-notification-v1.md）。
 *
 * <p>职责边界：
 * <ul>
 *   <li>{@link #publish} —— 业务侧只调这个，把"发生了什么"丢进 MQ，事务提交后才发；</li>
 *   <li>{@link #handle} —— 消费端：回源解析接收人 + 落库（唯一键幂等）；</li>
 *   <li>{@link #create} —— 不走 MQ 的直写入口（AI 额度提醒、补漏任务）；</li>
 * </ul>
 */
public interface NotifyService {

    /** 发一条即时事件（业务侧调用，afterCommit 才真正发出）。 */
    void publish(NotifyType type, String bizType, Long bizId);

    /** 发一条延时事件。 */
    void publishDelay(NotifyType type, String bizType, Long bizId, long delaySeconds, String eventId);

    /** 消费端：解析接收人并写入通知（幂等）。 */
    void handle(NotifyEvent event);

    /** 直写一条通知（不走 MQ）。返回 true 表示新插入，false 表示幂等命中已存在。 */
    boolean create(Long userId, NotifyType type, String title, String content,
                   String bizType, Long bizId, String eventId);

    List<Notification> list(Long userId, boolean onlyUnread, int page, int size);

    int count(Long userId, boolean onlyUnread);

    int unreadCount(Long userId);

    boolean markRead(Long userId, Long id);

    int markAllRead(Long userId);
}
