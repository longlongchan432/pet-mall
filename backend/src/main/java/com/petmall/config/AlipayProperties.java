package com.petmall.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 支付宝沙箱配置。
 *
 * <p>敏感值（应用私钥、支付宝公钥）不放仓库，写在 gitignore 的
 * {@code application-local.yml} 或用环境变量注入。缺配置时支付接口会直接返回友好提示，
 * 不影响余额支付等其它功能。
 */
@Data
@Component
@ConfigurationProperties(prefix = "alipay")
public class AlipayProperties {
    private String appId;
    private String gateway = "https://openapi-sandbox.dl.alipaydev.com/gateway.do";
    private String privateKey;
    private String alipayPublicKey;
    /** 异步通知地址，必须是公网可达（本地开发用内网穿透） */
    private String notifyUrl;
    /** 同步跳回页面的地址 */
    private String returnUrl;

    public boolean isReady() {
        return hasText(appId) && hasText(privateKey) && hasText(alipayPublicKey) && hasText(notifyUrl);
    }

    private boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }
}
