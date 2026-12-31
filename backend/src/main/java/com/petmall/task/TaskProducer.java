package com.petmall.task;

import com.alibaba.fastjson.JSON;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendResult;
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
 * 延时任务的生产端（docs/TODO.md 第 7 项）。
 *
 * <p>照抄 {@code NotifyProducer} 的两条纪律（启动失败不抛异常、发送失败只 warn），
 * 但这里"发送失败只 warn"多一层底气：任务消息丢了不会丢业务——
 * 三个扫表兜底任务只是降了频，最坏情况延后一轮被扫表补上。
 */
@Component
public class TaskProducer {
    private static final Logger log = LoggerFactory.getLogger(TaskProducer.class);

    @Autowired private TaskProperties props;

    private volatile DefaultMQProducer producer;
    private volatile boolean available;
    private boolean starting;

    @PostConstruct
    public void init() {
        start();
    }

    @PreDestroy
    public void destroy() {
        shutdownQuietly(producer);
        producer = null;
        available = false;
    }

    public synchronized void start() {
        if (!props.isEnabled() || available || starting) {
            return;
        }
        starting = true;
        DefaultMQProducer p = null;
        try {
            p = new DefaultMQProducer(props.getProducerGroup());
            p.setNamesrvAddr(props.getNameServer());
            p.setSendMsgTimeout(props.getSendTimeoutMs());
            p.setRetryTimesWhenSendFailed(1);
            p.start();
            producer = p;
            available = true;
            log.info("延时任务 MQ 已连接 nameServer={} topic={}", props.getNameServer(), props.getTopic());
        } catch (Exception e) {
            shutdownQuietly(p);
            log.warn("延时任务 MQ 连接失败，回退到扫表兜底（{}ms 后重连）nameServer={}: {}",
                    props.getReconnectMs(), props.getNameServer(), e.getMessage());
        } finally {
            starting = false;
        }
    }

    @Scheduled(initialDelay = 60_000L, fixedDelayString = "${petmall.task.reconnect-ms:60000}")
    public void reconnectIfNeeded() {
        if (!available) {
            start();
        }
    }

    public boolean isAvailable() {
        return available;
    }

    /** 投一条延时任务。失败只 warn——扫表兜底还在，丢不了业务。 */
    public void send(TaskEvent event, long delaySeconds) {
        DefaultMQProducer p = producer;
        if (!available || p == null) {
            log.debug("延时任务跳过（MQ 不可用，由扫表兜底）type={} bizId={}", event.getType(), event.getBizId());
            return;
        }
        try {
            byte[] body = JSON.toJSONString(event).getBytes(StandardCharsets.UTF_8);
            // key 用业务 ID：同一订单/支付单的任务进同一队列，链式投递顺序确定
            Message msg = new Message(props.getTopic(), event.getType(),
                    String.valueOf(event.getBizId()), body);
            if (delaySeconds > 0) {
                // RocketMQ 5 定时消息：按"绝对投递时间"投递（与 NotifyProducer 同一用法）
                msg.setDeliverTimeMs(System.currentTimeMillis() + delaySeconds * 1000L);
            }
            SendResult r = p.send(msg);
            log.debug("延时任务已投递 type={} bizId={} step={} msgId={}",
                    event.getType(), event.getBizId(), event.getStep(), r.getMsgId());
        } catch (Exception e) {
            log.warn("延时任务投递失败（由扫表兜底）type={} bizId={}: {}",
                    event.getType(), event.getBizId(), e.getMessage());
        }
    }

    private static void shutdownQuietly(DefaultMQProducer p) {
        try {
            if (p != null) {
                p.shutdown();
            }
        } catch (Exception ignored) {
            // 关闭失败不影响降级
        }
    }
}
