package com.petmall.service.impl;

import com.alipay.api.response.AlipayTradeQueryResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.petmall.common.CacheListHelper;
import com.petmall.config.AlipayProperties;
import com.petmall.entity.*;
import com.petmall.mapper.*;
import com.petmall.pay.AlipayGateway;
import com.petmall.pay.AlipayPayResult;
import com.petmall.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class OrderServiceImpl implements OrderService {
    @Autowired private CacheListHelper cacheListHelper;
    private static final Logger log = LoggerFactory.getLogger(OrderServiceImpl.class);

    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private OrderItemMapper orderItemMapper;
    @Autowired
    private CartMapper cartMapper;
    @Autowired
    private SeckillActivityMapper activityMapper;   // 秒杀订单的价格只从活动表取，不信前端
    @Autowired
    private ProductMapper productMapper;
    @Autowired
    private PaymentMapper paymentMapper;
    @Autowired
    private PaymentAnomalyMapper anomalyMapper;
    @Autowired
    private AlipayProperties alipayProperties;
    @Autowired
    private com.petmall.mapper.UserMapper userMapper;
    @Autowired
    private com.petmall.service.CouponService couponService;
    @Autowired
    private AlipayGateway alipayGateway;
    @Autowired
    private com.petmall.service.NotifyService notifyService;
    /** 延时任务生产端（docs/TODO.md 第 7 项）：超时取消/查单补偿改定时消息，扫表降频兜底 */
    @Autowired
    private com.petmall.task.TaskProducer taskProducer;
    /** 余额支付密码失败计数（支付宝/银联是各自渠道验证，不存在本站密码） */
    @Autowired
    private org.redisson.api.RedissonClient redisson;

    // 待支付订单超时时间（分钟），可用 application.yml 的 order.pay.timeout-minutes 调整
    @Value("${order.pay.timeout-minutes:30}")
    private int payTimeoutMinutes;

    /** 支付密码连续错误上限与锁定时间（仅余额支付用得上本站密码） */
    private static final int PWD_MAX_FAIL = 5;
    private static final long PWD_LOCK_SECONDS = 15 * 60L;
    private static final String PWD_FAIL_KEY = "petmall:pay:pwd-fail:";

    /** 收货后多久邀评（天）。默认 3 天；验收时可用 order.review-invite-seconds 直接指定秒数 */
    @Value("${order.review-invite-days:3}")
    private int reviewInviteDays;
    @Value("${order.review-invite-seconds:0}")
    private long reviewInviteSeconds;

    /** 库存低于等于这个值就提醒商家；同一商品 1 小时最多提醒一次（Redis SETNX） */
    @Value("${petmall.notify.low-stock-threshold:5}")
    private int lowStockThreshold;
    private static final String STOCK_ALERT_KEY = "petmall:notify:stock-alert:";

    @Override
    @Transactional
    public Order createOrder(Order order) {
        if (order.getOrderItems() == null || order.getOrderItems().isEmpty()) {
            throw new RuntimeException("订单里没有商品");
        }
        String orderNo = "PT" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        order.setOrderNo(orderNo);
        order.setStatus(0); // 待支付
        order.setCreateTime(new Date());

        BigDecimal totalAmount = BigDecimal.ZERO;
        Long merchantId = null;
        SeckillActivity activity = order.getActivityId() == null ? null
                : activityMapper.selectById(order.getActivityId());
        for (OrderItem item : order.getOrderItems()) {
            if (item.getProductId() == null) {
                throw new RuntimeException("订单商品参数不完整");
            }
            // 数量必须是正整数：负数会让小计变负、更新库存时反而加库存（等于凭空造货+倒贴钱）
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new RuntimeException("购买数量必须大于 0");
            }
            if (item.getQuantity() > 999) {
                throw new RuntimeException("单个商品一次最多购买 999 件");
            }
            Product product = productMapper.selectById(item.getProductId());
            if (product == null) {
                throw new RuntimeException("商品不存在");
            }
            if (product.getStatus() == null || product.getStatus() != 1) {
                throw new RuntimeException("商品「" + product.getName() + "」已下架，无法下单");
            }
            if (product.getStock() == null || product.getStock() < item.getQuantity()) {
                throw new RuntimeException("商品库存不足：" + product.getName());
            }
            // 一个订单只能属于一个商家：否则 merchant_id 只记了第一家，其余商家永远看不到这笔订单
            if (merchantId == null) {
                merchantId = product.getMerchantId();
            } else if (!merchantId.equals(product.getMerchantId())) {
                throw new RuntimeException("一个订单只能购买同一商家的商品，请分开下单");
            }
            item.setOrderNo(orderNo);
            item.setProductName(product.getName());
            item.setProductImage(product.getImage());
            // 价格只认服务端：普通订单用商品现价；秒杀订单用活动表里的秒杀价。
            // 绝不采信前端传的 overridePrice（否则任何人传 0.01 就能把商品买走）
            BigDecimal unitPrice = product.getPrice();
            if (activity != null) {
                if (!product.getId().equals(activity.getProductId())
                        || activity.getSeckillPrice() == null) {
                    throw new RuntimeException("秒杀活动与商品不匹配");
                }
                if (activity.getEndTime() != null && activity.getEndTime().before(new Date())) {
                    throw new RuntimeException("秒杀活动已结束");
                }
                unitPrice = activity.getSeckillPrice();
            }
            item.setOverridePrice(unitPrice);
            item.setPrice(unitPrice);
            item.setSubtotal(unitPrice.multiply(new BigDecimal(item.getQuantity())));
            item.setCreateTime(new Date());
            totalAmount = totalAmount.add(item.getSubtotal());
        }
        order.setTotalAmount(totalAmount);
        order.setMerchantId(merchantId);

        orderMapper.insert(order);
        // 设置订单ID到每个订单项
        Long orderId = order.getId();
        for (OrderItem item : order.getOrderItems()) {
            item.setOrderId(orderId);
        }
        orderItemMapper.insertBatch(order.getOrderItems());

        // 减少库存：条件更新，返回 0 说明被并发抢空，抛异常让整个下单事务回滚
        for (OrderItem item : order.getOrderItems()) {
            if (productMapper.updateStock(item.getProductId(), -item.getQuantity()) == 0) {
                throw new RuntimeException("商品库存不足：" + item.getProductName());
            }
        }
        // 库存不足提醒商家：按商品合并，1 小时最多 1 条（Redis SETNX），避免每单都催一遍
        for (OrderItem item : order.getOrderItems()) {
            Product fresh = productMapper.selectById(item.getProductId());
            if (fresh == null || fresh.getMerchantId() == null) {
                continue;
            }
            int left = fresh.getStock() == null ? 0 : fresh.getStock();
            if (left > lowStockThreshold || !tryMarkStockAlerted(item.getProductId())) {
                continue;
            }
            notifyService.publish(com.petmall.notify.NotifyType.STOCK_LOW, "product", item.getProductId());
        }

        // 清空购物车（秒杀订单不清：秒杀是独立链路，不应该动用户购物车）
        if (order.getActivityId() == null) {
            cartMapper.deleteByUserId(order.getUserId());
        }

        // 待支付提醒：延时到"超时前 10 分钟"（delay 事件不回滚，所以不注册 afterCommit）
        long remindDelay = Math.max(60L, payTimeoutMinutes * 60L - 600L);
        notifyService.publishDelay(com.petmall.notify.NotifyType.ORDER_PAY_REMIND, "order",
                order.getId(), remindDelay, "ORDER_PAY_REMIND:" + order.getId());
        // 超时取消改定时消息（docs/TODO.md 第 7 项）：投到"支付超时"时刻，消费端走 cancelIfUnpaid，
        // 下单事务回滚/消息丢失都无害（查不到单直接跳过 / 降频扫表兜底）
        taskProducer.send(com.petmall.task.TaskEvent.of(
                        com.petmall.task.TaskType.ORDER_TIMEOUT_CANCEL, order.getId(), 0),
                payTimeoutMinutes * 60L);
        // 新订单要立刻出现在"我的订单"里；库存变了，商品列表的库存也不能再是旧值
        cacheListHelper.invalidateAfterCommit("order");
        cacheListHelper.invalidateAfterCommit("product");
        return order;
    }

    @Override
    public Order getOrderById(Long id) {
        Order order = orderMapper.selectById(id);
        if (order != null) {
            order.setOrderItems(orderItemMapper.selectByOrderId(id));
        }
        return order;
    }

    @Override
    public Order getOrderByOrderNo(String orderNo) {
        Order order = orderMapper.selectByOrderNo(orderNo);
        if (order != null) {
            order.setOrderItems(orderItemMapper.selectByOrderNo(orderNo));
        }
        return order;
    }

    @Override
    public List<Order> getUserOrders(Long userId) {
        List<Order> orders = orderMapper.selectByUserId(userId);
        for (Order order : orders) {
            if (order != null && order.getId() != null) {
                order.setOrderItems(orderItemMapper.selectByOrderId(order.getId()));
            }
        }
        return orders;
    }

    @Override
    public Map<String, Object> getUserOrderPage(Long userId, Integer status, int pageNum, int pageSize) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("userId", userId); filters.put("status", status);
        filters.put("page", pageNum); filters.put("size", pageSize);
        return cacheListHelper.get("order", filters,   // 统一 scope：invalidate("order") 一把清
                new TypeReference<Map<String, Object>>() {},
                () -> {
                    List<Order> orders = orderMapper.selectUserPage(userId, status,
                            (pageNum - 1) * pageSize, pageSize);
                    fillOrderItems(orders);
                    int total = orderMapper.countUserPage(userId, status);
                    Map<String, Object> data = new HashMap<>();
                    data.put("list", orders); data.put("total", total);
                    return data;
                });
    }

    /**
     * 给分页结果补上商品项。
     *
     * <p>分页 SQL 只查 order 表（不 join order_item，避免一对多把分页行数搞乱），
     * 所以这里必须补——前端订单卡片要按商品渲染评价入口，少了 items 就会出现
     * "一件没评价却显示已全部评价"（hasUnreviewed 对空数组恒为 false）。
     */
    private void fillOrderItems(List<Order> orders) {
        if (orders == null || orders.isEmpty()) {
            return;
        }
        List<Long> ids = new ArrayList<>();
        for (Order o : orders) {
            if (o.getId() != null) {
                ids.add(o.getId());
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, List<OrderItem>> grouped = new HashMap<>();
        for (OrderItem item : orderItemMapper.selectByOrderIds(ids)) {
            grouped.computeIfAbsent(item.getOrderId(), k -> new ArrayList<>()).add(item);
        }
        for (Order o : orders) {
            o.setOrderItems(grouped.getOrDefault(o.getId(), new ArrayList<>()));
        }
    }

    @Override
    public Map<String, Object> getOrderPage(Integer status, Long merchantId, int pageNum, int pageSize) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("status", status); filters.put("merchantId", merchantId);
        filters.put("page", pageNum); filters.put("size", pageSize);
        return cacheListHelper.get("order", filters,
                new TypeReference<Map<String, Object>>() {},
                () -> {
                    List<Order> orders = orderMapper.selectPage(status, merchantId,
                            (pageNum - 1) * pageSize, pageSize);
                    int total = orderMapper.countPage(status, merchantId);
                    Map<String, Object> data = new HashMap<>();
                    data.put("list", orders); data.put("total", total);
                    return data;
                });
    }

    @Override
    public List<Order> getMerchantOrders(Long merchantId) {
        return orderMapper.selectByMerchantId(merchantId);
    }

    @Override
    public List<Order> getAllOrders(Integer status) {
        return orderMapper.selectAll(status);
    }

    @Override
    @Transactional
    public boolean payOrder(Long orderId, Integer paymentMethod, String password, Long couponUserId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || order.getStatus() != 0) {
            return false;
        }
        // 只接受余额支付：支付宝/微信必须走 /pay/* 独立链路（要有第三方回调才算支付成功）。
        // 否则任何人传 paymentMethod=1 就能把订单标成已支付，一分钱不付（历史漏洞）
        if (paymentMethod == null || paymentMethod != 4) {
            throw new RuntimeException("该支付方式需通过对应支付渠道完成，请重新选择");
        }
        // 优惠券计算实付
        java.math.BigDecimal paidAmount = couponService.applyCoupon(order.getTotalAmount(), couponUserId, order.getUserId());
        // 4-余额支付：校验并扣减余额
        if (paymentMethod != null && paymentMethod == 4) {
            com.petmall.entity.User user = userMapper.selectById(order.getUserId());
            java.math.BigDecimal balance = user.getBalance() != null ? user.getBalance() : java.math.BigDecimal.ZERO;
            if (balance.compareTo(paidAmount) < 0) {
                throw new RuntimeException("余额不足，请先充值");
            }
            // 验证密码
            if (password == null) {
                throw new RuntimeException("请输入密码");
            }
            // 暴力破解防护：连续错 5 次锁 15 分钟（按账号锁，换设备/换订单也绕不过去）
            if (isPayPasswordLocked(order.getUserId())) {
                throw new RuntimeException("支付密码错误次数过多，请 15 分钟后再试");
            }
            // 密码需要MD5加密后比较
            String hashedPassword = org.springframework.util.DigestUtils.md5DigestAsHex(password.getBytes());
            if (!hashedPassword.equals(user.getPassword())) {
                markPayPasswordFail(order.getUserId());
                throw new RuntimeException("密码错误");
            }
            resetPayPasswordFail(order.getUserId());
            // 条件扣款：并发下两个订单同时通过上面的余额校验是可能的，
            // 真正防超扣的是这条带余额判断的 UPDATE（返回 0 = 余额已被别处花掉）
            if (userMapper.deductBalance(order.getUserId(), paidAmount) == 0) {
                throw new RuntimeException("余额不足，请先充值");
            }
        }

        // 一单只允许一条支付记录：如果之前发起过支付宝（待支付），直接复用并改成本次余额支付，
        // 否则会出现“一条待支付 + 一条已支付”，退款和关单都不知道该认哪条
        Payment payment = paymentMapper.selectByOrderId(orderId);
        boolean pendingAlipay = payment != null
                && Integer.valueOf(1).equals(payment.getPaymentMethod())
                && Integer.valueOf(0).equals(payment.getStatus());
        if (payment == null) {
            payment = new Payment();
            // 用订单号派生：payment_no 有唯一索引，原来用 currentTimeMillis 时
            // 两笔订单在同一毫秒支付会撞唯一键，直接 500
            payment.setPaymentNo("PAY" + order.getOrderNo());
            payment.setOrderId(orderId);
            payment.setOrderNo(order.getOrderNo());
            payment.setAmount(paidAmount);
            payment.setPaymentMethod(paymentMethod);
            payment.setStatus(1); // 已支付
            payment.setCreateTime(new Date());
            payment.setPayTime(new Date());
            paymentMapper.insert(payment);
        } else {
            payment.setAmount(paidAmount);
            payment.setPaymentMethod(paymentMethod);
            payment.setStatus(1);
            payment.setPayTime(new Date());
            paymentMapper.update(payment);
        }

        // 券标记已使用
        couponService.useCoupon(couponUserId, orderId);

        // 条件更新：只有仍处于待支付(0)才置为待发货(1)，与超时取消互斥；失败抛异常回滚已扣余额与券
        if (orderMapper.payIfUnpaid(orderId, new Date()) == 0) {
            throw new RuntimeException("订单已取消或状态已变更，请刷新后重试");
        }
        // 余额付完后，之前那个支付宝待支付单必须关掉，否则用户还能再付一次
        if (pendingAlipay) {
            alipayGateway.close(order.getOrderNo());
        }
        // 通知商家有新订单待发货（afterCommit 才发，回滚不会误通知）
        notifyService.publish(com.petmall.notify.NotifyType.ORDER_PAID_TO_MERCHANT, "order", orderId);
        // 状态从待支付变待发货，订单列表缓存必须失效（否则刷新还是"待支付 + 支付按钮"）
        cacheListHelper.invalidateAfterCommit("order");
        return true;
    }

    @Override
    public void prepareAlipayPayment(Order order) {
        // 同一订单复用同一 out_trade_no（=订单号），已有支付记录就不再插一条
        if (paymentMapper.selectByOrderId(order.getId()) != null) {
            return;
        }
        Payment payment = new Payment();
        payment.setPaymentNo("PAY" + order.getOrderNo());
        payment.setOrderId(order.getId());
        payment.setOrderNo(order.getOrderNo());
        payment.setAmount(order.getTotalAmount());
        payment.setPaymentMethod(1); // 1-支付宝
        payment.setStatus(0);        // 待支付
        payment.setCreateTime(new Date());
        paymentMapper.insert(payment);
        // 查单补偿链启动（docs/TODO.md 第 7 项）：30s 后第一条，之后 1m/2m/5m/10m 退避；
        // 消息丢了无妨，10 分钟一次的扫表兜底仍在
        taskProducer.send(com.petmall.task.TaskEvent.of(
                        com.petmall.task.TaskType.ORDER_RECONCILE, payment.getId(), 0),
                com.petmall.task.ReconcileBackoff.SECONDS[0]);
    }

    @Override
    @Transactional
    public AlipayPayResult confirmAlipayPayment(String orderNo, String tradeNo, BigDecimal amount) {
        Order order = orderMapper.selectByOrderNo(orderNo);
        if (order == null) {
            log.warn("支付宝回调：订单不存在 orderNo={}", orderNo);
            recordAnomaly(orderNo, tradeNo, amount, "订单不存在");
            return AlipayPayResult.ANOMALY;
        }
        // 金额必须与订单金额一致，防止改价或伪造通知
        if (order.getTotalAmount() == null || order.getTotalAmount().compareTo(amount) != 0) {
            log.error("支付宝回调金额不一致 orderNo={} 订单={} 回调={}",
                    orderNo, order.getTotalAmount(), amount);
            recordAnomaly(orderNo, tradeNo, amount, "金额与订单不一致");
            return AlipayPayResult.ANOMALY;
        }
        Payment payment = paymentMapper.selectByOrderId(order.getId());
        if (payment != null && Integer.valueOf(1).equals(payment.getStatus())) {
            if (tradeNo != null && tradeNo.equals(payment.getTradeNo())) {
                return AlipayPayResult.DUPLICATE; // 同一笔交易的重复通知
            }
            // 订单已经被余额付过（或换了一笔交易又付一次）：这笔钱不该收，原路退回
            log.warn("订单 {} 已通过渠道 {} 支付，又收到支付宝付款 tradeNo={}，按异常处理",
                    orderNo, payment.getPaymentMethod(), tradeNo);
            recordAnomaly(orderNo, tradeNo, amount, "订单已通过其它方式支付");
            return AlipayPayResult.ANOMALY;
        }
        if (order.getStatus() == null || order.getStatus() != 0) {
            log.warn("订单 {} 当前状态 {}，收到支付宝付款 tradeNo={}，按异常处理",
                    orderNo, order.getStatus(), tradeNo);
            recordAnomaly(orderNo, tradeNo, amount, order.getStatus() == 4 ? "订单已取消" : "订单状态异常");
            return AlipayPayResult.ANOMALY;
        }
        if (payment == null) {
            payment = new Payment();
            payment.setPaymentNo("PAY" + orderNo);
            payment.setOrderId(order.getId());
            payment.setOrderNo(orderNo);
            payment.setAmount(amount);
            payment.setPaymentMethod(1);
            payment.setCreateTime(new Date());
            paymentMapper.insert(payment);
        }
        payment.setTradeNo(tradeNo);
        payment.setStatus(1);
        payment.setPayTime(new Date());
        payment.setNotifyTime(new Date());
        paymentMapper.update(payment);

        // 与超时取消互斥：只有仍是待支付(0)才能置为待发货(1)
        if (orderMapper.payIfUnpaid(order.getId(), new Date()) == 0) {
            throw new RuntimeException("订单状态已变更，请人工核对 orderNo=" + orderNo);
        }
        log.info("支付宝支付成功 orderNo={} tradeNo={} amount={}", orderNo, tradeNo, amount);
        notifyService.publish(com.petmall.notify.NotifyType.ORDER_PAID_TO_MERCHANT, "order", order.getId());
        // 回调/查单入账后必须清列表缓存，否则用户付完款刷新还是"待支付 + 支付按钮"
        cacheListHelper.invalidateAfterCommit("order");
        return AlipayPayResult.PAID;
    }

    /**
     * 记录“钱收了但订单不该收”的流水，并尽量原路退回。
     *
     * <p>自动退款成功就直接标记已处理；失败（或缺交易号）留 handled=0，等人工核对。
     */
    private void recordAnomaly(String orderNo, String tradeNo, BigDecimal amount, String reason) {
        boolean refunded = false;
        if (tradeNo != null && !tradeNo.trim().isEmpty()) {
            refunded = alipayGateway.refund(tradeNo, orderNo, amount);
        }
        PaymentAnomaly anomaly = new PaymentAnomaly();
        anomaly.setOrderNo(orderNo == null ? "" : orderNo);
        anomaly.setTradeNo(tradeNo);
        anomaly.setAmount(amount);
        anomaly.setReason(reason);
        anomaly.setAutoRefunded(refunded ? 1 : 0);
        anomaly.setHandled(refunded ? 1 : 0);
        anomaly.setCreateTime(new Date());
        anomaly.setHandleTime(refunded ? new Date() : null);
        anomaly.setRemark(refunded ? "已自动原路退回" : "需人工退款");
        try {
            anomalyMapper.insert(anomaly);
        } catch (DuplicateKeyException e) {
            // 支付宝会重发通知，同一 trade_no 只记一条
            log.info("异常流水已存在，跳过 orderNo={} tradeNo={}", orderNo, tradeNo);
            return;
        }
        // 钱的问题必须有人盯：通知管理员（afterCommit，回滚不会误发）
        if (anomaly.getId() != null) {
            notifyService.publish(com.petmall.notify.NotifyType.PAYMENT_ANOMALY,
                    "payment_anomaly", anomaly.getId());
        }
    }

    @Override
    public boolean shipOrder(Long orderId, String logisticsNo, String logisticsCompany) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || order.getStatus() != 1) {
            return false;
        }
        order.setStatus(2); // 待收货
        order.setShipTime(new Date());
        order.setUpdateTime(new Date());
        boolean ok = orderMapper.updateLogistics(orderId, logisticsNo, logisticsCompany) > 0;
        if (ok) {
            cacheListHelper.invalidate("order");
            notifyService.publish(com.petmall.notify.NotifyType.ORDER_SHIPPED, "order", orderId);
        }
        return ok;
    }

    @Override
    @Transactional
    public boolean receiveOrder(Long orderId) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || order.getStatus() != 2) {
            return false;
        }
        order.setStatus(3); // 已完成
        order.setReceiveTime(new Date());
        order.setUpdateTime(new Date());
        
        // 更新商品销量
        List<OrderItem> items = orderItemMapper.selectByOrderId(orderId);
        for (OrderItem item : items) {
            Product product = productMapper.selectById(item.getProductId());
            if (product != null) {
                int currentSales = product.getSales() != null ? product.getSales() : 0;
                product.setSales(currentSales + item.getQuantity());
                productMapper.update(product);
            }
        }

        boolean ok = orderMapper.update(order) > 0;
        if (ok) {
            cacheListHelper.invalidateAfterCommit("order");
            cacheListHelper.invalidateAfterCommit("product");   // 销量变了，商品列表按销量排序要跟着变
            // 收货 3 天后邀评：延时消息只是触发器，到点会回查"订单已完成且确实没评价"才发
            notifyService.publishDelay(com.petmall.notify.NotifyType.ORDER_REVIEW_INVITE, "order",
                    orderId, reviewInviteDelaySeconds(), "ORDER_REVIEW_INVITE:" + orderId);
        }
        return ok;
    }

    @Override
    @Transactional
    public boolean cancelOrder(Long orderId) {
        // 只允许取消“待支付”订单。以前允许 status<3 取消，导致已付款（待发货/待收货）的订单
        // 也能被取消：状态变已取消、库存回补，但钱不退、支付记录还是已支付，用户钱货两空。
        // 已支付的必须走申请退款（refundOrder）。
        if (orderMapper.cancelIfUnpaid(orderId) == 0) {
            return false;
        }

        // 恢复库存
        List<OrderItem> items = orderItemMapper.selectByOrderId(orderId);
        for (OrderItem item : items) {
            productMapper.updateStock(item.getProductId(), item.getQuantity());
        }
        // 订单已取消，收银台那边的待支付单必须一并关掉，否则用户还能继续付款
        Order cancelled = orderMapper.selectById(orderId);
        Payment pending = paymentMapper.selectByOrderId(orderId);
        if (cancelled != null && pending != null && Integer.valueOf(0).equals(pending.getStatus())
                && Integer.valueOf(1).equals(pending.getPaymentMethod()) && alipayProperties.isReady()) {
            alipayGateway.close(cancelled.getOrderNo());
        }
        // 通知商家：这单不用发了
        notifyService.publish(com.petmall.notify.NotifyType.ORDER_CANCELLED_TO_MERCHANT, "order", orderId);
        // 取消退券（退款不退券）：钱已经按券后价退给用户，券就不该再回来
        couponService.releaseCoupon(orderId);
        cacheListHelper.invalidateAfterCommit("order");
        cacheListHelper.invalidateAfterCommit("product");   // 库存回补了，商品列表不能还显示售罄
        return true;
    }

    /**
     * 主动查单：回调丢失时的兜底（用户关掉收银台也能最终一致）。
     * 不抛异常——查不到、未支付、网络抖动都静默跳过，下一轮再来。
     */
    @Override
    public boolean syncAlipayPayment(String orderNo) {
        try {
            AlipayTradeQueryResponse resp = alipayGateway.query(orderNo);
            if (resp == null || !resp.isSuccess()) {
                return false;
            }
            String status = resp.getTradeStatus();
            if (!"TRADE_SUCCESS".equals(status) && !"TRADE_FINISHED".equals(status)) {
                return false; // WAIT_BUYER_PAY / CLOSED 等都不入账
            }
            BigDecimal amount = new BigDecimal(resp.getTotalAmount());
            AlipayPayResult result = confirmAlipayPayment(orderNo, resp.getTradeNo(), amount);
            if (result == AlipayPayResult.PAID) {
                log.info("查单补偿入账 orderNo={} tradeNo={}", orderNo, resp.getTradeNo());
                return true;
            }
            if (result == AlipayPayResult.ANOMALY) {
                log.warn("查单补偿发现异常 orderNo={} tradeNo={}（已记流水）", orderNo, resp.getTradeNo());
            }
        } catch (Exception e) {
            log.debug("查单未成功 orderNo={}: {}", orderNo, e.getMessage());
        }
        return false;
    }

    /**
     * 扫表兜底（已降为 10 分钟一次，docs/TODO.md 第 7 项）：快路径是支付单创建后投的
     * 30s/1m/2m/5m/10m 退避定时消息，这里只补消息链路失败的场景。
     *
     * <p>为什么需要：cpolar 免费域名重启会变，回调可能发到旧地址；即使回调正常，
     * 运营商抖动也可能丢通知。查到 TRADE_SUCCESS 就走与回调完全相同的 confirmAlipayPayment
     * （幂等、金额校验、异常流水共用）。
     *
     * <p>不加 @Transactional：外部 HTTP 调用不能占着数据库连接；每条订单各自进 confirm 的事务。
     * 多实例部署时同一订单可能被重复查，但 confirmAlipayPayment 幂等，不会重复入账。
     */
    @Scheduled(initialDelay = 20_000L, fixedDelayString = "${alipay.reconcile-scan-ms:600000}")
    public int reconcilePendingAlipayOrders() {
        if (!alipayProperties.isReady()) {
            return 0; // 支付宝未配置（或凭据缺失）时静默跳过
        }
        Date since = new Date(System.currentTimeMillis() - 2 * 60 * 60 * 1000L);
        int synced = 0;
        for (Payment pending : paymentMapper.selectPendingAlipay(since, 50)) {
            if (pending.getOrderNo() == null) {
                continue;
            }
            if (syncAlipayPayment(pending.getOrderNo())) {
                synced++;
            }
        }
        return synced;
    }

    /**
     * 扫表兜底（已降为 10 分钟一次，docs/TODO.md 第 7 项）：快路径是下单时投的
     * "支付超时"时刻定时消息，消费端调 {@link #cancelTimeoutOrder}；这里只补消息丢失的场景。
     * ponytail: 进程内单实例调度够用；多实例同时跑也不会重复取消（cancelIfUnpaid 是条件更新），
     * 只是多几轮空查询。真要集群化再上 Quartz/分布式锁。
     */
    @Scheduled(initialDelay = 30_000L, fixedDelayString = "${order.pay.fallback-scan-ms:600000}")
    @Transactional
    public int cancelTimeoutOrders() {
        Date deadline = new Date(System.currentTimeMillis() - payTimeoutMinutes * 60_000L);
        int cancelled = 0;
        for (Long id : orderMapper.selectExpiredUnpaidIds(deadline)) {
            if (cancelTimeoutOrder(id)) {
                cancelled++;
            }
        }
        return cancelled;
    }

    /**
     * 取消一笔超时未支付订单（延时消息消费端与扫表兜底共用的单条逻辑）。
     *
     * <p>条件更新抢"取消权"（WHERE status=0），抢到才回补库存/关支付宝单/通知——
     * 消息重投、消费端与扫表并发都天然幂等。消费端经接口代理调用进独立事务；
     * 扫表自调用则并入扫表的大事务，与改造前语义一致。
     */
    @Override
    @Transactional
    public boolean cancelTimeoutOrder(Long orderId) {
        if (orderMapper.cancelIfUnpaid(orderId) == 0) {
            return false; // 已被用户支付或取消
        }
        for (OrderItem item : orderItemMapper.selectByOrderId(orderId)) {
            productMapper.updateStock(item.getProductId(), item.getQuantity());
        }
        // 支付宝待支付单要一并关掉，否则订单已取消但用户仍能付款
        Payment pending = paymentMapper.selectByOrderId(orderId);
        if (pending != null && Integer.valueOf(1).equals(pending.getPaymentMethod())
                && Integer.valueOf(0).equals(pending.getStatus())) {
            Order cancelledOrder = orderMapper.selectById(orderId);
            if (cancelledOrder != null) {
                alipayGateway.close(cancelledOrder.getOrderNo());
            }
        }
        // 通知买家：订单已因超时取消（afterCommit 才发）
        notifyService.publish(com.petmall.notify.NotifyType.ORDER_TIMEOUT_CANCELLED, "order", orderId);
        cacheListHelper.invalidateAfterCommit("order");   // 状态变了，列表不能还挂在待支付
        cacheListHelper.invalidateAfterCommit("product"); // 库存回补
        return true;
    }

    /**
     * 支付宝订单查单补偿链的消费端逻辑：回源查这笔支付单，仍未支付就向支付宝查单，
     * 查成即终止；没查成且退避链没跑完，就投下一条定时消息。
     * 链跑完仍未支付不再自投——10 分钟一次的扫表兜底接手。
     */
    @Override
    public void reconcileAlipayOrder(Long paymentId, int step) {
        if (!alipayProperties.isReady()) {
            return;
        }
        Payment payment = paymentMapper.selectById(paymentId);
        if (payment == null || !Integer.valueOf(0).equals(payment.getStatus())
                || payment.getOrderNo() == null) {
            return; // 已支付/已关闭/脏数据，链终止
        }
        syncAlipayPayment(payment.getOrderNo());
        Payment fresh = paymentMapper.selectById(paymentId);
        if (fresh == null || !Integer.valueOf(0).equals(fresh.getStatus())) {
            return; // 这次查到了（或状态已变），链终止
        }
        Order order = orderMapper.selectById(fresh.getOrderId());
        if (order == null || order.getStatus() == null || order.getStatus() != 0) {
            return; // 订单已取消/已支付，没有再查的意义
        }
        if (step + 1 < com.petmall.task.ReconcileBackoff.length()) {
            taskProducer.send(com.petmall.task.TaskEvent.of(
                            com.petmall.task.TaskType.ORDER_RECONCILE, paymentId, step + 1),
                    com.petmall.task.ReconcileBackoff.SECONDS[step + 1]);
        }
    }

    @Override
    @Transactional
    public boolean refundOrder(Long orderId) {
        Order order = orderMapper.selectById(orderId);
        // 已支付且还没退款/退款中就可以申请：待发货(1)、待收货(2)、已完成(3)。
        // 以前只允许已完成，导致"付了钱还没发货"的用户既不能取消（取消不退钱）也不能退款。
        if (order == null || order.getStatus() == null
                || (order.getStatus() != 1 && order.getStatus() != 2 && order.getStatus() != 3)) {
            return false;
        }
        order.setStatus(5); // 退款中
        order.setUpdateTime(new Date());
        boolean ok = orderMapper.update(order) > 0;
        if (ok) {
            // 通知商家来处理退款（afterCommit）
            notifyService.publish(com.petmall.notify.NotifyType.REFUND_APPLIED, "order", orderId);
            cacheListHelper.invalidateAfterCommit("order");   // 1/2/3→5，列表要显示"退款中"
        }
        return ok;
    }

    @Override
    @Transactional
    public boolean processRefund(Long orderId, boolean agree) {
        Order order = orderMapper.selectById(orderId);
        if (order == null || order.getStatus() != 5) {
            return false;
        }

        if (agree) {
            // 商家同意退款
            // 1. 按实付金额退回余额：支付时扣的是券后价（见 payOrder 的 paidAmount），
            //    若按订单原价退，用券的那部分差额会被白送给用户
            Payment payment = paymentMapper.selectByOrderId(orderId);
            BigDecimal refundAmount = order.getTotalAmount();
            if (payment != null && payment.getAmount() != null) {
                refundAmount = payment.getAmount();
            } else {
                log.warn("订单 {} 缺少支付记录，按订单原价 {} 退款", order.getOrderNo(), refundAmount);
            }

            // 按渠道原路退回：余额支付退回余额；支付宝必须调 alipay.trade.refund，
            // 否则钱会凭空多进用户余额（支付宝那边一分没退，平台白送一笔）
            int method = (payment != null && payment.getPaymentMethod() != null)
                    ? payment.getPaymentMethod() : 4;
            if (method == 1) {
                String tradeNo = payment.getTradeNo();
                if (tradeNo == null || tradeNo.trim().isEmpty()) {
                    // 历史脏数据：标了支付宝却没有交易号，说明当时根本没真实付款。
                    // 这种单不能退余额（凭空造钱），只改状态 + 回补库存，留日志人工核对
                    log.error("订单 {} 标记为支付宝但没有 trade_no，跳过退款金额，仅恢复订单与库存", order.getOrderNo());
                } else if (!alipayGateway.refund(tradeNo, order.getOrderNo(), refundAmount)) {
                    // 退款失败必须抛异常回滚：订单留在“退款中”让商家重试，不能先把状态和库存改了
                    throw new RuntimeException("支付宝退款失败，请稍后重试或联系客服");
                }
            } else if (method == 5) {
                // 银联退款没接自动接口（docs/payment/unionpay-v1.md 明确不做）。绝不能像以前那样
                // 落到下面的"退余额"分支——银联那边一分没退，平台凭空给用户加钱。
                throw new RuntimeException("银联订单需在银联商户后台退款，暂不支持自动退款，请联系管理员");
            } else {
                userMapper.updateBalance(order.getUserId(), refundAmount);
            }

            // 2. 更新支付记录状态
            if (payment != null) {
                payment.setStatus(2); // 已退款
                paymentMapper.update(payment);
            }

            // 3. 更新订单状态为已退款
            order.setStatus(6); // 已退款
            order.setUpdateTime(new Date());
            orderMapper.update(order);

            // 4. 只有"还没发货"才回补库存：已发货的货在买家手上，回补会让库存虚增
            if (order.getShipTime() == null) {
                List<OrderItem> items = orderItemMapper.selectByOrderId(orderId);
                for (OrderItem item : items) {
                    productMapper.updateStock(item.getProductId(), item.getQuantity());
                }
            } else {
                log.info("订单 {} 已发货，退款不回补库存（货在买家手上）", order.getOrderNo());
            }
        } else {
            // 商家拒绝退款：按订单原来的进度恢复，不能一律当"已完成"
            order.setStatus(originalStatusBeforeRefund(order));
            order.setUpdateTime(new Date());
            orderMapper.update(order);
        }
        // 通知买家退款结果（同意→已退回 / 拒绝→未通过），消费端按最新状态生成文案
        notifyService.publish(com.petmall.notify.NotifyType.REFUND_FINISHED, "order", orderId);
        // 退款结果改的是买家侧的订单状态（5→6 或 5→1/2/3），列表缓存必须跟着失效；同意且未发货时还回补了库存
        cacheListHelper.invalidateAfterCommit("order");
        cacheListHelper.invalidateAfterCommit("product");
        return true;
    }

    /**
     * 退款被拒后该回到哪个状态。
     *
     * <p>申请退款时只把 status 改成了 5，原状态没落库，只能靠时间戳推断：
     * 有收货时间=已完成(3)，有发货时间=待收货(2)，都没有=待发货(1)。
     */
    private int originalStatusBeforeRefund(Order order) {
        if (order.getReceiveTime() != null) {
            return 3;
        }
        if (order.getShipTime() != null) {
            return 2;
        }
        return 1;
    }

    /** 邀评延时秒数：优先用显式秒数（验收/临时调整），否则按天换算 */
    private long reviewInviteDelaySeconds() {
        if (reviewInviteSeconds > 0) {
            return reviewInviteSeconds;
        }
        return Math.max(1, reviewInviteDays) * 86400L;
    }

    /**
     * 抢"这一小时已提醒过"的标记：SETNX + 1 小时 TTL。
     * Redis 异常时返回 true（宁可多提醒一次，也不能漏了卖断货）。
     */
    private boolean tryMarkStockAlerted(Long productId) {
        try {
            return redisson.<String>getBucket(STOCK_ALERT_KEY + productId)
                    .trySet("1", 1L, java.util.concurrent.TimeUnit.HOURS);
        } catch (Exception e) {
            log.debug("库存告警去重标记失败，本次照发: {}", e.getMessage());
            return true;
        }
    }

    /** 余额支付密码是否已被锁定。Redis 异常时降级为不锁，绝不因为计数组件挂了挡住正常支付。 */
    private boolean isPayPasswordLocked(Long userId) {
        try {
            org.redisson.api.RBucket<Integer> bucket = redisson.getBucket(PWD_FAIL_KEY + userId);
            Integer fails = bucket.get();
            return fails != null && fails >= PWD_MAX_FAIL;
        } catch (Exception e) {
            log.debug("读取支付密码失败次数异常，降级放行: {}", e.getMessage());
            return false;
        }
    }

    private void markPayPasswordFail(Long userId) {
        try {
            org.redisson.api.RBucket<Integer> bucket = redisson.getBucket(PWD_FAIL_KEY + userId);
            Integer fails = bucket.get();
            int next = (fails == null ? 0 : fails) + 1;
            // 每次错误都重置 TTL：连续错才锁，零散错会自动过期
            bucket.set(next, PWD_LOCK_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            log.debug("记录支付密码失败次数异常: {}", e.getMessage());
        }
    }

    private void resetPayPasswordFail(Long userId) {
        try {
            redisson.getBucket(PWD_FAIL_KEY + userId).delete();
        } catch (Exception e) {
            log.debug("清空支付密码失败次数异常: {}", e.getMessage());
        }
    }
}

