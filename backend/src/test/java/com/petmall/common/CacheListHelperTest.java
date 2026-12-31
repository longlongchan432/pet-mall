package com.petmall.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.redisson.api.RBucket;
import org.redisson.api.RKeys;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 列表缓存 + 锁防击穿（docs/infra/list-pagination-cache-v1.md）。 */
class CacheListHelperTest {
    @Mock private RedissonClient redisson;
    @Mock private RBucket<String> bucket;
    @Mock private RLock lock;
    @Mock private RKeys keys;

    private CacheListHelper helper;
    private final ObjectMapper mapper = new ObjectMapper();
    private final TypeReference<Map<String, Object>> type = new TypeReference<Map<String, Object>>() {};

    @BeforeEach
    void setUp() throws Exception {
        MockitoAnnotations.openMocks(this);
        helper = new CacheListHelper();
        java.lang.reflect.Field fr = CacheListHelper.class.getDeclaredField("redisson");
        fr.setAccessible(true); fr.set(helper, redisson);
        java.lang.reflect.Field fo = CacheListHelper.class.getDeclaredField("objectMapper");
        fo.setAccessible(true); fo.set(helper, mapper);
        doReturn(bucket).when(redisson).getBucket(anyString());
        when(redisson.getLock(anyString())).thenReturn(lock);
        when(redisson.getKeys()).thenReturn(keys);
    }

    @Test
    void cacheHit_noDbCall() throws Exception {
        Map<String,Object> cached = new HashMap<>();
        cached.put("list", Arrays.asList("a")); cached.put("total", 1);
        when(bucket.get()).thenReturn(mapper.writeValueAsString(cached));
        AtomicInteger dbCalls = new AtomicInteger();
        Map<String,Object> got = helper.get("user", new HashMap<>(), type, () -> {
            dbCalls.incrementAndGet(); return cached;
        });
        assertEquals(1, got.get("total"));
        assertEquals(0, dbCalls.get(), "缓存命中不应查DB");
    }

    @Test
    void cacheMiss_loadsDbAndWritesCache() throws Exception {
        when(bucket.get()).thenReturn(null);
        when(lock.tryLock(anyLong(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        Map<String,Object> fresh = new HashMap<>();
        fresh.put("list", Arrays.asList("b")); fresh.put("total", 2);
        Map<String,Object> got = helper.get("order", new HashMap<>(), type, () -> fresh);
        assertEquals(2, got.get("total"));
        verify(bucket).set(anyString(), anyLong(), any(TimeUnit.class));
        verify(lock).unlock();
    }

    @Test
    void redisDown_degradesToDb() {
        when(bucket.get()).thenThrow(new RuntimeException("redis down"));
        Map<String,Object> fresh = new HashMap<>(); fresh.put("total", 9);
        Map<String,Object> got = helper.get("product", new HashMap<>(), type, () -> fresh);
        assertEquals(9, got.get("total"), "Redis挂了应降级DB而不是抛异常");
    }

    @Test
    void invalidate_deletesByPattern() {
        doReturn(Arrays.asList("petmall:cache:list:user:abc", "petmall:cache:list:user:def"))
                .when(keys).getKeysByPattern(anyString());
        helper.invalidate("user");
        verify(keys).delete("petmall:cache:list:user:abc", "petmall:cache:list:user:def");
    }
}
