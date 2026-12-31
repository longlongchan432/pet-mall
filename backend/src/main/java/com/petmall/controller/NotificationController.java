package com.petmall.controller;

import com.petmall.common.Result;
import com.petmall.entity.Notification;
import com.petmall.service.NotifyService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 站内信（docs/trade/in-site-notification-v1.md §10）。
 *
 * <p>所有接口都从 request 里取 userId（登录拦截器已校验），
 * 不存在"传别人的 id 看别人的通知"的可能。
 */
@RestController
@RequestMapping("/notification")
public class NotificationController {

    @Autowired
    private NotifyService notifyService;

    @Autowired
    private com.petmall.notify.NotifyDlqAdmin notifyDlqAdmin;

    @GetMapping("/list")
    public Result<Map<String, Object>> list(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            @RequestParam(defaultValue = "false") boolean onlyUnread,
                                            HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        List<Notification> list = notifyService.list(userId, onlyUnread, page, size);
        Map<String, Object> data = new HashMap<>();
        data.put("list", list);
        data.put("total", notifyService.count(userId, onlyUnread));
        data.put("unread", notifyService.unreadCount(userId));
        data.put("page", page);
        data.put("size", size);
        return Result.success(data);
    }

    @GetMapping("/unread-count")
    public Result<Map<String, Object>> unreadCount(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Map<String, Object> data = new HashMap<>();
        data.put("unread", notifyService.unreadCount(userId));
        return Result.success(data);
    }

    @PostMapping("/read")
    public Result<String> read(@RequestBody Map<String, Long> body, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Long id = body == null ? null : body.get("id");
        if (id == null) {
            return Result.error("缺少通知ID");
        }
        // WHERE 带 user_id：传别人的 id 更新 0 行，不报错也不越权
        return notifyService.markRead(userId, id)
                ? Result.success("已读")
                : Result.success("已读或不存在");
    }

    @PostMapping("/read-all")
    public Result<Map<String, Object>> readAll(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Map<String, Object> data = new HashMap<>();
        data.put("updated", notifyService.markAllRead(userId));
        return Result.success(data);
    }

    /** 死信队列查看（管理员）：消费 16 次仍失败的消息，发版后可能因为代码 bug 卡在这里。 */
    @GetMapping("/admin/dlq")
    public Result<java.util.List<Map<String, Object>>> dlq(@RequestParam(defaultValue = "20") int max,
                                                           HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role == null || role != 2) {
            return Result.error(403, "无权限访问");
        }
        return Result.success(notifyDlqAdmin.list(max));
    }

    /** 死信一键重投（管理员）：按当前业务状态重新生成文案，不会把过期文案投给用户。 */
    @PostMapping("/admin/dlq/replay")
    public Result<Map<String, Object>> replayDlq(@RequestParam(defaultValue = "20") int max,
                                                 HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role == null || role != 2) {
            return Result.error(403, "无权限访问");
        }
        Map<String, Object> data = new HashMap<>();
        data.put("replayed", notifyDlqAdmin.replay(max));
        return Result.success(data);
    }
}
