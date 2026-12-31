package com.petmall.controller;

import com.petmall.common.CacheListHelper;
import com.petmall.common.Result;
import com.petmall.entity.Order;
import com.petmall.service.LogisticsService;
import com.petmall.service.OrderService;
import com.petmall.service.impl.LogisticsServiceImpl;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/order")
public class OrderController {
    @Autowired private CacheListHelper cacheListHelper;
    @Autowired
    private OrderService orderService;
    @Autowired
    private LogisticsService logisticsService;
    @Autowired
    private LogisticsServiceImpl logisticsServiceImpl;   // 公司下拉列表

    @PostMapping("/create")
    public Result<Order> createOrder(@RequestBody Order order, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        order.setUserId(userId);
        try {
            Order createdOrder = orderService.createOrder(order);
            return Result.success(createdOrder);
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/{id}")
    public Result<Order> getOrderById(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Integer role = (Integer) request.getAttribute("role");
        Order order = orderService.getOrderById(id);
        if (order == null) {
            return Result.error("订单不存在");
        }
        if (role != 2 && !order.getUserId().equals(userId) && !order.getMerchantId().equals(userId)) {
            return Result.error(403, "无权限访问");
        }
        return Result.success(order);
    }

    @GetMapping("/list")
    public Result<Map<String, Object>> getUserOrders(
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size,
            HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 10 : Math.min(size, 50);
        return Result.success(orderService.getUserOrderPage(userId, status, p, s));
    }

    @PostMapping("/pay")
    public Result<String> payOrder(@RequestBody Map<String, Object> params, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Long orderId = Long.valueOf(params.get("orderId").toString());
        Integer paymentMethod = Integer.valueOf(params.get("paymentMethod").toString());
        String password = params.get("password") != null ? params.get("password").toString() : null;
        Long couponUserId = params.get("couponUserId") != null ? Long.valueOf(params.get("couponUserId").toString()) : null;
        Order order = orderService.getOrderById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            return Result.error("订单不存在或无权限");
        }
        try {
            if (orderService.payOrder(orderId, paymentMethod, password, couponUserId)) {
                cacheListHelper.invalidate("order");   // 订单状态变了，缓存失效
            return Result.success("支付成功");
            }
            return Result.error("支付失败");
        } catch (Exception e) {
            return Result.error(e.getMessage() != null ? e.getMessage() : "支付失败");
        }
    }

    @PostMapping("/receive")
    public Result<String> receiveOrder(@RequestBody Map<String, Long> params, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Long orderId = params.get("orderId");
        Order order = orderService.getOrderById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            return Result.error("订单不存在或无权限");
        }
        if (orderService.receiveOrder(orderId)) {
            logisticsService.signOnReceive(orderId);   // 物流末节点立即签收
            cacheListHelper.invalidate("order");   // 订单状态变了，缓存失效
            return Result.success("确认收货成功");
        }
        return Result.error("确认收货失败");
    }

    @PostMapping("/cancel")
    public Result<String> cancelOrder(@RequestBody Map<String, Long> params, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Long orderId = params.get("orderId");
        Order order = orderService.getOrderById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            return Result.error("订单不存在或无权限");
        }
        if (orderService.cancelOrder(orderId)) {
            cacheListHelper.invalidate("order");   // 订单状态变了，缓存失效
            return Result.success("取消订单成功");
        }
        return Result.error("取消订单失败");
    }

    @PostMapping("/refund")
    public Result<String> refundOrder(@RequestBody Map<String, Long> params, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Long orderId = params.get("orderId");
        Order order = orderService.getOrderById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            return Result.error("订单不存在或无权限");
        }
        if (orderService.refundOrder(orderId)) {
            cacheListHelper.invalidate("order");   // 订单状态变了，缓存失效
            return Result.success("退款申请成功");
        }
        return Result.error("退款申请失败");
    }

    // 商家接口
    @GetMapping("/merchant/list")
    public Result<Map<String, Object>> getMerchantOrders(@RequestParam(required = false) Integer status,
                                                         @RequestParam(defaultValue = "1") Integer page,
                                                         @RequestParam(defaultValue = "10") Integer size,
                                                         HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 1) {
            return Result.error(403, "无权限访问");
        }
        Long merchantId = (Long) request.getAttribute("userId");
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 10 : Math.min(size, 50);
        return Result.success(orderService.getOrderPage(status, merchantId, p, s));
    }

    @PostMapping("/merchant/ship")
    public Result<String> shipOrder(@RequestBody Map<String, Object> params, HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 1) {
            return Result.error(403, "无权限访问");
        }
        Long merchantId = (Long) request.getAttribute("userId");
        Long orderId = Long.valueOf(params.get("orderId").toString());
        String logisticsNo = params.get("logisticsNo") == null ? "" : params.get("logisticsNo").toString().trim();
        String companyCode = params.get("logisticsCompany") == null ? "" : params.get("logisticsCompany").toString().trim();
        // 兼容老前端传中文公司名：转成 code
        String code = companyCode;
        if (!code.matches("[A-Z]+")) {
            for (Map<String, String> c : logisticsServiceImpl.companies()) {
                if (c.get("name").equals(companyCode)) { code = c.get("code"); break; }
            }
        }
        String err = logisticsService.validateTrackingNo(code, logisticsNo);
        if (err != null) return Result.error(400, err);
        // 单号唯一校验必须在改订单状态之前，否则状态改了却建单失败会数据不一致
        if (logisticsService.isTrackingNoUsed(logisticsNo)) {
            return Result.error(400, "该物流单号已被其它订单使用（" + logisticsNo + "），请换一个");
        }
        final String finalCode = code;
        Order order = orderService.getOrderById(orderId);
        if (order == null) {
            return Result.error(400, "订单不存在");
        }
        if (!order.getMerchantId().equals(merchantId)) {
            return Result.error(403, "该订单属于其它商家（订单商家ID=" + order.getMerchantId()
                    + "，当前登录商家ID=" + merchantId + "），请用下单时的商家账号发货");
        }
        if (order.getStatus() == null || order.getStatus() != 1) {
            return Result.error(400, "订单状态不是待发货，当前状态=" + order.getStatus());
        }
        if (orderService.shipOrder(orderId, logisticsNo, logisticsServiceImpl.companies().stream()
                .filter(c -> c.get("code").equals(finalCode)).map(c -> c.get("name")).findFirst().orElse(companyCode))) {
            logisticsService.createRecord(orderId, code, logisticsNo);
            cacheListHelper.invalidate("order");   // 订单状态变了，缓存失效
            return Result.success("发货成功");
        }
        return Result.error("发货失败");
    }

    @PostMapping("/merchant/refund-process")
    public Result<String> processRefund(@RequestBody Map<String, Object> params, HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 1) {
            return Result.error(403, "无权限访问");
        }
        Long merchantId = (Long) request.getAttribute("userId");
        Long orderId = Long.valueOf(params.get("orderId").toString());
        Boolean agree = Boolean.valueOf(params.get("agree").toString());
        Order order = orderService.getOrderById(orderId);
        if (order == null || !order.getMerchantId().equals(merchantId)) {
            return Result.error("订单不存在或无权限");
        }
        try {
            if (orderService.processRefund(orderId, agree)) {
                return Result.success(agree ? "已同意退款" : "已拒绝退款");
            }
        } catch (Exception e) {
            // 支付宝退款失败时异常会回滚事务（订单留在“退款中”），这里要给商家可读的原因
            return Result.error(e.getMessage() != null ? e.getMessage() : "退款处理失败");
        }
        return Result.error("退款处理失败");
    }

    @GetMapping("/track/{id}")
    public Result<List<Map<String, Object>>> getOrderTrack(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Integer role = (Integer) request.getAttribute("role");
        Order order = orderService.getOrderById(id);
        if (order == null) {
            return Result.error("订单不存在");
        }
        if (role != 2 && !order.getUserId().equals(userId) && !order.getMerchantId().equals(userId)) {
            return Result.error(403, "无权限访问");
        }
        // 轨迹从 DB 读（运单+轨迹表），不再按发货时间现算假数据（docs/trade/logistics-v1.md）
        return Result.success(logisticsService.getTraces(id));
    }

    /** 物流公司下拉列表（code + 名称）。 */
    @GetMapping("/logistics/companies")
    public Result<List<Map<String, String>>> logisticsCompanies() {
        return Result.success(logisticsServiceImpl.companies());
    }

    /** 按公司规则生成一个未被占用的测试运单号（发货弹窗预填用）。 */
    @GetMapping("/logistics/suggest-no")
    public Result<String> suggestTrackingNo(@RequestParam String company) {
        try {
            return Result.success(logisticsService.generateTrackingNo(company));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        }
    }

    private Map<String, Object> trackNode(String time, String description) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("time", time);
        node.put("description", description);
        return node;
    }

    // 管理员接口
    @GetMapping("/admin/list")
    public Result<Map<String, Object>> getAllOrders(@RequestParam(required = false) Integer status,
                                                    @RequestParam(defaultValue = "1") Integer page,
                                                    @RequestParam(defaultValue = "10") Integer size,
                                                    HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role != 2) {
            return Result.error(403, "无权限访问");
        }
        int p = page == null || page < 1 ? 1 : page;
        int s = size == null || size < 1 ? 10 : Math.min(size, 50);
        return Result.success(orderService.getOrderPage(status, null, p, s));
    }
}



