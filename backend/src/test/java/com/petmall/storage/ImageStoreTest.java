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

    /** 会话图与商品图必须落不同前缀：前者靠 OSS 生命周期 30 天自动删，后者永久保留。 */
    @Test
    void 会话图落chat前缀商品图落upload前缀() throws Exception {
        java.util.List<String> used = new java.util.ArrayList<>();
        ImageStore fake = new ImageStore() {
            @Override
            public String save(byte[] data, String extension) throws IOException {
                used.add(PREFIX_PRODUCT);
                return "https://x/" + PREFIX_PRODUCT + "a.png";
            }

            @Override
            public String save(byte[] data, String extension, String prefix) throws IOException {
                used.add(prefix);
                return "https://x/" + prefix + "a.png";
            }
        };
        com.petmall.controller.FileController controller = new com.petmall.controller.FileController(fake);

        // 最小合法 PNG 头（FileController 会校验文件头，不信任后缀）
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

        controller.upload(new org.springframework.mock.web.MockMultipartFile(
                "file", "chat.png", "image/png", png), "chat");
        controller.upload(new org.springframework.mock.web.MockMultipartFile(
                "file", "goods.png", "image/png", png), "product");

        assertEquals(java.util.Arrays.asList(ImageStore.PREFIX_CHAT, ImageStore.PREFIX_PRODUCT), used,
                "scene 决定落盘前缀，传错前缀就等于会话图永不清理");
        assertEquals("chat/", ImageStore.PREFIX_CHAT);
        assertEquals("upload/", ImageStore.PREFIX_PRODUCT);
    }

    /** 会话图必须短缓存：长缓存会让"OSS 已删除但浏览器还显示"，过期占位永远不触发。 */
    @Test
    void 会话图不设长缓存否则删除后仍显示() {
        assertEquals("max-age=31536000", OssImageStore.cacheControl(ImageStore.PREFIX_PRODUCT),
                "商品图内容不可变，应该长缓存");
        assertEquals("no-cache", OssImageStore.cacheControl(ImageStore.PREFIX_CHAT),
                "会话图 30 天后会被删，必须每次回源验证，否则删了浏览器还显示");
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
