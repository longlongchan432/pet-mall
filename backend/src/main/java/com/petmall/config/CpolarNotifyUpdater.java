package com.petmall.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * cpolar 免费版域名自动跟随。
 *
 * <p>免费版每 24 小时换一次域名，而支付宝回调地址（notify_url）是在发起支付时写进表单的。
 * 如果域名变了不更新，回调就发到旧地址。这里定时读 cpolar 的 access.log，从 NewTunnel
 * 消息里解析出当前公网 URL，直接更新内存里的 {@link AlipayProperties#setNotifyUrl}——
 * 不写配置文件、不需要重启后端，下次发起支付就带新域名。
 *
 * <p>容器部署时把宿主机 /var/log/cpolar 只读挂进来（见 docker-compose.yml）；
 * Windows 本机开发没有该目录，读不到就保持 application-local.yml 里的静态配置，不影响使用。
 */
@Component
public class CpolarNotifyUpdater {
    private static final Logger log = LoggerFactory.getLogger(CpolarNotifyUpdater.class);

    /** 直接从 NewTunnel 那一行里抓公网 URL（不依赖 JSON 引号被转义几层）。 */
    private static final Pattern URL_PATTERN =
            Pattern.compile("(https://[A-Za-z0-9.-]+\\.cpolar\\.(?:top|cn|com))");

    @Autowired
    private AlipayProperties alipayProperties;

    @Value("${alipay.cpolar-log:/var/log/cpolar/access.log}")
    private String logPath;

    /** 上一次成功设置的域名，避免重复打日志。 */
    private volatile String lastApplied;

    @Scheduled(initialDelay = 15_000L, fixedDelay = 30_000L)
    public void refresh() {
        // 没配支付宝就不需要跟踪域名
        if (!alipayProperties.isReady() && lastApplied == null) {
            return;
        }
        String url = readCurrentUrl();
        log.info("cpolar 域名检查: path={} url={} lastApplied={}", logPath, url, lastApplied);
        if (url == null || url.equals(lastApplied)) {
            return;
        }
        String notify = url.endsWith("/") ? url + "api/pay/alipay/notify" : url + "/api/pay/alipay/notify";
        alipayProperties.setNotifyUrl(notify);
        lastApplied = url;
        log.info("cpolar 域名已更新: notify_url -> {}", notify);
    }

    /** 从日志最后一条 NewTunnel 消息里取 URL；文件不存在/格式不对返回 null。 */
    String readCurrentUrl() {
        Path p = Paths.get(logPath);
        if (!Files.exists(p) || !Files.isReadable(p)) {
            return null; // Windows 本机开发没有这个文件，属正常
        }
        try {
            // 日志通常几百 KB，全读即可（每 30 秒一次，开销可忽略）。
            // 不能只读尾部：NewTunnel 只在 cpolar 启动/重连时写一次，之后全是访问日志，
            // 截尾部会把域名行截掉（这个坑实测踩过）。
            byte[] all = Files.readAllBytes(p);
            String content = new String(all, StandardCharsets.UTF_8);
            String found = null;
            // Java 8 的正则不支持 \R，按 \n 拆（Windows 日志也兼容）
            for (String line : content.split("\n")) {
                // 只认 NewTunnel 行：RespStartTunnel 等其它消息也带 URL，但不是隧道域名
                if (!line.contains("NewTunnel")) {
                    continue;
                }
                Matcher m = URL_PATTERN.matcher(line);
                if (m.find()) {
                    found = m.group(1); // 后出现的覆盖前面的 → 取最新
                }
            }
            return found;
        } catch (Exception e) {
            log.warn("读取 cpolar 日志失败 {}: {}", logPath, e.getMessage());
            return null;
        }
    }
}
