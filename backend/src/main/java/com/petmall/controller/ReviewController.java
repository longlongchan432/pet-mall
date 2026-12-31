package com.petmall.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.petmall.common.CacheListHelper;
import com.petmall.common.Result;
import com.petmall.entity.Order;
import com.petmall.entity.OrderItem;
import com.petmall.entity.Review;
import com.petmall.mapper.OrderItemMapper;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.ReviewMapper;
import com.petmall.mq.RagEventPublisher;
import com.petmall.service.ReviewAuditService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/review")
public class ReviewController {
    @Autowired private CacheListHelper cacheListHelper;
    @Autowired private RagEventPublisher ragEventPublisher;
    @Autowired private com.petmall.service.NotifyService notifyService;
    @Autowired private com.petmall.mapper.ProductMapper productMapper;
    @Autowired
    private ReviewMapper reviewMapper;
    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private OrderItemMapper orderItemMapper;
    @Autowired
    private ReviewAuditService reviewAuditService;

    // 原有接口全部保留（仅修改addReview）
    @GetMapping("/product/{productId}")
    public Result<List<Review>> getProductReviews(@PathVariable Long productId) {
        List<Review> reviews = reviewMapper.selectByProductId(productId);
        return Result.success(reviews);
    }

    /** 商品详情页分页评价：只返回已审核通过的，{list,total}。 */
    @GetMapping("/product/{productId}/page")
    public Result<Map<String, Object>> getProductReviewsPage(
            @PathVariable Long productId,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "5") Integer size) {
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 5 : Math.min(size, 20);   // 上限 20，防一次拉爆
        Map<String, Object> filters = new HashMap<>();
        filters.put("productId", productId);
        filters.put("page", p); filters.put("size", s);
        Map<String, Object> data = cacheListHelper.get("review", filters,
                new TypeReference<Map<String, Object>>() {},
                () -> {
                    int total = reviewMapper.countApprovedByProductId(productId);
                    List<Review> list = reviewMapper.selectApprovedByProductId(productId, (p - 1) * s, s);
                    Map<String, Object> result = new HashMap<>();
                    result.put("list", list); result.put("total", total);
                    return result;
                });
        return Result.success(data);
    }

    @GetMapping("/my-list")
    public Result<List<Review>> getMyReviews(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        List<Review> reviews = reviewMapper.selectByUserId(userId);
        return Result.success(reviews); // 现在返回的review包含status字段，用户可查状态
    }

    // 新增评价：必须先校验订单归属与状态，评价默认待审核（status=0）
    @PostMapping("/add")
    public Result<String> addReview(@RequestBody Review review, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        if (review.getRating() == null || review.getRating() < 1 || review.getRating() > 5) {
            return Result.error("请选择1-5星评分");
        }
        if (review.getProductId() == null) {
            return Result.error("请选择要评价的商品");
        }
        if (review.getOrderId() == null) {
            return Result.error("请指定要评价的订单");
        }
        // 只能评价自己已完成订单里真实买过的商品，否则评分没有可信度
        Order order = orderMapper.selectById(review.getOrderId());
        if (order == null || !order.getUserId().equals(userId)) {
            return Result.error("订单不存在或无权限");
        }
        if (order.getStatus() == null || order.getStatus() != 3) {
            return Result.error("订单完成后才能评价");
        }
        List<OrderItem> items = orderItemMapper.selectByOrderId(order.getId());
        boolean bought = items.stream()
                .anyMatch(it -> review.getProductId().equals(it.getProductId()));
        if (!bought) {
            return Result.error("该订单里没有这件商品");
        }
        if (reviewMapper.countByOrderAndProduct(order.getId(), review.getProductId()) > 0) {
            return Result.error("这件商品已经评价过了");
        }
        review.setUserId(userId);
        review.setCreateTime(new Date());

        // 自动审核（docs/trade/review-auto-audit-v1.md）：默认放行，违规拒绝，可疑转人工
        ReviewAuditService.Result audit = reviewAuditService.audit(review, userId);
        String status;
        String message;
        switch (audit.getDecision()) {
            case REJECT:
                status = "2";  // 直接拒绝，但落库让用户能看到原因并占用唯一索引
                message = "评价未通过：" + audit.getReason();
                break;
            case MANUAL:
                status = "0";
                message = "评价提交成功，等待管理员审核";
                break;
            default:
                status = "1";
                message = "评价发布成功";
        }
        review.setStatus(status);

        try {
            if (reviewMapper.insert(review) > 0) {
                cacheListHelper.invalidate("review");
                cacheListHelper.invalidate("product");
                if (audit.getDecision() == ReviewAuditService.Decision.REJECT) {
                    return Result.error(400, message);   // 拒绝：业务错误码
                }
                // 只有"自动发布"的评价正文才会进入 AI 知识库（待审核/被拒的不对外可见）
                if ("1".equals(status)) {
                    ragEventPublisher.publishReview(review.getProductId());
                }
                return Result.success(message);
            }
        } catch (DuplicateKeyException e) {
            // 并发重复提交时由唯一索引兜底
            return Result.error("这件商品已经评价过了");
        }
        return Result.error("评价失败");
    }

    /** 商品评分汇总：平均分、评价总数、各星级条数（只统计审核通过的） */
    @GetMapping("/summary/{productId}")
    public Result<Map<String, Object>> getSummary(@PathVariable Long productId) {
        int[] dist = new int[6];
        long total = 0;
        long sum = 0;
        for (Map<String, Object> row : reviewMapper.countByRating(productId)) {
            Object ratingObj = row.get("rating");
            Object cntObj = row.get("cnt");
            if (!(ratingObj instanceof Number) || !(cntObj instanceof Number)) {
                continue;
            }
            int rating = ((Number) ratingObj).intValue();
            int cnt = ((Number) cntObj).intValue();
            if (rating < 1 || rating > 5) {
                continue;
            }
            dist[rating] += cnt;
            total += cnt;
            sum += (long) rating * cnt;
        }
        Map<String, Object> distMap = new LinkedHashMap<>();
        for (int i = 5; i >= 1; i--) {
            distMap.put(String.valueOf(i), dist[i]);
        }
        Map<String, Object> data = new HashMap<>();
        data.put("total", total);
        data.put("avgRating", total == 0 ? 0 : Math.round(sum * 10.0 / total) / 10.0);
        data.put("distribution", distMap);
        return Result.success(data);
    }

    // ---------------------- 新增管理员接口 ----------------------
    /**
     * 管理员分页查待审核评价
     */
    @GetMapping("/admin/list")
    public Result<Map<String, Object>> getAdminReviewList(
            @RequestParam(defaultValue = "0") String status, // 默认查待审核；用字符串精确匹配 varchar 列
            @RequestParam(required = false) Long productId,
            @RequestParam(defaultValue = "1") Integer pageNum,
            @RequestParam(defaultValue = "10") Integer pageSize,
            HttpServletRequest request
    ) {
        // 校验管理员权限（role=2）
        Integer userRole = (Integer) request.getAttribute("role");
        if (userRole != 2) {
            return Result.error(403, "无权限访问");
        }
        Integer offset = (pageNum - 1) * pageSize;
        List<Review> reviews = reviewMapper.selectByPage(status, productId, offset, pageSize);
        Integer total = reviewMapper.count(status, productId);

        Map<String, Object> data = new HashMap<>();
        data.put("list", reviews);
        data.put("total", total);
        data.put("pageNum", pageNum);
        data.put("pageSize", pageSize);
        return Result.success(data);
    }

    /**
     * 管理员审核通过评价（改status=1）
     */
    @PutMapping("/admin/pass/{id}")
    public Result<String> passReview(@PathVariable Long id, HttpServletRequest request) {
        // 权限校验
        Integer userRole = (Integer) request.getAttribute("role");
        if (userRole != 2) {
            return Result.error(403, "无权限操作");
        }
        // 先取 productId：改完状态/删完记录就查不到了，AI 索引侧要靠它定位商品
        Review target = reviewMapper.selectById(id);
        if (reviewMapper.updateStatus(id, 1) > 0) {
            cacheListHelper.invalidate("review");   // 评价列表缓存失效
            cacheListHelper.invalidate("product");  // 商品卡片评价数变了
            if (target != null) ragEventPublisher.publishReview(target.getProductId());
            // 通知作者：评价通过（没收到消息用户不知道要不要改）
            notifyService.publish(com.petmall.notify.NotifyType.REVIEW_AUDITED, "review", id);
            return Result.success("评价审核通过");
        }
        return Result.error("审核失败");
    }

    /**
     * 管理员拒绝评价：标记为已拒绝（status=2），保留记录。
     *
     * <p>以前是物理删除，导致「审核拒绝」筛选永远为空、用户在「我的评价」里也看不到被拒，
     * 且删掉后唯一索引释放，同一订单同一商品还能重新提交。改成标记后这些都能避免。
     */
    @PutMapping("/admin/reject/{id}")
    public Result<String> rejectReview(@PathVariable Long id, HttpServletRequest request) {
        // 权限校验
        Integer userRole = (Integer) request.getAttribute("role");
        if (userRole != 2) {
            return Result.error(403, "无权限操作");
        }
        Review target = reviewMapper.selectById(id);
        if (reviewMapper.updateStatus(id, 2) > 0) {
            cacheListHelper.invalidate("review");
            cacheListHelper.invalidate("product");
            // 拒绝后评价正文不该再出现在语义检索里 → 同样触发该商品重建
            if (target != null) ragEventPublisher.publishReview(target.getProductId());
            notifyService.publish(com.petmall.notify.NotifyType.REVIEW_AUDITED, "review", id);
            return Result.success("评价已拒绝");
        }
        return Result.error("操作失败，评价不存在");
    }

    /**
     * 管理员彻底删除评价（仅用于违规内容，不可恢复）。
     */
    @DeleteMapping("/admin/remove/{id}")
    public Result<String> removeReview(@PathVariable Long id, HttpServletRequest request) {
        Integer userRole = (Integer) request.getAttribute("role");
        if (userRole != 2) {
            return Result.error(403, "无权限操作");
        }
        // 删除前先记住商品：删完就查不到 productId，索引侧会残留这条评价
        Review target = reviewMapper.selectById(id);
        if (reviewMapper.delete(id) > 0) {
            if (target != null) {
                ragEventPublisher.publishReview(target.getProductId());
                // 评价已经删了，消费端回源会查不到，所以这里直接用删除前的数据写通知
                String pname = target.getProductName();
                if (pname == null || pname.isEmpty()) {
                    // 评价表只存 product_id，商品名得再查一次，否则文案只能写"该商品"
                    com.petmall.entity.Product p = productMapper.selectById(target.getProductId());
                    pname = (p != null && p.getName() != null) ? p.getName() : "该商品";
                }
                notifyService.create(target.getUserId(),
                        com.petmall.notify.NotifyType.REVIEW_DELETED, "评价已被删除",
                        "你在「" + pname + "」的评价因不符合社区规范已被管理员删除。",
                        "review", id, "REVIEW_DELETED:" + id);
            }
            return Result.success("评价已删除");
        }
        return Result.error("删除失败，评价不存在");
    }
}