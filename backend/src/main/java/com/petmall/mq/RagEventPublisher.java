package com.petmall.mq;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 商品/评价变更事件的发布入口（docs/ai/rag-event-index-v1.md §4.3 / §4.4）。
 *
 * <p>两条纪律：
 * <ol>
 *   <li><b>事务提交后才发</b>：{@code updateProduct} 在事务里，事务内发消息而后续回滚，
 *       AI 侧已经按"新数据"重建了索引，索引与库不一致且没有机制自愈。放在 afterCommit 里发；
 *       没有事务上下文（Controller 直接调）就立即发。</li>
 *   <li><b>失败只记日志</b>：索引是旁路，broker 不可达 / 发送超时都不能让商品保存失败。</li>
 * </ol>
 */
@Component
public class RagEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(RagEventPublisher.class);

    public static final String PRODUCT_UPDATED = "PRODUCT_UPDATED";
    public static final String REVIEW_CHANGED = "REVIEW_CHANGED";

    @Autowired private RagMqClient mqClient;

    /** 商品增 / 改 / 上下架 / 删除。 */
    public void publishProduct(Long productId) {
        publish(PRODUCT_UPDATED, productId);
    }

    /** 评价发布 / 审核通过 / 拒绝 / 删除——按商品重建，所以不区分动作。 */
    public void publishReview(Long productId) {
        publish(REVIEW_CHANGED, productId);
    }

    private void publish(String eventType, Long productId) {
        if (productId == null) {
            return;
        }
        // broker 不可达时静默跳过：这时改商品不受任何影响，事件由 24h 全量重建兜底
        if (!mqClient.isAvailable()) {
            log.debug("RAG 索引事件跳过（RocketMQ 不可用）productId={} type={}", productId, eventType);
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    mqClient.send(productId, eventType);
                }
            });
        } else {
            mqClient.send(productId, eventType);
        }
    }
}
