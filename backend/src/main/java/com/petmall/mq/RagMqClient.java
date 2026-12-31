package com.petmall.mq;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;

/**
 * RocketMQ 收发端（docs/ai/rag-event-index-v1.md §4）。
 *
 * <p>为什么用原生 client 而不是 rocketmq-spring-boot-starter：starter 的自动装配在
 * {@code afterPropertiesSet} 里直接 {@code producer.start()}，连不上 broker 会抛异常，
 * 整个 Spring 上下文起不来。而这是一条「索引旁路」——虚拟机重启时 broker 与后端谁先就绪不确定，
 * 抢在 broker 之前起来就会 crash loop。这里把 start 包在 try/catch 里，失败只降级 + 定时重连，
 * 和项目里 Redis / OSS / 短信「故障降级不阻断」的做法保持一致。
 *
 * <p>消费并发固定 1：一个商品的 chunk 数量很小，串行换「实现简单 + 同 key 顺序确定」。
 */
@Component
public class RagMqClient {
    private static final Logger log = LoggerFactory.getLogger(RagMqClient.class);

    @Autowired private RagEventProperties props;
    @Autowired private RagIndexClient indexClient;

    private volatile DefaultMQProducer producer;
    private volatile DefaultMQPushConsumer consumer;
    /** broker 是否可用；false 时发送端静默跳过，不阻塞任何业务 */
    private volatile boolean available;
    private boolean starting;

    @PostConstruct
    public void init() {
        start();
    }

    @PreDestroy
    public void destroy() {
        shutdownQuietly(producer, consumer);
        producer = null;
        consumer = null;
        available = false;
    }

    /** 启动失败不抛异常：只 warn，交给定时任务重连。 */
    public synchronized void start() {
        if (!props.isEnabled() || available || starting) {
            return;
        }
        starting = true;
        DefaultMQProducer p = null;
        DefaultMQPushConsumer c = null;
        try {
            p = new DefaultMQProducer(props.getProducerGroup());
            p.setNamesrvAddr(props.getNameServer());
            p.setSendMsgTimeout(props.getSendTimeoutMs());
            p.setRetryTimesWhenSendFailed(1);
            p.start();

            c = new DefaultMQPushConsumer(props.getConsumerGroup());
            c.setNamesrvAddr(props.getNameServer());
            c.setConsumeThreadMin(1);
            c.setConsumeThreadMax(1);
            c.subscribe(props.getTopic(), "*");
            c.registerMessageListener((MessageListenerConcurrently) (msgs, context) -> {
                try {
                    Long productId = parseProductId(msgs.get(0).getBody());
                    if (productId == null) {
                        // 毒消息：结构不对就吞掉，别让它在重试里滚 16 次再进 DLQ
                        log.warn("RAG 索引事件格式非法，丢弃: {}", new String(msgs.get(0).getBody(), StandardCharsets.UTF_8));
                        return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                    }
                    indexClient.index(productId);
                    return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
                } catch (Exception e) {
                    log.warn("RAG 索引消费失败，交给 RocketMQ 重试: {}", e.getMessage());
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            });
            c.start();

            producer = p;
            consumer = c;
            available = true;
            log.info("RocketMQ 已连接 nameServer={} topic={} group={}",
                    props.getNameServer(), props.getTopic(), props.getConsumerGroup());
        } catch (Exception e) {
            // 半边启动也要回收，否则每轮重连都会泄漏线程与连接
            shutdownQuietly(p, c);
            // 必须把 nameServer 打出来：RemotingConnectException 的 message 里是 "connect to null failed"，
            // 只打 e.getMessage() 根本看不出连的是哪台，排障时白费一轮
            log.warn("RocketMQ 连接失败，RAG 索引事件降级（{}ms 后重连）nameServer={}: {}",
                    props.getReconnectMs(), props.getNameServer(), e.getMessage());
        } finally {
            starting = false;
        }
    }

    @Scheduled(initialDelay = 60_000L, fixedDelayString = "${petmall.rag-event.reconnect-ms:60000}")
    public void reconnectIfNeeded() {
        if (!available) {
            start();
        }
    }

    public boolean isAvailable() {
        return available;
    }

    /**
     * 发一条索引事件。失败只 warn 返回 false——索引是旁路，绝不能反压商品保存。
     *
     * @param eventType 同时作为 tag（PRODUCT_UPDATED / REVIEW_CHANGED 等，仅用于排障）
     * @param productId 同时作为 key：同一商品的事件进同一队列，天然串行
     */
    public boolean send(Long productId, String eventType) {
        DefaultMQProducer p = producer;
        if (!available || p == null) {
            return false;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("productId", productId);
            body.put("eventType", eventType);
            body.put("ts", System.currentTimeMillis());
            Message msg = new Message(props.getTopic(), eventType, String.valueOf(productId),
                    body.toJSONString().getBytes(StandardCharsets.UTF_8));
            p.send(msg);
            log.debug("RAG 索引事件已发送 productId={} type={}", productId, eventType);
            return true;
        } catch (Exception e) {
            log.warn("RAG 索引事件发送失败 productId={} type={}: {}", productId, eventType, e.getMessage());
            return false;
        }
    }

    private static Long parseProductId(byte[] body) {
        try {
            JSONObject json = JSON.parseObject(new String(body, StandardCharsets.UTF_8));
            return json == null ? null : json.getLong("productId");
        } catch (Exception e) {
            return null;
        }
    }

    private static void shutdownQuietly(DefaultMQProducer p, DefaultMQPushConsumer c) {
        try {
            if (p != null) p.shutdown();
        } catch (Exception ignored) {
            // 关闭失败不影响降级
        }
        try {
            if (c != null) c.shutdown();
        } catch (Exception ignored) {
            // 同上
        }
    }
}
