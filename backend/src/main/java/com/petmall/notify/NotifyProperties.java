package com.petmall.notify;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 站内信事件链路配置（docs/trade/in-site-notification-v1.md）。
 *
 * <p>和 RAG 事件共用同一套 2 主 2 从集群与降级策略（见 {@link NotifyProducer}），
 * 只是 topic / group 独立，互不影响：站内信消费失败不会拖累知识库索引。
 */
@Data
@Component
@ConfigurationProperties(prefix = "petmall.notify")
public class NotifyProperties {
    /** 总开关：关掉则不建 producer/consumer，业务照常（通知静默丢失） */
    private boolean enabled = true;
    private String nameServer = "192.168.100.129:9876;192.168.100.132:9876";
    private String topic = "PETMALL_NOTIFY";
    private String producerGroup = "petmall-notify-producer";
    private String consumerGroup = "petmall-notify-consumer";
    private long reconnectMs = 60_000L;
    private int sendTimeoutMs = 3000;
    /** AI 服务写站内信用的内部共享密钥；为空时只放行内网来源 */
    private String internalToken = "";
}
