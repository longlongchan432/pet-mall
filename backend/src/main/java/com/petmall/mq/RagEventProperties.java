package com.petmall.mq;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * RAG 知识库增量索引事件的配置（docs/ai/rag-event-index-v1.md）。
 *
 * <p>nameServer 的默认值就是虚拟机上那套 2 主 2 从集群，本地开发和容器运行共用同一份地址，
 * 不需要为「本机没装 MQ」做任何特殊处理。
 */
@Data
@Component
@ConfigurationProperties(prefix = "petmall.rag-event")
public class RagEventProperties {
    /** 总开关：关掉等于回到「6 小时全量重建」，不建 producer/consumer */
    private boolean enabled = true;
    private String nameServer = "192.168.100.129:9876;192.168.100.132:9876";
    private String topic = "PETMALL_RAG_INDEX";
    private String producerGroup = "petmall-rag-index-producer";
    private String consumerGroup = "petmall-rag-index-consumer";
    private String aiIndexUrl = "http://127.0.0.1:8082/api/rag/index";
    /** AI 侧共享密钥；为空时不带 header（AI 侧只放行内网来源） */
    private String aiIndexToken = "";
    /** 连不上 broker 时的重连间隔 */
    private long reconnectMs = 60_000L;
    private int sendTimeoutMs = 3000;
    private int httpTimeoutMs = 5000;
}
