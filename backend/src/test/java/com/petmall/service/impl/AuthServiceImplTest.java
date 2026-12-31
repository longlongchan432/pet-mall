package com.petmall.service.impl;

import com.petmall.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 认证 Redis 操作单测（docs/account/auth-redis-optimization-v1.md）。 */
class AuthServiceImplTest {

    private RedissonClient redisson;
    private AuthServiceImpl auth;
    private RAtomicLong failCounter;
    private RAtomicLong version;
    private RBucket<String> lock;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisson = mock(RedissonClient.class);
        auth = new AuthServiceImpl();
        ReflectionTestUtils.setField(auth, "redisson", redisson);
        ReflectionTestUtils.setField(auth, "maxFail", 5);
        ReflectionTestUtils.setField(auth, "lockMinutes", 30);
        ReflectionTestUtils.setField(auth, "failWindowMinutes", 15);

        failCounter = mock(RAtomicLong.class);
        version = mock(RAtomicLong.class);
        lock = mock(RBucket.class);

        // 按 key 前缀返回不同 mock
        Mockito.when(redisson.getAtomicLong(startsWith("petmall:auth:fail:"))).thenReturn(failCounter);
        Mockito.when(redisson.getAtomicLong(startsWith("petmall:auth:ver:"))).thenReturn(version);
        Mockito.doReturn(lock).when(redisson).getBucket(startsWith("petmall:auth:lock:"));
    }

    @Test
    void loginFailure_locksAfterThreshold() {
        when(failCounter.incrementAndGet()).thenReturn(1L, 2L, 3L, 4L, 5L);

        for (int i = 1; i <= 4; i++) assertFalse(auth.recordFailure("1.2.3.4", "admin"));
        assertTrue(auth.recordFailure("1.2.3.4", "admin"), "第 5 次失败应触发锁定");

        verify(lock).set(eq("1"), eq(30L), any());
        verify(failCounter).delete();
    }

    @Test
    void isLocked_readsLockBucket() {
        when(lock.isExists()).thenReturn(true);
        assertTrue(auth.isLocked("1.2.3.4", "admin"));
        when(lock.isExists()).thenReturn(false);
        assertFalse(auth.isLocked("1.2.3.4", "admin"));
    }

    @Test
    void clearFailures_deletesBothKeys() {
        auth.clearFailures("1.2.3.4", "admin");
        verify(failCounter).delete();
        verify(lock).delete();
    }

    @Test
    void getVersion_initializesAndReturnsOne() {
        when(version.isExists()).thenReturn(false);
        assertEquals(1L, auth.getVersion(1L));
        verify(version).set(1L);
    }

    @Test
    void getVersion_readsExisting() {
        when(version.isExists()).thenReturn(true);
        when(version.get()).thenReturn(3L);
        assertEquals(3L, auth.getVersion(1L));
    }

    @Test
    void bumpVersion_increments() {
        when(version.isExists()).thenReturn(true);
        auth.bumpVersion(1L);
        verify(version).incrementAndGet();
    }

    @Test
    void redisDown_degradesGracefully() {
        when(redisson.getAtomicLong(anyString())).thenThrow(new RuntimeException("Redis down"));
        when(redisson.getBucket(anyString())).thenThrow(new RuntimeException("Redis down"));

        assertFalse(auth.isLocked("1.2.3.4", "admin"));   // 不锁
        assertFalse(auth.recordFailure("1.2.3.4", "admin")); // 不抛异常
        assertEquals(-1L, auth.getVersion(1L));           // 哨兵值：读不到 ≠ 版本 1
        assertDoesNotThrow(() -> auth.bumpVersion(1L));   // 静默失败
    }
}
