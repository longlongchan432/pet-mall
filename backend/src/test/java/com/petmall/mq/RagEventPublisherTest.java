package com.petmall.mq;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * RAG 索引事件的发布时机（docs/ai/rag-event-index-v1.md §4.4）。
 *
 * <p>最关键的一条：事务回滚时**绝不能**发消息，否则 AI 侧按「新数据」重建了索引，
 * 而库里是回滚后的旧数据，索引与库永久不一致（只有下一次全量重建才会纠正）。
 */
@ExtendWith(MockitoExtension.class)
class RagEventPublisherTest {

    @Mock
    private RagMqClient mqClient;

    @InjectMocks
    private RagEventPublisher publisher;

    @AfterEach
    void clearTx() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void 无事务时立即发送() {
        when(mqClient.isAvailable()).thenReturn(true);

        publisher.publishReview(9L);

        verify(mqClient).send(9L, RagEventPublisher.REVIEW_CHANGED);
    }

    @Test
    void 有事务时提交后才发送() {
        when(mqClient.isAvailable()).thenReturn(true);
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishProduct(7L);

        // 事务还没提交，一条都不该发出去
        verify(mqClient, never()).send(anyLong(), anyString());

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }
        verify(mqClient).send(7L, RagEventPublisher.PRODUCT_UPDATED);
    }

    @Test
    void 事务回滚时不发送() {
        when(mqClient.isAvailable()).thenReturn(true);
        TransactionSynchronizationManager.initSynchronization();

        publisher.publishProduct(7L);

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        }
        verify(mqClient, never()).send(anyLong(), anyString());
    }

    @Test
    void MQ不可用时静默跳过() {
        when(mqClient.isAvailable()).thenReturn(false);

        publisher.publishProduct(7L);

        verify(mqClient, never()).send(anyLong(), anyString());
    }

    @Test
    void productId为空时跳过() {
        publisher.publishProduct(null);

        verify(mqClient, never()).send(anyLong(), anyString());
    }
}
