package com.petmall.task;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 延时任务链路配置（docs/TODO.md 第 7 项：定时扫表 → RocketMQ 延时消息）。
 *
 * <p>与站内信（{@code PETMALL_NOTIFY}）共用同一套 RocketMQ 集群，但 topic/group 独立：
 * 站内信是旁路通知，这里是碰资金/库存的业务任务，混在一个 topic 里
 * 一边消费失败重试会拖累另一边，排障时也分不清是谁的积压。
 */
@Data
@Component
@ConfigurationProperties(prefix = "petmall.task")
public class TaskProperties {
    /** 总开关：关掉则只跑降频后的扫表兜底，行为回到改造前 */
    private boolean enabled = true;
    private String nameServer = "192.168.100.129:9876;192.168.100.132:9876";
    private String topic = "PETMALL_TASK";
    private String producerGroup = "petmall-task-producer";
    private String consumerGroup = "petmall-task-consumer";
    private long reconnectMs = 60_000L;
    private int sendTimeoutMs = 3000;
}
