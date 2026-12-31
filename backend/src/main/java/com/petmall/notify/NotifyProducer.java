package com.petmall.notify;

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
 * 站内信事件的生产端（docs/trade/in-site-notification-v1.md §6）。
 *
 * <p>照抄 {@code RagMqClient} 的两条纪律，理由完全相同：
 * <ol>
 *   <li><b>启动失败不抛异常</b>：broker 与后端谁先就绪不确定，连不上只降级 + 定时重连，
 *       绝不能因为 MQ 把整个 Spring 上下文拖死；</li>
 *   <li><b>发送失败只 warn</b>：站内信是旁路，不能反压下单/发货/退款。</li>
 * </ol>
 *
 * <p>与 RAG 客户端的区别：站内信事件**永远不会因为业务失败而必须重发**（漏了由补漏任务兜底），
 * 所以这里不返回布尔值给调用方，只记日志。
 */
@Component
public class NotifyProducer {
    private static final Logger log = LoggerFactory.getLogger(NotifyProducer.class);

    @Autowired private NotifyProperties props;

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
            log.info("站内信 MQ 已连接 nameServer={} topic={}", props.getNameServer(), props.getTopic());
        } catch (Exception e) {
            shutdownQuietly(p);
            log.warn("站内信 MQ 连接失败，通知事件降级（{}ms 后重连）nameServer={}: {}",
                    props.getReconnectMs(), props.getNameServer(), e.getMessage());
        } finally {
            starting = false;
        }
    }

    @Scheduled(initialDelay = 60_000L, fixedDelayString = "${petmall.notify.reconnect-ms:60000}")
    public void reconnectIfNeeded() {
        if (!available) {
            start();
        }
    }

    public boolean isAvailable() {
        return available;
    }

    /**
     * 发一条通知事件。失败只 warn —— 站内信丢了不能影响业务，漏发由补漏任务补。
     */
    public void send(NotifyEvent event) {
        DefaultMQProducer p = producer;
        if (!available || p == null) {
            log.debug("站内信事件跳过（MQ 不可用）type={} bizId={}", event.getType(), event.getBizId());
            return;
        }
        try {
            byte[] body = JSON.toJSONString(event).getBytes(StandardCharsets.UTF_8);
            // key 用业务 ID：同一订单/商品的事件进同一队列，顺序确定
            Message msg = new Message(props.getTopic(), event.getType(),
                    String.valueOf(event.getBizId()), body);
            if (event.getDelaySeconds() > 0) {
                // RocketMQ 5 定时消息：按"绝对投递时间"投递（客户端 5.3.2 提供 setDeliverTimeMs）
                msg.setDeliverTimeMs(System.currentTimeMillis() + event.getDelaySeconds() * 1000L);
            }
            SendResult r = p.send(msg);
            log.debug("站内信事件已发送 type={} bizId={} msgId={}",
                    event.getType(), event.getBizId(), r.getMsgId());
        } catch (Exception e) {
            log.warn("站内信事件发送失败 type={} bizId={}: {}", event.getType(), event.getBizId(), e.getMessage());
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
