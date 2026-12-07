package com.petmall.storage;

import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.model.ObjectMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;

/**
 * 图片存阿里云 OSS，返回完整 HTTPS URL。
 *
 * <p>前端所有图片组件都有 startsWith('http') 判断：完整 URL 直接显示，
 * 老数据的 /upload/xxx.png 仍走本地 nginx——新老共存，前端零改动（docs/oss-image-store-v1.md）。
 *
 * <p>object key 用 upload/&lt;uuid&gt;.&lt;ext&gt;，与老相对路径同名结构，
 * 将来迁移老图可按同名 key 直接上传，不改 DB 文件名。
 */
@Component
@ConditionalOnProperty(name = "file.storage.type", havingValue = "oss")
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

    /** 配置错了要在启动时炸，而不是等商户点上传才发现。 */
    @PostConstruct
    void validateConfig() {
        String[] required = {endpoint, bucket, accessKeyId, accessKeySecret, urlPrefix};
        String[] names = {"endpoint", "bucket", "access-key-id", "access-key-secret", "url-prefix"};
        for (int i = 0; i < required.length; i++) {
            if (required[i] == null || required[i].trim().isEmpty()) {
                throw new IllegalStateException("file.storage.type=oss 但 file.oss." + names[i]
                        + " 为空，请检查 application-local.yml / ALIYUN_OSS_* 环境变量");
            }
        }
        log.info("图片存储：OSS bucket={} endpoint={}", bucket, endpoint);
    }

    @Override
    public String save(byte[] data, String extension) throws IOException {
        String key = "upload/" + UUID.randomUUID().toString() + "." + extension;
        OSS oss = null;
        try {
            oss = new OSSClientBuilder().build(endpoint, accessKeyId, accessKeySecret);
            ObjectMetadata meta = new ObjectMetadata();
            meta.setContentType(contentType(extension));
            // UUID 文件名内容不变，可长期缓存（OSS 客户端和浏览器都受益）
            meta.setCacheControl("max-age=31536000");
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

    private static String contentType(String ext) {
        if ("jpg".equalsIgnoreCase(ext) || "jpeg".equalsIgnoreCase(ext)) return "image/jpeg";
        if ("gif".equalsIgnoreCase(ext)) return "image/gif";
        if ("webp".equalsIgnoreCase(ext)) return "image/webp";
        if ("bmp".equalsIgnoreCase(ext)) return "image/bmp";
        return "image/png";
    }
}
