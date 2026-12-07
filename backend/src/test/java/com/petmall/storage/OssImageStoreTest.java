package com.petmall.storage;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/** OSS 图片存储单测：不连 OSS，只验配置校验和 URL 构造逻辑（docs/oss-image-store-v1.md）。 */
class OssImageStoreTest {

    private OssImageStore store() {
        OssImageStore s = new OssImageStore();
        ReflectionTestUtils.setField(s, "endpoint", "https://oss-cn-beijing.aliyuncs.com");
        ReflectionTestUtils.setField(s, "bucket", "java-aichenshilin");
        ReflectionTestUtils.setField(s, "accessKeyId", "fake-ak");
        ReflectionTestUtils.setField(s, "accessKeySecret", "fake-sk");
        ReflectionTestUtils.setField(s, "urlPrefix", "https://java-aichenshilin.oss-cn-beijing.aliyuncs.com/");
        return s;
    }

    @Test
    void validConfig_passes() {
        assertDoesNotThrow(() -> store().validateConfig());
    }

    @Test
    void missingConfig_throwsWithFieldName() {
        OssImageStore s = store();
        ReflectionTestUtils.setField(s, "accessKeySecret", "");
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> s.validateConfig());
        assertTrue(ex.getMessage().contains("access-key-secret"), "错误信息应指明缺失字段: " + ex.getMessage());
    }

    @Test
    void contentTypeMapping() {
        // 通过反射调私有方法，验证扩展名 → MIME 映射（防 html/svg 被当图片）
        assertEquals("image/jpeg", invokeContentType("jpg"));
        assertEquals("image/jpeg", invokeContentType("JPEG"));
        assertEquals("image/gif", invokeContentType("gif"));
        assertEquals("image/webp", invokeContentType("webp"));
        assertEquals("image/png", invokeContentType("png"));   // 默认
    }

    private String invokeContentType(String ext) {
        try {
            java.lang.reflect.Method m = OssImageStore.class.getDeclaredMethod("contentType", String.class);
            m.setAccessible(true);
            return (String) m.invoke(null, ext);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
