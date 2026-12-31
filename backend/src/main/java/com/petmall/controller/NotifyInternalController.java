package com.petmall.controller;

import com.petmall.common.Result;
import com.petmall.notify.NotifyProperties;
import com.petmall.notify.NotifyType;
import com.petmall.service.NotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.Map;

/**
 * 站内信内部写入接口（docs/trade/in-site-notification-v1.md §1.5）。
 *
 * <p>为什么需要它：AI 服务的分层红线是**不直连 MySQL**，而 AI 额度提醒的触发源在 AI 侧
 * （Redis 计数到 80%）。所以由 AI 侧调这个接口，后端负责落库。
 *
 * <p>鉴权与 `/api/rag/index` 同一套：配了 `petmall.notify.internal-token` 就校验 header，
 * 没配只放行内网来源（本地开发不用配密钥）。
 */
@RestController
@RequestMapping("/notification")
public class NotifyInternalController {
    private static final Logger log = LoggerFactory.getLogger(NotifyInternalController.class);

    @Autowired private NotifyService notifyService;
    @Autowired private NotifyProperties props;

    @PostMapping("/internal")
    public Result<String> internal(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        if (!authorized(request)) {
            return Result.error(401, "无权限访问");
        }
        Long userId = toLong(body.get("userId"));
        NotifyType type = NotifyType.of(str(body.get("type")));
        String eventId = str(body.get("eventId"));
        String title = str(body.get("title"));
        String content = str(body.get("content"));
        if (userId == null || type == null || eventId == null || title == null) {
            return Result.error("参数不完整（userId/type/eventId/title 必填）");
        }
        // 只允许 AI 额度两类走这个口子，避免它变成"任意写通知"的通用后门
        if (!type.isAiQuota()) {
            return Result.error("该类型不支持内部写入");
        }
        boolean created = notifyService.create(userId, type, title, content,
                str(body.get("bizType")), toLong(body.get("bizId")), eventId);
        log.info("AI 额度提醒写入 userId={} type={} eventId={} created={}", userId, type, eventId, created);
        return Result.success(created ? "已写入" : "已存在（幂等）");
    }

    private boolean authorized(HttpServletRequest request) {
        String token = props.getInternalToken();
        if (token != null && !token.trim().isEmpty()) {
            return token.trim().equals(request.getHeader("X-Notify-Token"));
        }
        // 未配密钥：只放行内网（容器网段 / 回环），和 RAG 索引接口保持一致
        String ip = request.getRemoteAddr();
        if (ip == null) {
            return false;
        }
        return ip.startsWith("127.") || ip.startsWith("10.") || ip.startsWith("192.168.")
                || ip.startsWith("172.16.") || ip.startsWith("172.17.") || ip.startsWith("172.18.")
                || ip.startsWith("172.19.") || ip.startsWith("172.2") || ip.startsWith("172.30.")
                || ip.startsWith("172.31.") || "::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip);
    }

    private static Long toLong(Object v) {
        if (v == null) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(v));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
