package com.petmall.storage;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 图片存储统一到 OSS 后的回归（2026-12-29）。
 *
 * <p>两条关键行为：
 * <ol>
 *   <li>凭据不全时**不能抛异常**——本地开发常常没配 OSS，后端起不来就全废了；只降级上传这一个动作；</li>
 *   <li>真的点上传时给一句明确的错误，而不是悄悄存到本机磁盘（local 实现已删除）。</li>
 * </ol>
 */
class ImageStoreTest {

    private static OssImageStore storeWith(String endpoint, String bucket, String ak, String sk, String prefix) {
        OssImageStore store = new OssImageStore();
        ReflectionTestUtils.setField(store, "endpoint", endpoint);
        ReflectionTestUtils.setField(store, "bucket", bucket);
        ReflectionTestUtils.setField(store, "accessKeyId", ak);
        ReflectionTestUtils.setField(store, "accessKeySecret", sk);
        ReflectionTestUtils.setField(store, "urlPrefix", prefix);
        ReflectionTestUtils.invokeMethod(store, "validateConfig");
        return store;
    }

    @Test
    void 凭据不全时只降级不抛异常() {
        OssImageStore store = storeWith("https://oss-cn-beijing.aliyuncs.com",
                "java-aichenshilin", "", "", "https://java-aichenshilin.oss-cn-beijing.aliyuncs.com");

        assertEquals(Boolean.FALSE, ReflectionTestUtils.getField(store, "configured"),
                "缺 AK 应记为未配置，而不是让 Spring 启动失败");
    }

    @Test
    void 凭据齐全时标记为可用() {
        OssImageStore store = storeWith("https://oss-cn-beijing.aliyuncs.com",
                "java-aichenshilin", "ak", "sk", "https://java-aichenshilin.oss-cn-beijing.aliyuncs.com");

        assertEquals(Boolean.TRUE, ReflectionTestUtils.getField(store, "configured"));
    }

    @Test
    void 未配置时上传给出明确错误() {
        OssImageStore store = storeWith("https://oss-cn-beijing.aliyuncs.com",
                "java-aichenshilin", "", "", "https://java-aichenshilin.oss-cn-beijing.aliyuncs.com");

        IOException e = assertThrows(IOException.class, () -> store.save(new byte[]{1, 2, 3}, "png"));
        assertTrue(e.getMessage().contains("未配置阿里云 OSS 凭据"), e.getMessage());
    }

    @Test
    void 上传失败包装成IOException而不是抛运行时异常() {
        // 凭据齐全但 endpoint 不可达：应抛 IOException（FileController 会转成友好提示），而不是 500 堆栈
        OssImageStore store = storeWith("http://127.0.0.1:1", "bucket", "ak", "sk", "http://127.0.0.1:1");

        IOException e = assertThrows(IOException.class, () -> store.save(new byte[]{1, 2, 3}, "png"));
        assertTrue(e.getMessage().contains("上传 OSS 失败"), e.getMessage());
    }

    @Test
    void contentType按后缀映射() {
        assertEquals("image/jpeg", ReflectionTestUtils.invokeMethod(OssImageStore.class, "contentType", "JPG"));
        assertEquals("image/jpeg", ReflectionTestUtils.invokeMethod(OssImageStore.class, "contentType", "jpeg"));
        assertEquals("image/gif", ReflectionTestUtils.invokeMethod(OssImageStore.class, "contentType", "gif"));
        assertEquals("image/webp", ReflectionTestUtils.invokeMethod(OssImageStore.class, "contentType", "webp"));
        assertEquals("image/bmp", ReflectionTestUtils.invokeMethod(OssImageStore.class, "contentType", "bmp"));
        assertEquals("image/png", ReflectionTestUtils.invokeMethod(OssImageStore.class, "contentType", "png"));
    }

    @Test
    void 已删除的本地与Sftp实现不应再存在于类路径() {
        assertFalse(classExists("com.petmall.storage.LocalImageStore"), "local 实现应已删除");
        assertFalse(classExists("com.petmall.storage.SftpImageStore"), "sftp 实现应已删除");
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
