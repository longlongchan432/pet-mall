package com.petmall.storage;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.model.ObjectMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;

/**
 * 图片统一存阿里云 OSS，返回完整 HTTPS URL。
 *
 * <p>2026-12-29 起是**唯一**实现：local（本机磁盘）和 sftp（写 Ubuntu 文件服务器）两套已删除。
 * 原因是三条 URL 契约并存太乱（OSS 直链 / `/upload/` 相对路径 + nginx 直出 / 后端直出），
 * 而且云端视觉模型取不到内网 `/upload/` 地址，会直接影响「以图找同款」。
 * 现在全站图片只有一个形态：`https://<bucket>.<endpoint>/upload/<uuid>.<ext>`。
 *
 * <p>object key 沿用 `upload/<uuid>.<ext>`，与历史相对路径同名结构，老图按同名 key 上传即可直接替换 URL。
 * 会话图走 `chat/` 前缀，由 OSS 生命周期规则 30 天自动删除（docs/ai/ai-vision-v1.md §3.2）。
 */
@Component
public class OssImageStore implements ImageStore {
    private static final Logger log = LoggerFactory.getLogger(OssImageStore.class);

    @Value("${file.oss.endpoint}")
    private String endpoint;
    @Value("${file.oss.bucket}")
    private String bucket;
    @Value("${file.oss.access-key-id}")
    private String accessKeyId;
    @Value("${file.oss.access-key-secret}")
    private String accessKeySecret;
    @Value("${file.oss.url-prefix}")
    private String urlPrefix;

    /** 凭据是否齐全。缺失时只降级「上传」这一个动作，不能让整个后端起不来。 */
    private boolean configured;

    @PostConstruct
    void validateConfig() {
        StringBuilder missing = new StringBuilder();
        addIfBlank(missing, endpoint, "file.oss.endpoint");
        addIfBlank(missing, bucket, "file.oss.bucket");
        addIfBlank(missing, accessKeyId, "file.oss.access-key-id");
        addIfBlank(missing, accessKeySecret, "file.oss.access-key-secret");
        addIfBlank(missing, urlPrefix, "file.oss.url-prefix");
        if (missing.length() > 0) {
            // 故意不抛异常：本地开发常常没有 OSS 凭据，但浏览/下单/AI 对话都不该被拖住。
            // 真正点上传时会得到一句明确的错误（见 save），而不是悄悄存到本机磁盘。
            configured = false;
            log.warn("图片存储：OSS 凭据不全，上传功能不可用（缺 {}）。其余功能不受影响。", missing);
            return;
        }
        configured = true;
        log.info("图片存储：OSS bucket={} endpoint={}", bucket, endpoint);
    }

    @Override
    public String save(byte[] data, String extension) throws IOException {
        return save(data, extension, PREFIX_PRODUCT);
    }

    @Override
    public String save(byte[] data, String extension, String prefix) throws IOException {
        if (!configured) {
            throw new IOException("未配置阿里云 OSS 凭据，无法上传图片（需 ALIYUN_OSS_KEY_ID / ALIYUN_OSS_KEY_SECRET）");
        }
        String key = prefix + UUID.randomUUID().toString() + "." + extension;
        OSS oss = null;
        try {
            oss = new OSSClientBuilder().build(endpoint, accessKeyId, accessKeySecret);
            ObjectMetadata meta = new ObjectMetadata();
            meta.setContentType(contentType(extension));
            meta.setCacheControl(cacheControl(prefix));
            oss.putObject(bucket, key, new ByteArrayInputStream(data), meta);
            String url = urlPrefix.replaceAll("/+$", "") + "/" + key;
            log.info("图片上传 OSS 成功 key={} size={}", key, data.length);
            return url;
        } catch (Exception e) {
            throw new IOException("上传 OSS 失败（bucket=" + bucket + "）：" + e.getMessage(), e);
        } finally {
            if (oss != null) oss.shutdown();
        }
    }

    /**
     * 缓存策略按前缀分开：
     * <ul>
     *   <li>商品图：UUID 文件名内容不变，可长期缓存（一年）；</li>
     *   <li>会话图：**绝对不能长缓存**。它靠 OSS 生命周期 30 天删除，如果浏览器缓存一年，
     *       删掉之后前端 @error 占位永远不触发，用户会看到一张"已经不存在"的图
     *       （docs/ai/ai-vision-v1.md §3.2）。用 no-cache：本地可存，但每次使用前必须回源验证。</li>
     * </ul>
     */
    static String cacheControl(String prefix) {
        return PREFIX_CHAT.equals(prefix) ? "no-cache" : "max-age=31536000";
    }

    private static void addIfBlank(StringBuilder buf, String value, String name) {
        if (value == null || value.trim().isEmpty()) {
            if (buf.length() > 0) buf.append(", ");
            buf.append(name);
        }
    }

    private static String contentType(String ext) {
        if ("jpg".equalsIgnoreCase(ext) || "jpeg".equalsIgnoreCase(ext)) return "image/jpeg";
        if ("gif".equalsIgnoreCase(ext)) return "image/gif";
        if ("webp".equalsIgnoreCase(ext)) return "image/webp";
        if ("bmp".equalsIgnoreCase(ext)) return "image/bmp";
        return "image/png";
    }
}
