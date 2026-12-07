package com.petmall.controller;

import com.petmall.common.Result;
import com.petmall.config.AlipayProperties;
import com.petmall.entity.Order;
import com.petmall.entity.Payment;
import com.petmall.entity.PaymentAnomaly;
import com.petmall.mapper.PaymentAnomalyMapper;
import com.petmall.mapper.PaymentMapper;
import com.petmall.pay.AlipayGateway;
import com.petmall.pay.AlipayPayResult;
import com.petmall.pay.UnionpayGateway;
import com.petmall.service.OrderService;
import com.petmall.service.RechargeService;
import com.petmall.service.UnionpayService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 第三方支付入口。
 *
 * <p>约定：out_trade_no 直接用订单号，同一订单反复发起都是同一笔交易（天然幂等）。
 */
@RestController
@RequestMapping("/pay")
public class PayController {
    private static final Logger log = LoggerFactory.getLogger(PayController.class);

    @Autowired
    private OrderService orderService;
    @Autowired
    private PaymentMapper paymentMapper;
    @Autowired
    private AlipayGateway alipayGateway;
    @Autowired
    private AlipayProperties alipayProperties;
    @Autowired
    private PaymentAnomalyMapper anomalyMapper;
    @Autowired
    private RechargeService rechargeService;
    @Autowired
    private UnionpayService unionpayService;
    @Autowired
    private UnionpayGateway unionpayGateway;

    /** 待人工核对的支付异常流水（管理员） */
    @GetMapping("/anomalies")
    public Result<List<PaymentAnomaly>> listAnomalies(HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role == null || role != 2) {
            return Result.error(403, "无权限访问");
        }
        return Result.success(anomalyMapper.selectPending());
    }

    /** 标记异常流水已处理（管理员核对完余额/退款后手动关闭） */
    @PutMapping("/anomalies/{id}")
    public Result<String> handleAnomaly(@PathVariable Long id,
                                        @RequestBody(required = false) Map<String, String> body,
                                        HttpServletRequest request) {
        Integer role = (Integer) request.getAttribute("role");
        if (role == null || role != 2) {
            return Result.error(403, "无权限访问");
        }
        String remark = body == null ? null : body.get("remark");
        return anomalyMapper.markHandled(id, remark) > 0
                ? Result.success("已标记处理") : Result.error("记录不存在");
    }

    /**
     * 发起支付宝支付，返回一段自动提交的 HTML 表单。
     * 前端把它写进新窗口即可跳到沙箱收银台。
     */
    @PostMapping("/alipay/{orderId}")
    public Result<String> createAlipay(@PathVariable Long orderId, HttpServletRequest request) {
        if (!alipayProperties.isReady()) {
            return Result.error("支付宝未配置：请在 application-local.yml 填写 alipay.* 后重启");
        }
        Long userId = (Long) request.getAttribute("userId");
        Order order = orderService.getOrderById(orderId);
        if (order == null || !order.getUserId().equals(userId)) {
            return Result.error("订单不存在或无权限");
        }
        if (order.getStatus() == null || order.getStatus() != 0) {
            return Result.error("订单不是待支付状态，无法支付");
        }
        try {
            orderService.prepareAlipayPayment(order);
            String form = alipayGateway.buildPagePayForm(
                    order.getOrderNo(), order.getTotalAmount(), "宠旅驿站订单 " + order.getOrderNo());
            return Result.success(form);
        } catch (Exception e) {
            log.error("发起支付宝支付失败 orderId={}", orderId, e);
            return Result.error("发起支付失败：" + e.getMessage());
        }
    }

    /**
     * 支付宝异步通知。必须返回纯文本 success / failure，且 5 秒内返回，
     * 否则支付宝会不断重发（所以处理逻辑要幂等）。
     */
    @PostMapping("/alipay/notify")
    public String alipayNotify(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        request.getParameterMap().forEach((k, v) -> params.put(k, v != null && v.length > 0 ? v[0] : ""));
        String orderNo = params.get("out_trade_no");
        try {
            // 1. 验签：必须用支付宝公钥，不是应用公钥
            if (!alipayGateway.verifyNotify(params)) {
                log.warn("支付宝回调验签失败 outTradeNo={}", orderNo);
                return "failure";
            }
            // 2. 确认是发给本应用的
            if (!alipayProperties.getAppId().equals(params.get("app_id"))) {
                log.warn("支付宝回调 app_id 不匹配: {}", params.get("app_id"));
                return "failure";
            }
            String tradeStatus = params.get("trade_status");
            if (!"TRADE_SUCCESS".equals(tradeStatus) && !"TRADE_FINISHED".equals(tradeStatus)) {
                // 其它状态（如 WAIT_BUYER_PAY）不需要处理，回 success 表示收到
                return "success";
            }
            String tradeNo = params.get("trade_no");
            BigDecimal amount = new BigDecimal(params.get("total_amount"));
            // 按单号前缀分发：PT=订单支付，RC=充值（前缀来自已验签的回调，可信）
            AlipayPayResult result;
            if (orderNo != null && orderNo.startsWith("RC")) {
                result = rechargeService.confirmAlipayPayment(orderNo, tradeNo, amount);
            } else {
                result = orderService.confirmAlipayPayment(orderNo, tradeNo, amount);
            }
            // 三种结果都回 success：ANOMALY 已经落异常流水并尝试原路退款，
            // 再让支付宝重试只会重复打日志、重复退款
            if (result == AlipayPayResult.ANOMALY) {
                log.warn("支付宝回调按异常处理（已记流水）outTradeNo={} tradeNo={}", orderNo, tradeNo);
            }
            return "success";
        } catch (Exception e) {
            log.error("处理支付宝回调异常 outTradeNo={}", orderNo, e);
            return "failure";
        }
    }

    /** 发起银联支付，返回自动提交表单（浏览器打开跳银联收银台）。 */
    @PostMapping("/unionpay/{orderId}")
    public Result<String> createUnionpay(@PathVariable Long orderId, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        try {
            return Result.success(unionpayService.buildPayForm(orderId, userId));
        } catch (IllegalArgumentException e) {
            return Result.error(400, e.getMessage());
        } catch (Exception e) {
            log.error("发起银联支付失败 orderId={}", orderId, e);
            return Result.error("发起银联支付失败：" + e.getMessage());
        }
    }

    /**
     * 银联后台通知。与支付宝一样必须 5 秒内返回 success/failure，
     * 验签通过后走与支付宝同构的入账逻辑（幂等、金额校验、异常流水）。
     */
    @PostMapping("/unionpay/notify")
    public String unionpayNotify(HttpServletRequest request) {
        Map<String, String> params = new HashMap<>();
        request.getParameterMap().forEach((k, v) -> params.put(k, v != null && v.length > 0 ? v[0] : ""));
        String orderNo = params.get("orderId");       // 银联字段名是 orderId，不是 out_trade_no
        String queryId = params.get("queryId");       // 银联流水号
        try {
            if (!unionpayGateway.verifyNotify(params)) {
                log.warn("银联回调验签失败 orderNo={}", orderNo);
                return "failure";
            }
            String respCode = params.get("respCode");
            if (!"00".equals(respCode)) {
                // 非成功状态（如待支付/失败）不处理，回 success 表示收到
                return "success";
            }
            BigDecimal amount = new BigDecimal(params.get("txnAmt"))
                    .divide(new BigDecimal("100"));   // 银联单位是分
            UnionpayService.UnionpayPayResult result =
                    unionpayService.confirmPayment(orderNo, queryId, amount);
            if (result == UnionpayService.UnionpayPayResult.ANOMALY) {
                log.warn("银联回调按异常处理 orderNo={} queryId={}", orderNo, queryId);
            }
            return "success";
        } catch (Exception e) {
            log.error("处理银联回调异常 orderNo={}", orderNo, e);
            return "failure";
        }
    }

    /**
     * 支付状态查询（前端轮询兜底）。
     * 本地没收到回调时，主动向支付宝查单并同步，避免"钱付了单没变"。
     */
    @GetMapping("/status/{orderNo}")
    public Result<Map<String, Object>> status(@PathVariable String orderNo, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("userId");
        Integer role = (Integer) request.getAttribute("role");
        Order order = orderService.getOrderByOrderNo(orderNo);
        // 管理员可查任意订单（客服处理"钱付了订单没更新"时需要查单补账）
        boolean isAdmin = role != null && role == 2;
        if (order == null || (!isAdmin && !order.getUserId().equals(userId))) {
            return Result.error("订单不存在或无权限");
        }
        if (order.getStatus() != null && order.getStatus() == 0) {
            if (alipayProperties.isReady()) orderService.syncAlipayPayment(orderNo);
            // 银联后台通知可能丢失（用户付款成功但订单没变）——查单兜底
            Payment pending = paymentMapper.selectByOrderId(order.getId());
            if (pending != null && Integer.valueOf(5).equals(pending.getPaymentMethod())
                    && pending.getStatus() != null && pending.getStatus() == 0) {
                unionpayService.syncFromUnionpay(orderNo);
            }
        }
        Order fresh = orderService.getOrderById(order.getId());
        Payment payment = paymentMapper.selectByOrderId(order.getId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderNo", orderNo);
        data.put("orderStatus", fresh.getStatus());
        data.put("paid", fresh.getStatus() != null && fresh.getStatus() != 0);
        if (payment != null) {
            data.put("paymentStatus", payment.getStatus());
            data.put("tradeNo", payment.getTradeNo());
        }
        return Result.success(data);
    }

}
