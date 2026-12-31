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
 * 站内信死信队列管理（docs/trade/in-site-notification-v1.md §7.4）：查看 + 一键重投。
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

    /** 从上次处理到的位点开始读；没有记录就从最早开始。 */
    private long startOffset(DefaultMQPullConsumer consumer, MessageQueue mq) throws Exception {
        long min = consumer.minOffset(mq);
        long max = consumer.maxOffset(mq);
        long saved = -1L;
        try {
            saved = consumer.fetchConsumeOffset(mq, false);
        } catch (Exception ignored) {
            // 还没存过位点
        }
        long offset = saved < 0 ? min : saved;
        if (offset < min) {
            offset = min;
        }
        if (offset > max) {
            offset = max;
        }
        return offset;
    }

    /** 列出死信队列里"还没被重投过"的消息（只读，不动位点）。 */
    public List<Map<String, Object>> list(int maxPerQueue) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!props.isEnabled()) {
            return out;
        }
        int max = Math.min(Math.max(1, maxPerQueue), MAX_PER_QUEUE);
        DefaultMQPullConsumer consumer = newConsumer();
        try {
            consumer.start();
            Set<MessageQueue> queues = consumer.fetchSubscribeMessageQueues(dlqTopic());
            if (queues == null) {
                return out;
            }
            for (MessageQueue mq : queues) {
                long offset = startOffset(consumer, mq);
                PullResult result = consumer.pull(mq, "*", offset, max);
                // pull 在 NO_NEW_MSG / OFFSET_ILLEGAL 等状态下 msgFoundList 可能为 null，
                // 直接 for-each 会 NPE，被外层 catch 吞掉后前端只看到"空列表"（实测踩过）
                List<MessageExt> found = result == null ? null : result.getMsgFoundList();
                if (found == null) {
                    continue;
                }
                for (MessageExt m : found) {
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
            log.info("读取死信队列 {} 失败（可能为空）: {}", dlqTopic(), String.valueOf(e));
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
            if (queues == null) {
                return 0;
            }
            for (MessageQueue mq : queues) {
                long offset = startOffset(consumer, mq);
                PullResult result = consumer.pull(mq, "*", offset, max);
                List<MessageExt> msgs = result == null ? null : result.getMsgFoundList();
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
                // 位点前移并落盘：用固定 group 才能让"下次只看到新死信"这件事成立
                consumer.updateConsumeOffset(mq, result.getNextBeginOffset());
                try {
                    consumer.getOffsetStore().persist(mq);
                } catch (Exception ignored) {
                    // 位点落盘失败只影响下一次是否重复展示，不影响已重投的消息
                }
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
        // 固定管理 group：位点能落盘，重投过的不再重复展示/重复投递。
        // （之前用随机 group，每次调用都从最早开始，同一批死信会反复出现）
        DefaultMQPullConsumer consumer = new DefaultMQPullConsumer("petmall-notify-dlq-admin");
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
