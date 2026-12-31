package com.petmall.task;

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
 * 延时任务的消费端（docs/TODO.md 第 7 项）。
 *
 * <p>只做"解析事件 → 按类型派发给对应 service"，业务判断（订单还是不是待支付、
 * 支付单还是不是待支付）全部在 service 里回源查库完成——和站内信消费端同一原则。
 *
 * <p>消费失败返回 RECONSUME_LATER 交给 RocketMQ 重试；重试耗尽进
 * {@code %DLQ%petmall-task-consumer}。即便整条消息链路失败，业务也只是延后：
 * 三个扫表兜底任务仍在跑（已降频），这是本改造"消息是快路径、扫表是兜底"的分工。
 */
@Component
public class TaskConsumer {
    private static final Logger log = LoggerFactory.getLogger(TaskConsumer.class);

    @Autowired private TaskProperties props;
    @Autowired private com.petmall.service.OrderService orderService;
    @Autowired private com.petmall.service.RechargeService rechargeService;
    @Autowired private com.petmall.service.LogisticsService logisticsService;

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
                        TaskEvent event = JSON.parseObject(
                                new String(msg.getBody(), StandardCharsets.UTF_8), TaskEvent.class);
                        if (event == null || event.getBizId() == null || taskType(event.getType()) == null) {
                            // 毒消息：结构不对就吞掉，别在重试里滚 16 次再进 DLQ
                            log.warn("延时任务格式非法，丢弃: {}",
                                    new String(msg.getBody(), StandardCharsets.UTF_8));
                            continue;
                        }
                        dispatch(event);
                    } catch (Exception e) {
                        log.warn("延时任务消费失败，交给 RocketMQ 重试: {}", e.getMessage());
                        return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                    }
                }
                return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
            });
            c.start();
            consumer = c;
            available = true;
            log.info("延时任务消费者已启动 group={} topic={}", props.getConsumerGroup(), props.getTopic());
        } catch (Exception e) {
            shutdownQuietly(c);
            log.warn("延时任务消费者启动失败，{}ms 后重连（期间由扫表兜底）: {}",
                    props.getReconnectMs(), e.getMessage());
        } finally {
            starting = false;
        }
    }

    private void dispatch(TaskEvent event) {
        switch (taskType(event.getType())) {
            case ORDER_TIMEOUT_CANCEL:
                orderService.cancelTimeoutOrder(event.getBizId());
                break;
            case ORDER_RECONCILE:
                orderService.reconcileAlipayOrder(event.getBizId(), event.getStep());
                break;
            case RECHARGE_RECONCILE:
                rechargeService.reconcileRecharge(event.getBizId(), event.getStep());
                break;
            case LOGISTICS_ADVANCE:
                logisticsService.advanceNode(event.getBizId(), event.getStep());
                break;
            default:
                log.warn("未知延时任务类型，丢弃 type={} bizId={}", event.getType(), event.getBizId());
        }
    }

    private static TaskType taskType(String name) {
        if (name == null) {
            return null;
        }
        try {
            return TaskType.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Scheduled(initialDelay = 90_000L, fixedDelayString = "${petmall.task.reconnect-ms:60000}")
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
