package com.petmall.controller;

import com.petmall.common.Result;
import com.petmall.entity.Announcement;
import com.petmall.mapper.AnnouncementMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 系统公告（docs/trade/in-site-notification-v1.md §9）。
 *
 * <p>不走 MQ：公告没有扇出需求，管理员发布即生效，用户下次打开通知页就能看到。
 * 已读状态存在 announcement_read，不给每个用户复制一条公告记录。
 */
@RestController
@RequestMapping("/announcement")
public class AnnouncementController {
    private static final Logger log = LoggerFactory.getLogger(AnnouncementController.class);

    @Autowired
    private AnnouncementMapper announcementMapper;

    /** 当前用户可见的公告（含是否已读），通知页顶部展示。 */
    @GetMapping("/active")
    public Result<List<Announcement>> active(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Integer role = (Integer) request.getAttribute("role");
        List<Announcement> list = announcementMapper.selectActive(role, userId);
        return Result.success(list);
    }

    /** 未读公告数（可与站内信未读数一起作为红点来源）。 */
    @GetMapping("/unread-count")
    public Result<Map<String, Object>> unreadCount(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Integer role = (Integer) request.getAttribute("role");
        Map<String, Object> data = new HashMap<>();
        data.put("unread", announcementMapper.countUnread(role, userId));
        return Result.success(data);
    }

    /** 标记某条公告已读。 */
    @PostMapping("/{id}/read")
    public Result<String> read(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        announcementMapper.insertReadIgnore(id, userId);
        return Result.success("已读");
    }

    // ── 管理端 ─────────────────────────────────────────────────────────

    @GetMapping("/admin/list")
    public Result<List<Announcement>> adminList(@RequestParam(required = false) Integer status,
                                                HttpServletRequest request) {
        if (!isAdmin(request)) {
            return Result.error(403, "无权限访问");
        }
        return Result.success(announcementMapper.selectAll(status));
    }

    /** 发布公告。expireTime 为空表示长期有效；targetRole 为空表示所有人可见。 */
    @PostMapping
    public Result<Announcement> create(@RequestBody Announcement announcement, HttpServletRequest request) {
        if (!isAdmin(request)) {
            return Result.error(403, "无权限访问");
        }
        if (announcement.getTitle() == null || announcement.getTitle().trim().isEmpty()) {
            return Result.error("请填写公告标题");
        }
        if (announcement.getContent() == null || announcement.getContent().trim().isEmpty()) {
            return Result.error("请填写公告内容");
        }
        if (announcement.getTitle().length() > 100) {
            announcement.setTitle(announcement.getTitle().substring(0, 100));
        }
        if (announcement.getContent().length() > 1000) {
            announcement.setContent(announcement.getContent().substring(0, 1000));
        }
        if (announcement.getPublishTime() == null) {
            announcement.setPublishTime(new Date());
        }
        if (announcement.getStatus() == null) {
            announcement.setStatus(1);
        }
        if (announcement.getExpireTime() != null && announcement.getExpireTime().before(announcement.getPublishTime())) {
            return Result.error("过期时间不能早于发布时间");
        }
        announcementMapper.insert(announcement);
        log.info("公告已发布 id={} title={}", announcement.getId(), announcement.getTitle());
        return Result.success(announcement);
    }

    /** 上线/下线公告。 */
    @PutMapping("/{id}/status")
    public Result<String> updateStatus(@PathVariable Long id, @RequestParam Integer status,
                                       HttpServletRequest request) {
        if (!isAdmin(request)) {
            return Result.error(403, "无权限访问");
        }
        if (status == null || (status != 0 && status != 1)) {
            return Result.error("状态只能是 0（下线）或 1（发布）");
        }
        return announcementMapper.updateStatus(id, status) > 0 ? Result.success("已更新") : Result.error("公告不存在");
    }

    @DeleteMapping("/{id}")
    public Result<String> delete(@PathVariable Long id, HttpServletRequest request) {
        if (!isAdmin(request)) {
            return Result.error(403, "无权限访问");
        }
        return announcementMapper.delete(id) > 0 ? Result.success("已删除") : Result.error("公告不存在");
    }

    private static boolean isAdmin(HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        return role != null && role == 2;
    }
}
