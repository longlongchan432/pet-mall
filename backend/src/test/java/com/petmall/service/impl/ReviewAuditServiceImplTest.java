package com.petmall.service.impl;

import com.petmall.entity.Review;
import com.petmall.service.ReviewAuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** 评价自动审核规则引擎单测（docs/trade/review-auto-audit-v1.md）。 */
class ReviewAuditServiceImplTest {

    private ReviewAuditServiceImpl audit;
    private RedissonClient redisson;
    private RAtomicLong counter;

    @BeforeEach
    void setUp() {
        redisson = mock(RedissonClient.class);
        counter = mock(RAtomicLong.class);
        Mockito.when(redisson.getAtomicLong(anyString())).thenReturn(counter);
        when(counter.incrementAndGet()).thenReturn(1L);  // 默认低频

        audit = new ReviewAuditServiceImpl();
        ReflectionTestUtils.setField(audit, "redisson", redisson);
        ReflectionTestUtils.setField(audit, "minLength", 5);
        ReflectionTestUtils.setField(audit, "recentWindowMinutes", 10);
        ReflectionTestUtils.setField(audit, "recentThreshold", 3);
    }

    private Review review(String content, int rating) {
        Review r = new Review();
        r.setContent(content);
        r.setRating(rating);
        return r;
    }

    @Test
    void normalReview_passes() {
        assertEquals(ReviewAuditService.Decision.PASS,
                audit.audit(review("商品质量很好，猫咪很喜欢吃", 5), 1L).getDecision());
    }

    @Test
    void tooShort_rejected() {
        ReviewAuditService.Result r = audit.audit(review("好", 5), 1L);
        assertEquals(ReviewAuditService.Decision.REJECT, r.getDecision());
        assertTrue(r.getReason().contains("太短"));
    }

    @Test
    void pureDigits_rejected() {
        assertEquals(ReviewAuditService.Decision.REJECT,
                audit.audit(review("666666", 5), 1L).getDecision());
    }

    @Test
    void repeatChar_rejected() {
        assertEquals(ReviewAuditService.Decision.REJECT,
                audit.audit(review("哈哈哈哈", 5), 1L).getDecision());
    }

    @Test
    void sensitiveWord_rejected() {
        ReviewAuditService.Result r = audit.audit(review("这个东西垃圾得很，不要买", 1), 1L);
        assertEquals(ReviewAuditService.Decision.REJECT, r.getDecision());
        assertTrue(r.getReason().contains("违规"));
    }

    @Test
    void fiveStarWithNegative_manual() {
        ReviewAuditService.Result r = audit.audit(review("五星好评但是真的难用啊朋友", 5), 1L);
        assertEquals(ReviewAuditService.Decision.MANUAL, r.getDecision());
    }

    @Test
    void oneStarWithPositive_manual() {
        ReviewAuditService.Result r = audit.audit(review("一星差评不过质量极佳真的很好", 1), 1L);
        assertEquals(ReviewAuditService.Decision.MANUAL, r.getDecision());
    }

    @Test
    void highFrequency_manual() {
        when(counter.incrementAndGet()).thenReturn(1L, 2L, 3L);
        assertEquals(ReviewAuditService.Decision.PASS, audit.audit(review("质量不错值得买", 5), 1L).getDecision());
        assertEquals(ReviewAuditService.Decision.PASS, audit.audit(review("物流很快包装好", 5), 1L).getDecision());
        ReviewAuditService.Result third = audit.audit(review("猫很爱吃这个味道", 5), 1L);
        assertEquals(ReviewAuditService.Decision.MANUAL, third.getDecision());
        assertTrue(third.getReason().contains("多条"));
    }

    @Test
    void redisDown_stillPasses() {
        when(redisson.getAtomicLong(anyString())).thenThrow(new RuntimeException("Redis down"));
        assertEquals(ReviewAuditService.Decision.PASS,
                audit.audit(review("商品质量很好猫咪喜欢", 5), 1L).getDecision());
    }
}
