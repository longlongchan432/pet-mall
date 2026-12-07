package com.petmall.controller;

import com.petmall.common.Result;
import com.petmall.dto.SeckillUpdateRequest;
import com.petmall.entity.SeckillActivity;
import com.petmall.entity.SeckillDlq;
import com.petmall.entity.SeckillReconcile;
import com.petmall.mapper.SeckillActivityMapper;
import com.petmall.service.SeckillOpsService;
import com.petmall.service.SeckillService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.util.Date;
import java.util.List;
import java.util.Map;

/** 秒杀接口（P1）。 */
@RestController
@RequestMapping("/seckill")
public class SeckillController {
    @Autowired
    private SeckillService seckillService;
    @Autowired
    private SeckillOpsService opsService;
    @Autowired
    private SeckillActivityMapper activityMapper;

    /** 用户抢购。 */
    @PostMapping("/{activityId}/buy")
    public Result<Map<String, Object>> buy(@PathVariable Long activityId, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        if (userId == null) {
            return Result.error(401, "请先登录");
        }
        try {
            return Result.success(seckillService.buy(activityId, userId));
        } catch (org.redisson.client.RedisException e) {
            // Redis 宕机：明确告诉用户服务暂不可用，不假装成功、不把流量降级到 DB 打垮数据库
            return Result.error(503, "秒杀服务暂不可用，请稍后再试");
        }
    }

    /** 轮询抢购结果。 */
    @GetMapping("/result/{messageId}")
    public Result<Map<String, Object>> result(@PathVariable String messageId) {
        try {
            return Result.success(seckillService.result(messageId));
        } catch (org.redisson.client.RedisException e) {
            return Result.error(503, "查询暂不可用，请稍后重试");
        }
    }

    /** 活动列表（公开）。 */
    @GetMapping("/activities")
    public Result<List<SeckillActivity>> activities() {
        return Result.success(activityMapper.selectActive());
    }

    /** 管理员初始化活动（把库存写进 Redis）。 */
    @PostMapping("/admin/{activityId}/init")
    public Result<String> init(@PathVariable Long activityId, HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role == null || role != 2) {
            return Result.error(403, "无权限");
        }
        try {
            return Result.success(seckillService.initActivity(activityId) ? "初始化完成" : "已初始化，跳过");
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    /** 管理员创建活动（方便压测/运营）。 */
    @PostMapping("/admin/create")
    public Result<SeckillActivity> create(@RequestBody SeckillActivity activity, HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role == null || role != 2) {
            return Result.error(403, "无权限");
        }
        if (activity.getProductId() == null || activity.getStock() == null
                || activity.getStartTime() == null || activity.getEndTime() == null) {
            return Result.error("参数不完整");
        }
        activity.setStatus(1);
        activityMapper.insert(activity);
        return Result.success(activity);
    }

    /** §15 编辑活动（未开始可全改；进行中只可改结束时间和增加库存）。 */
    @PutMapping("/admin/{activityId}")
    public Result<String> update(@PathVariable Long activityId,
                                 @RequestBody SeckillUpdateRequest req,
                                 HttpServletRequest request) {
        if (!isAdmin(request)) return Result.error(403, "无权限");
        try {
            seckillService.updateActivity(activityId, req);
            return Result.success("活动已更新");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    /** §15 取消活动：不再接受新抢购，已产生订单照常流转。 */
    @PostMapping("/admin/{activityId}/cancel")
    public Result<String> cancel(@PathVariable Long activityId, HttpServletRequest request) {
        if (!isAdmin(request)) return Result.error(403, "无权限");
        try {
            seckillService.cancelActivity(activityId);
            return Result.success("活动已取消");
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    // ── P3 运营 ────────────────────────────────────────────────

    /** 监控快照（管理员）。 */
    @GetMapping("/admin/monitor")
    public Result<Map<String, Object>> monitor(HttpServletRequest request) {
        if (!isAdmin(request)) return Result.error(403, "无权限");
        return Result.success(opsService.monitor());
    }

    /** 手动触发一次对账（管理员）。 */
    @PostMapping("/admin/reconcile")
    public Result<Integer> runReconcile(HttpServletRequest request) {
        if (!isAdmin(request)) return Result.error(403, "无权限");
        return Result.success(opsService.reconcile());
    }

    /** DLQ 列表（管理员）。 */
    @GetMapping("/admin/dlq")
    public Result<List<SeckillDlq>> listDlq(@RequestParam(required = false) Integer status,
                                            HttpServletRequest request) {
        if (!isAdmin(request)) return Result.error(403, "无权限");
        return Result.success(opsService.listDlq(status));
    }

    /** 标记 DLQ 已处理（管理员）。 */
    @PutMapping("/admin/dlq/{id}")
    public Result<String> handleDlq(@PathVariable Long id, @RequestParam Integer status,
                                    HttpServletRequest request) {
        if (!isAdmin(request)) return Result.error(403, "无权限");
        return opsService.handleDlq(id, status)
                ? Result.success("已处理") : Result.error("记录不存在");
    }

    /** 对账差异列表（管理员）。 */
    @GetMapping("/admin/reconcile/list")
    public Result<List<SeckillReconcile>> listReconcile(@RequestParam(required = false) Integer status,
                                                        HttpServletRequest request) {
        if (!isAdmin(request)) return Result.error(403, "无权限");
        return Result.success(opsService.listReconcile(status));
    }

    /** 标记对账记录（管理员）。 */
    @PutMapping("/admin/reconcile/list/{id}")
    public Result<String> handleReconcile(@PathVariable Long id, @RequestParam Integer status,
                                          HttpServletRequest request) {
        if (!isAdmin(request)) return Result.error(403, "无权限");
        return opsService.handleReconcile(id, status)
                ? Result.success("已处理") : Result.error("记录不存在");
    }

    private boolean isAdmin(HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        return role != null && role == 2;
    }
}
