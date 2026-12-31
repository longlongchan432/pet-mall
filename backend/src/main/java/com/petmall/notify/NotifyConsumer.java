package com.petmall.notify;

import com.alibaba.fastjson.JSON;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.common.message.MessageExt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;

/**
 * 站内信事件的消费端（docs/trade/in-site-notification-v1.md §7）。
 *
 * <p>独立成类而不是塞进 producer：Spring Boot 2.6+ 默认禁止循环依赖，
 * 消费者依赖 {@link com.petmall.service.NotifyService}，若和 producer 合在一个类里就会形成
 * NotifyService → Producer ↔ 自己 → NotifyService 的环。
 *
 * <p>并发 2：量小，2 个线程足够；同一业务 ID 的消息进同一队列，仍是有序的。
 */
@Component
public class NotifyConsumer {
    private static final Logger log = LoggerFactory.getLogger(NotifyConsumer.class);

    @Autowired private NotifyProperties props;
    @Autowired private com.petmall.service.NotifyService notifyService;

    private volatile DefaultMQPushConsumer consumer;
    private volatile boolean available;
    private boolean starting;

    @PostConstruct
    public void init() {
        start();
    }

    @PreDestroy
    public void destroy() {
        shutdownQuietly(consumer);
        consumer = null;
        available = false;
    }

    public synchronized void start() {
        if (!props.isEnabled() || available || starting) {
            return;
        }
        starting = true;
        DefaultMQPushConsumer c = null;
        try {
            c = new DefaultMQPushConsumer(props.getConsumerGroup());
            c.setNamesrvAddr(props.getNameServer());
            c.setConsumeThreadMin(1);
            c.setConsumeThreadMax(2);
            c.subscribe(props.getTopic(), "*");
            c.registerMessageListener((MessageListenerConcurrently) (msgs, context) -> {
                for (MessageExt msg : msgs) {
                    try {
                        NotifyEvent event = JSON.parseObject(
                                new String(msg.getBody(), StandardCharsets.UTF_8), NotifyEvent.class);
                        if (event == null || NotifyType.of(event.getType()) == null || event.getBizId() == null) {
                            // 毒消息：结构不对就吞掉，别在重试里滚 16 次再进 DLQ
                            log.warn("站内信事件格式非法，丢弃: {}",
                                    new String(msg.getBody(), StandardCharsets.UTF_8));
                            continue;
                        }
                        notifyService.handle(event);
                    } catch (Exception e) {
                        log.warn("站内信消费失败，交给 RocketMQ 重试: {}", e.getMessage());
                        return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                    }
                }
                return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
            });
            c.start();
            consumer = c;
            available = true;
            log.info("站内信消费者已启动 group={} topic={}", props.getConsumerGroup(), props.getTopic());
        } catch (Exception e) {
            shutdownQuietly(c);
            log.warn("站内信消费者启动失败，{}ms 后重连: {}", props.getReconnectMs(), e.getMessage());
        } finally {
            starting = false;
        }
    }

    @Scheduled(initialDelay = 90_000L, fixedDelayString = "${petmall.notify.reconnect-ms:60000}")
    public void reconnectIfNeeded() {
        if (!available) {
            start();
        }
    }

    private static void shutdownQuietly(DefaultMQPushConsumer c) {
        try {
            if (c != null) {
                c.shutdown();
            }
        } catch (Exception ignored) {
            // 降级场景，忽略
        }
    }
}
