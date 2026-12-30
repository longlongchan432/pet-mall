package com.petmall.notify;

import com.alibaba.fastjson.JSON;
import org.apache.rocketmq.client.consumer.DefaultMQPullConsumer;
import org.apache.rocketmq.client.consumer.PullResult;
import org.apache.rocketmq.common.message.MessageExt;
import org.apache.rocketmq.common.message.MessageQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 站内信死信队列管理（docs/in-site-notification-v1.md §7.4）：查看 + 一键重投。
 *
 * <p>消费 16 次仍失败的消息会进 RocketMQ 的 {@code %DLQ%<consumerGroup>}。
 * 这里用一次性的 PullConsumer 读它（不常驻、不占连接），重投就是把原 body 解析成事件、
 * 清掉延时后重新发到正常 topic —— 正常链路会按最新业务状态重新生成文案。
 *
 * <p>注意：重投完会把消费位点前移，避免同一条死信被反复重投；毒消息（body 解析不出来）直接跳过。
 */
@Component
public class NotifyDlqAdmin {
    private static final Logger log = LoggerFactory.getLogger(NotifyDlqAdmin.class);
    private static final int MAX_PER_QUEUE = 32;

    @Autowired private NotifyProperties props;
    @Autowired private NotifyProducer producer;

    private String dlqTopic() {
        return "%DLQ%" + props.getConsumerGroup();
    }

    /** 列出死信队列里的消息（只读，不动位点）。 */
    public List<Map<String, Object>> list(int maxPerQueue) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!props.isEnabled()) {
            return out;
        }
        int max = Math.min(Math.max(1, maxPerQueue), MAX_PER_QUEUE);
        DefaultMQPullConsumer consumer = newConsumer();
        try {
            consumer.start();
            for (MessageQueue mq : consumer.fetchSubscribeMessageQueues(dlqTopic())) {
                long offset = Math.max(0, consumer.minOffset(mq));
                PullResult result = consumer.pull(mq, "*", offset, max);
                for (MessageExt m : result.getMsgFoundList()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("msgId", m.getMsgId());
                    row.put("queueId", m.getQueueId());
                    row.put("offset", m.getQueueOffset());
                    row.put("bornTime", m.getBornTimestamp());
                    row.put("reconsumeTimes", m.getReconsumeTimes());
                    row.put("tag", m.getTags());
                    row.put("body", new String(m.getBody(), StandardCharsets.UTF_8));
                    out.add(row);
                }
            }
        } catch (Exception e) {
            // 队列不存在（还没产生死信）也会走到这里，属正常
            log.info("读取死信队列 {} 失败（可能为空）: {}", dlqTopic(), e.getMessage());
        } finally {
            shutdown(consumer);
        }
        return out;
    }

    /** 一键重投：把每个队列里最早的 maxPerQueue 条死信重新投递到正常 topic，返回重投条数。 */
    public int replay(int maxPerQueue) {
        if (!props.isEnabled() || !producer.isAvailable()) {
            log.warn("死信重投跳过：MQ 未启用或生产端不可用");
            return 0;
        }
        int max = Math.min(Math.max(1, maxPerQueue), MAX_PER_QUEUE);
        int replayed = 0;
        DefaultMQPullConsumer consumer = newConsumer();
        try {
            consumer.start();
            Set<MessageQueue> queues = consumer.fetchSubscribeMessageQueues(dlqTopic());
            for (MessageQueue mq : queues) {
                long offset = Math.max(0, consumer.minOffset(mq));
                PullResult result = consumer.pull(mq, "*", offset, max);
                List<MessageExt> msgs = result.getMsgFoundList();
                if (msgs == null || msgs.isEmpty()) {
                    continue;
                }
                for (MessageExt m : msgs) {
                    NotifyEvent event = parse(m);
                    if (event == null) {
                        log.warn("死信消息无法解析，跳过 msgId={} body={}", m.getMsgId(),
                                new String(m.getBody(), StandardCharsets.UTF_8));
                        continue;
                    }
                    // 重投是为了"现在补上"，不能还按原来的延时再等一遍
                    event.setDelaySeconds(0);
                    producer.send(event);
                    replayed++;
                }
                // 处理过的位点前移，避免下次又把同一批重投一遍
                consumer.updateConsumeOffset(mq, result.getNextBeginOffset());
            }
        } catch (Exception e) {
            log.warn("死信重投失败: {}", e.getMessage());
        } finally {
            shutdown(consumer);
        }
        if (replayed > 0) {
            log.info("死信重投完成 {} 条 topic={}", replayed, dlqTopic());
        }
        return replayed;
    }

    private static NotifyEvent parse(MessageExt m) {
        try {
            NotifyEvent e = JSON.parseObject(new String(m.getBody(), StandardCharsets.UTF_8), NotifyEvent.class);
            if (e == null || NotifyType.of(e.getType()) == null || e.getBizId() == null) {
                return null;
            }
            return e;
        } catch (Exception ex) {
            return null;
        }
    }

    private DefaultMQPullConsumer newConsumer() {
        // 用随机 group 做"只读巡检"，避免和真实消费者抢同一批位点
        DefaultMQPullConsumer consumer =
                new DefaultMQPullConsumer("petmall-notify-dlq-admin-" + System.currentTimeMillis());
        consumer.setNamesrvAddr(props.getNameServer());
        return consumer;
    }

    private static void shutdown(DefaultMQPullConsumer c) {
        try {
            c.shutdown();
        } catch (Exception ignored) {
            // 关闭失败不影响结果
        }
    }
}
