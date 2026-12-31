package com.petmall.service.impl;

import com.alipay.api.response.AlipayTradeQueryResponse;
import com.petmall.config.AlipayProperties;
import com.petmall.entity.Order;
import com.petmall.entity.OrderItem;
import com.petmall.entity.Payment;
import com.petmall.entity.Product;
import com.petmall.mapper.CartMapper;
import com.petmall.mapper.OrderItemMapper;
import com.petmall.entity.PaymentAnomaly;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.PaymentAnomalyMapper;
import com.petmall.mapper.PaymentMapper;
import com.petmall.mapper.ProductMapper;
import com.petmall.mapper.UserMapper;
import com.petmall.pay.AlipayGateway;
import com.petmall.pay.AlipayPayResult;
import com.petmall.service.CouponService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 状态机并发保护的回归测试：条件更新命中 0 行时必须失败，不能把库存扣成负数或重复回补。
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceImplTest {

    @Mock
    private OrderMapper orderMapper;
    @Mock
    private OrderItemMapper orderItemMapper;
    @Mock
    private CartMapper cartMapper;
    @Mock
    private ProductMapper productMapper;
    @Mock
    private PaymentMapper paymentMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private CouponService couponService;
    @Mock
    private AlipayGateway alipayGateway;
    @Mock
    private PaymentAnomalyMapper anomalyMapper;
    @Mock
    private AlipayProperties alipayProperties;
    /** 站内信是旁路：这里给个 mock，验证业务不受影响（发不发通知另有测试） */
    @Mock
    private com.petmall.service.NotifyService notifyService;

    /** 列表缓存也是旁路：状态变更后只负责失效，不参与业务结果 */
    @Mock
    private com.petmall.common.CacheListHelper cacheListHelper;
    /** 秒杀活动表：秒杀订单的价格只从这张表取，不信前端 */
    @Mock
    private com.petmall.mapper.SeckillActivityMapper activityMapper;
    /** 支付密码失败计数走 Redis；未 stub 时读取会抛异常，代码里降级为"不锁"，不影响用例 */
    @Mock
    private org.redisson.api.RedissonClient redisson;
    /** 延时任务生产端（docs/TODO.md 第 7 项）：只验证"投了什么"，投递本身是 mock */
    @Mock
    private com.petmall.task.TaskProducer taskProducer;

    @InjectMocks
    private OrderServiceImpl orderService;

    @Test
    void createOrder_failsWhenConcurrentOrderDrainsTheStock() {
        Product product = product(1L, "狗粮", "100", 5, 2L);

        OrderItem item = new OrderItem();
        item.setProductId(1L);
        item.setQuantity(1);

        Order order = new Order();
        order.setUserId(12L);
        order.setOrderItems(Collections.singletonList(item));

        when(productMapper.selectById(1L)).thenReturn(product);
        // 读到的库存够，但真正扣减时已被另一个请求抢空 → 条件更新命中 0 行
        when(productMapper.updateStock(anyLong(), anyInt())).thenReturn(0);

        RuntimeException ex = assertThrows(RuntimeException.class, () -> orderService.createOrder(order));
        assertEquals("商品库存不足：狗粮", ex.getMessage());
    }

    @Test
    void createOrder_succeedsWhenStockIsActuallyDeducted() {
        Product product = product(1L, "狗粮", "100", 5, 2L);

        OrderItem item = new OrderItem();
        item.setProductId(1L);
        item.setQuantity(1);

        Order order = new Order();
        order.setUserId(12L);
        order.setOrderItems(Collections.singletonList(item));

        when(productMapper.selectById(1L)).thenReturn(product);
        when(productMapper.updateStock(anyLong(), anyInt())).thenReturn(1);

        Order created = orderService.createOrder(order);
        assertEquals(new BigDecimal("100"), created.getTotalAmount());
    }

    @Test
    void createOrder_rejectsNegativeQuantityWhichWouldRefillStock() {
        // 负数数量会让小计变负、updateStock(-(-5)) 反而加库存 = 凭空造货并且倒贴钱
        OrderItem item = new OrderItem();
        item.setProductId(1L);
        item.setQuantity(-5);
        Order order = new Order();
        order.setUserId(12L);
        order.setOrderItems(Collections.singletonList(item));

        RuntimeException ex = assertThrows(RuntimeException.class, () -> orderService.createOrder(order));
        assertEquals("购买数量必须大于 0", ex.getMessage());
        verify(productMapper, never()).updateStock(anyLong(), anyInt());
    }

    @Test
    void createOrder_ignoresClientOverridePrice() {
        // 前端传 overridePrice=0.01 不能生效，价格只能来自商品/活动表
        Product product = product(1L, "狗粮", "100", 5, 2L);
        OrderItem item = new OrderItem();
        item.setProductId(1L);
        item.setQuantity(1);
        item.setOverridePrice(new BigDecimal("0.01"));
        Order order = new Order();
        order.setUserId(12L);
        order.setOrderItems(Collections.singletonList(item));
        when(productMapper.selectById(1L)).thenReturn(product);
        when(productMapper.updateStock(anyLong(), anyInt())).thenReturn(1);

        Order created = orderService.createOrder(order);
        assertEquals(new BigDecimal("100"), created.getTotalAmount());
    }

    @Test
    void createOrder_rejectsMixingTwoMerchantsInOneOrder() {
        // 混单时 merchant_id 只记第一家，另一家永远看不到订单
        Product a = product(1L, "狗粮A", "100", 5, 2L);
        Product b = product(2L, "猫粮B", "50", 5, 3L);
        OrderItem i1 = new OrderItem();
        i1.setProductId(1L);
        i1.setQuantity(1);
        OrderItem i2 = new OrderItem();
        i2.setProductId(2L);
        i2.setQuantity(1);
        Order order = new Order();
        order.setUserId(12L);
        order.setOrderItems(Arrays.asList(i1, i2));
        when(productMapper.selectById(1L)).thenReturn(a);
        when(productMapper.selectById(2L)).thenReturn(b);

        RuntimeException ex = assertThrows(RuntimeException.class, () -> orderService.createOrder(order));
        assertTrue(ex.getMessage().contains("同一商家"));
    }

    @Test
    void createOrder_alertsMerchantOnlyOncePerHourWhenStockRunsLow() {
        // 库存降到阈值 → 发一次 STOCK_LOW；同一小时内的第二单被 SETNX 挡住
        Product product = product(1L, "狗粮", "100", 5, 2L);
        OrderItem item = new OrderItem();
        item.setProductId(1L);
        item.setQuantity(1);
        Order order = new Order();
        order.setUserId(12L);
        order.setOrderItems(Collections.singletonList(item));
        when(productMapper.selectById(1L)).thenReturn(product);
        when(productMapper.updateStock(anyLong(), anyInt())).thenReturn(1);
        org.springframework.test.util.ReflectionTestUtils.setField(orderService, "lowStockThreshold", 5);
        @SuppressWarnings("unchecked")
        org.redisson.api.RBucket<String> bucket = mock(org.redisson.api.RBucket.class);
        // getBucket 的泛型在编译期无法对齐，用 doReturn 绕开
        org.mockito.Mockito.doReturn(bucket).when(redisson).getBucket(anyString());
        when(bucket.trySet(anyString(), anyLong(), any())).thenReturn(false);   // 1 小时内已提醒过

        orderService.createOrder(order);

        verify(notifyService, never()).publish(eq(com.petmall.notify.NotifyType.STOCK_LOW), anyString(), anyLong());
    }

    @Test
    void cancelOrder_onlyCancelsUnpaid() {
        // 已付款订单不允许"取消"（取消不退钱），必须走退款
        when(orderMapper.cancelIfUnpaid(9L)).thenReturn(0);
        assertFalse(orderService.cancelOrder(9L));
        verify(orderItemMapper, never()).selectByOrderId(anyLong());
    }

    private Product product(Long id, String name, String price, int stock, Long merchantId) {
        Product p = new Product();
        p.setId(id);
        p.setName(name);
        p.setPrice(new BigDecimal(price));
        p.setStock(stock);
        p.setMerchantId(merchantId);
        p.setStatus(1);   // 上架
        return p;
    }

    @Test
    void payOrder_rejectsThirdPartyMethodSoNobodyPaysForFree() {
        // 传 paymentMethod=1（支付宝）但不经过支付宝回调 → 必须拒绝，
        // 否则这个接口等于「免费下单」入口
        Order order = new Order();
        order.setId(8L);
        order.setUserId(12L);
        order.setOrderNo("PT8");
        order.setStatus(0);
        order.setTotalAmount(new BigDecimal("100"));

        when(orderMapper.selectById(8L)).thenReturn(order);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> orderService.payOrder(8L, 1, null, null));
        assertTrue(ex.getMessage().contains("支付渠道"));
        verify(paymentMapper, never()).insert(any(Payment.class));
        verify(orderMapper, never()).payIfUnpaid(anyLong(), any(Date.class));
    }

    @Test
    void payOrder_failsWhenOrderWasCancelledByTimeoutTask() {
        Order order = new Order();
        order.setId(7L);
        order.setUserId(12L);
        order.setOrderNo("PT1");
        order.setStatus(0);
        order.setTotalAmount(new BigDecimal("100"));

        // 余额支付：需要用户余额与密码都能对上，才能走到后面的条件更新
        com.petmall.entity.User user = new com.petmall.entity.User();
        user.setId(12L);
        user.setBalance(new BigDecimal("1000"));
        user.setPassword("e10adc3949ba59abbe56e057f20f883e"); // md5("123456")

        when(orderMapper.selectById(7L)).thenReturn(order);
        when(userMapper.selectById(12L)).thenReturn(user);
        when(couponService.applyCoupon(any(), any(), any())).thenReturn(new BigDecimal("100"));
        when(userMapper.deductBalance(eq(12L), any())).thenReturn(1);
        // 超时任务已把它改成 4（已取消）→ 条件更新命中 0 行，必须抛异常回滚余额与券
        when(orderMapper.payIfUnpaid(anyLong(), any(Date.class))).thenReturn(0);

        assertThrows(RuntimeException.class, () -> orderService.payOrder(7L, 4, "123456", null));
        // 扣掉的钱会被事务回滚，这里只验证确实走了条件扣款（防并发超扣）
        verify(userMapper).deductBalance(eq(12L), any());
    }

    @Test
    void processRefund_refundsPaidAmountNotOrderTotal() {
        // 订单原价 299，用「满100减20」实付 279；退款只能退 279，否则券的差额被白送
        Order order = new Order();
        order.setId(9L);
        order.setUserId(12L);
        order.setOrderNo("PT9");
        order.setStatus(5); // 退款中
        order.setTotalAmount(new BigDecimal("299"));

        Payment payment = new Payment();
        payment.setOrderId(9L);
        payment.setAmount(new BigDecimal("279"));

        when(orderMapper.selectById(9L)).thenReturn(order);
        when(paymentMapper.selectByOrderId(9L)).thenReturn(payment);
        when(orderItemMapper.selectByOrderId(9L)).thenReturn(Collections.emptyList());

        assertTrue(orderService.processRefund(9L, true));
        verify(userMapper).updateBalance(12L, new BigDecimal("279"));
        verify(userMapper, never()).updateBalance(12L, new BigDecimal("299"));
    }

    @Test
    void processRefund_fallsBackToOrderTotalWhenPaymentMissing() {
        Order order = new Order();
        order.setId(10L);
        order.setUserId(12L);
        order.setOrderNo("PT10");
        order.setStatus(5);
        order.setTotalAmount(new BigDecimal("150"));

        when(orderMapper.selectById(10L)).thenReturn(order);
        when(paymentMapper.selectByOrderId(10L)).thenReturn(null);
        when(orderItemMapper.selectByOrderId(10L)).thenReturn(Collections.emptyList());

        assertTrue(orderService.processRefund(10L, true));
        verify(userMapper).updateBalance(12L, new BigDecimal("150"));
    }

    @Test
    void payOrder_reusesPendingAlipayRecordInsteadOfInsertingSecondOne() {
        // 先发起过支付宝（一条待支付记录），随后改用余额付：必须复用那条，不能再插一条
        Order order = new Order();
        order.setId(9L);
        order.setUserId(12L);
        order.setOrderNo("PT9");
        order.setStatus(0);
        order.setTotalAmount(new BigDecimal("100"));

        Payment pending = new Payment();
        pending.setId(100L);
        pending.setOrderId(9L);
        pending.setOrderNo("PT9");
        pending.setAmount(new BigDecimal("100"));
        pending.setPaymentMethod(1);
        pending.setStatus(0);

        com.petmall.entity.User user = new com.petmall.entity.User();
        user.setId(12L);
        user.setBalance(new BigDecimal("1000"));
        user.setPassword("e10adc3949ba59abbe56e057f20f883e");

        when(orderMapper.selectById(9L)).thenReturn(order);
        when(paymentMapper.selectByOrderId(9L)).thenReturn(pending);
        when(userMapper.selectById(12L)).thenReturn(user);
        when(couponService.applyCoupon(any(), any(), any())).thenReturn(new BigDecimal("100"));
        when(userMapper.deductBalance(eq(12L), any())).thenReturn(1);
        when(orderMapper.payIfUnpaid(anyLong(), any(Date.class))).thenReturn(1);

        assertTrue(orderService.payOrder(9L, 4, "123456", null));
        verify(paymentMapper, never()).insert(any(Payment.class));
        verify(paymentMapper).update(pending);
        // 之前那条支付宝待支付单要关掉，否则用户还能再付一次
        verify(alipayGateway).close("PT9");
    }

    @Test
    void processRefund_refundsAlipayOrderToAlipayNotBalance() {
        Order order = new Order();
        order.setId(11L);
        order.setUserId(12L);
        order.setOrderNo("PT11");
        order.setStatus(5);
        order.setTotalAmount(new BigDecimal("199"));

        Payment payment = new Payment();
        payment.setOrderId(11L);
        payment.setAmount(new BigDecimal("199"));
        payment.setPaymentMethod(1);
        payment.setTradeNo("2026111522001486270509775363");
        payment.setStatus(1);

        when(orderMapper.selectById(11L)).thenReturn(order);
        when(paymentMapper.selectByOrderId(11L)).thenReturn(payment);
        when(orderItemMapper.selectByOrderId(11L)).thenReturn(Collections.emptyList());
        when(alipayGateway.refund("2026111522001486270509775363", "PT11", new BigDecimal("199")))
                .thenReturn(true);

        assertTrue(orderService.processRefund(11L, true));
        // 钱必须回支付宝，不能进余额账户
        verify(alipayGateway).refund("2026111522001486270509775363", "PT11", new BigDecimal("199"));
        verify(userMapper, never()).updateBalance(anyLong(), any());
        verify(orderMapper).update(any(Order.class));
    }

    @Test
    void processRefund_keepsOrderInRefundWhenAlipayRefundFails() {
        Order order = new Order();
        order.setId(12L);
        order.setUserId(12L);
        order.setOrderNo("PT12");
        order.setStatus(5);
        order.setTotalAmount(new BigDecimal("88"));

        Payment payment = new Payment();
        payment.setOrderId(12L);
        payment.setAmount(new BigDecimal("88"));
        payment.setPaymentMethod(1);
        payment.setTradeNo("2026111522001111111111111111");
        payment.setStatus(1);

        when(orderMapper.selectById(12L)).thenReturn(order);
        when(paymentMapper.selectByOrderId(12L)).thenReturn(payment);
        when(alipayGateway.refund(any(), any(), any())).thenReturn(false);

        assertThrows(RuntimeException.class, () -> orderService.processRefund(12L, true));
        // 退款失败必须回滚：订单留在“退款中”，不能先置已退款、也不能回补库存
        verify(orderMapper, never()).update(any(Order.class));
        verify(paymentMapper, never()).update(any(Payment.class));
        verify(userMapper, never()).updateBalance(anyLong(), any());
    }

    @Test
    void processRefund_alipayOrderWithoutTradeNoDoesNotCreateMoney() {
        // 历史脏数据：标了支付宝但没有交易号，说明从未真实付款 → 不能退余额（凭空造钱）
        Order order = new Order();
        order.setId(13L);
        order.setUserId(12L);
        order.setOrderNo("PT13");
        order.setStatus(5);
        order.setTotalAmount(new BigDecimal("1495"));

        Payment payment = new Payment();
        payment.setOrderId(13L);
        payment.setAmount(new BigDecimal("1495"));
        payment.setPaymentMethod(1);
        payment.setTradeNo(null);
        payment.setStatus(1);

        when(orderMapper.selectById(13L)).thenReturn(order);
        when(paymentMapper.selectByOrderId(13L)).thenReturn(payment);
        when(orderItemMapper.selectByOrderId(13L)).thenReturn(Collections.emptyList());

        assertTrue(orderService.processRefund(13L, true));
        verify(alipayGateway, never()).refund(any(), any(), any());
        verify(userMapper, never()).updateBalance(anyLong(), any());
        verify(orderMapper).update(any(Order.class)); // 状态仍要走到“已退款”
    }

    @Test
    void confirmAlipay_whenOrderAlreadyPaidByBalance_recordsAnomalyAndRefunds() {
        // 余额先付了，支付宝那边又付了一次：这笔钱不能算营收，要原路退回并留流水
        Order order = new Order();
        order.setId(20L);
        order.setUserId(12L);
        order.setOrderNo("PT20");
        order.setStatus(1);
        order.setTotalAmount(new BigDecimal("100"));

        Payment paid = new Payment();
        paid.setOrderId(20L);
        paid.setAmount(new BigDecimal("100"));
        paid.setPaymentMethod(4);
        paid.setStatus(1);

        when(orderMapper.selectByOrderNo("PT20")).thenReturn(order);
        when(paymentMapper.selectByOrderId(20L)).thenReturn(paid);
        when(alipayGateway.refund("2026ALI001", "PT20", new BigDecimal("100"))).thenReturn(true);

        assertEquals(AlipayPayResult.ANOMALY,
                orderService.confirmAlipayPayment("PT20", "2026ALI001", new BigDecimal("100")));

        ArgumentCaptor<PaymentAnomaly> captor = ArgumentCaptor.forClass(PaymentAnomaly.class);
        verify(anomalyMapper).insert(captor.capture());
        assertEquals(Integer.valueOf(1), captor.getValue().getAutoRefunded());
        assertEquals(Integer.valueOf(1), captor.getValue().getHandled());
        // 订单已经付过了，不能再改状态
        verify(orderMapper, never()).payIfUnpaid(anyLong(), any(Date.class));
    }

    @Test
    void confirmAlipay_whenOrderCancelled_keepsAnomalyPendingForManualRefund() {
        Order order = new Order();
        order.setId(21L);
        order.setUserId(12L);
        order.setOrderNo("PT21");
        order.setStatus(4); // 已取消
        order.setTotalAmount(new BigDecimal("50"));

        when(orderMapper.selectByOrderNo("PT21")).thenReturn(order);
        when(paymentMapper.selectByOrderId(21L)).thenReturn(null);
        when(alipayGateway.refund(any(), any(), any())).thenReturn(false); // 自动退款失败

        assertEquals(AlipayPayResult.ANOMALY,
                orderService.confirmAlipayPayment("PT21", "2026ALI002", new BigDecimal("50")));

        ArgumentCaptor<PaymentAnomaly> captor = ArgumentCaptor.forClass(PaymentAnomaly.class);
        verify(anomalyMapper).insert(captor.capture());
        // 自动退款失败 → 留待人工处理
        assertEquals(Integer.valueOf(0), captor.getValue().getAutoRefunded());
        assertEquals(Integer.valueOf(0), captor.getValue().getHandled());
        assertEquals("订单已取消", captor.getValue().getReason());
        verify(orderMapper, never()).payIfUnpaid(anyLong(), any(Date.class));
    }

    @Test
    void confirmAlipay_duplicateNotifyIsIdempotent() {
        Order order = new Order();
        order.setId(22L);
        order.setUserId(12L);
        order.setOrderNo("PT22");
        order.setStatus(1);
        order.setTotalAmount(new BigDecimal("66"));

        Payment paid = new Payment();
        paid.setOrderId(22L);
        paid.setAmount(new BigDecimal("66"));
        paid.setPaymentMethod(1);
        paid.setStatus(1);
        paid.setTradeNo("2026ALI003");

        when(orderMapper.selectByOrderNo("PT22")).thenReturn(order);
        when(paymentMapper.selectByOrderId(22L)).thenReturn(paid);

        assertEquals(AlipayPayResult.DUPLICATE,
                orderService.confirmAlipayPayment("PT22", "2026ALI003", new BigDecimal("66")));
        // 同一笔交易的重复通知：不退款、不记异常
        verify(alipayGateway, never()).refund(any(), any(), any());
        verify(anomalyMapper, never()).insert(any(PaymentAnomaly.class));
    }

    @Test
    void syncAlipayPayment_whenTradeSuccess_confirmsOrder() throws Exception {
        // 回调丢了：查单发现 TRADE_SUCCESS 后必须走和回调相同的入账路径
        AlipayTradeQueryResponse resp = mock(AlipayTradeQueryResponse.class);
        when(resp.isSuccess()).thenReturn(true);
        when(resp.getTradeStatus()).thenReturn("TRADE_SUCCESS");
        when(resp.getTradeNo()).thenReturn("2026ALI004");
        when(resp.getTotalAmount()).thenReturn("88.00");

        Order order = new Order();
        order.setId(30L);
        order.setUserId(12L);
        order.setOrderNo("PT30");
        order.setStatus(0);
        order.setTotalAmount(new BigDecimal("88"));

        when(alipayGateway.query("PT30")).thenReturn(resp);
        when(orderMapper.selectByOrderNo("PT30")).thenReturn(order);
        when(paymentMapper.selectByOrderId(30L)).thenReturn(null);
        when(orderMapper.payIfUnpaid(anyLong(), any(Date.class))).thenReturn(1);

        assertTrue(orderService.syncAlipayPayment("PT30"));
        verify(paymentMapper).insert(any(Payment.class));
        verify(orderMapper).payIfUnpaid(anyLong(), any(Date.class));
    }

    @Test
    void syncAlipayPayment_whenStillWaiting_doesNothing() throws Exception {
        AlipayTradeQueryResponse resp = mock(AlipayTradeQueryResponse.class);
        when(resp.isSuccess()).thenReturn(true);
        when(resp.getTradeStatus()).thenReturn("WAIT_BUYER_PAY");

        when(alipayGateway.query("PT31")).thenReturn(resp);
        assertEquals(false, orderService.syncAlipayPayment("PT31"));
        verify(orderMapper, never()).payIfUnpaid(anyLong(), any(Date.class));
        verify(paymentMapper, never()).insert(any(Payment.class));
    }

    @Test
    void reconcilePendingAlipayOrders_scansAndSkipsWhenNotConfigured() throws Exception {
        when(alipayProperties.isReady()).thenReturn(false);
        assertEquals(0, orderService.reconcilePendingAlipayOrders());
        verify(paymentMapper, never()).selectPendingAlipay(any(Date.class), anyInt());

        when(alipayProperties.isReady()).thenReturn(true);
        Payment p1 = new Payment(); p1.setOrderNo("PT32");
        Payment p2 = new Payment(); p2.setOrderNo("PT33");
        when(paymentMapper.selectPendingAlipay(any(Date.class), anyInt()))
                .thenReturn(java.util.Arrays.asList(p1, p2));

        AlipayTradeQueryResponse ok = mock(AlipayTradeQueryResponse.class);
        when(ok.isSuccess()).thenReturn(true);
        when(ok.getTradeStatus()).thenReturn("TRADE_SUCCESS");
        when(ok.getTradeNo()).thenReturn("2026ALI005");
        when(ok.getTotalAmount()).thenReturn("10.00");
        AlipayTradeQueryResponse waiting = mock(AlipayTradeQueryResponse.class);
        when(waiting.isSuccess()).thenReturn(true);
        when(waiting.getTradeStatus()).thenReturn("WAIT_BUYER_PAY");

        when(alipayGateway.query("PT32")).thenReturn(ok);
        when(alipayGateway.query("PT33")).thenReturn(waiting);
        Order order = new Order();
        order.setId(32L); order.setUserId(12L); order.setOrderNo("PT32");
        order.setStatus(0); order.setTotalAmount(new BigDecimal("10"));
        when(orderMapper.selectByOrderNo("PT32")).thenReturn(order);
        when(paymentMapper.selectByOrderId(32L)).thenReturn(null);
        when(orderMapper.payIfUnpaid(anyLong(), any(Date.class))).thenReturn(1);

        assertEquals(1, orderService.reconcilePendingAlipayOrders());
        verify(alipayGateway).query("PT32");
        verify(alipayGateway).query("PT33");
    }

    // ---- 定时消息链路（docs/TODO.md 第 7 项） ----

    @Test
    void createOrder_schedulesTimeoutCancelMessage() {
        org.springframework.test.util.ReflectionTestUtils.setField(orderService, "payTimeoutMinutes", 30);
        Product product = product(1L, "狗粮", "100", 50, 2L);
        OrderItem item = new OrderItem();
        item.setProductId(1L);
        item.setQuantity(1);
        Order order = new Order();
        order.setUserId(12L);
        order.setOrderItems(Collections.singletonList(item));

        when(productMapper.selectById(1L)).thenReturn(product);
        when(productMapper.updateStock(anyLong(), anyInt())).thenReturn(1);
        org.mockito.Mockito.doAnswer(inv -> {
            ((Order) inv.getArgument(0)).setId(88L);   // 模拟 useGeneratedKeys 回填主键
            return 1;
        }).when(orderMapper).insert(any(Order.class));

        orderService.createOrder(order);

        ArgumentCaptor<com.petmall.task.TaskEvent> ev = ArgumentCaptor.forClass(com.petmall.task.TaskEvent.class);
        verify(taskProducer).send(ev.capture(), eq(1800L));   // 30 分钟 = 1800 秒
        assertEquals("ORDER_TIMEOUT_CANCEL", ev.getValue().getType());
        assertEquals(88L, ev.getValue().getBizId());
    }

    @Test
    void prepareAlipayPayment_startsReconcileChain() {
        when(paymentMapper.selectByOrderId(32L)).thenReturn(null);
        org.mockito.Mockito.doAnswer(inv -> {
            ((Payment) inv.getArgument(0)).setId(55L);
            return 1;
        }).when(paymentMapper).insert(any(Payment.class));

        Order order = new Order();
        order.setId(32L);
        order.setOrderNo("PT32");
        order.setTotalAmount(new BigDecimal("10.00"));
        orderService.prepareAlipayPayment(order);

        ArgumentCaptor<com.petmall.task.TaskEvent> ev = ArgumentCaptor.forClass(com.petmall.task.TaskEvent.class);
        verify(taskProducer).send(ev.capture(), eq(30L));
        assertEquals("ORDER_RECONCILE", ev.getValue().getType());
        assertEquals(55L, ev.getValue().getBizId());
        assertEquals(0, ev.getValue().getStep());
    }

    @Test
    void cancelTimeoutOrder_cancelsUnpaidAndRestoresStock() {
        when(orderMapper.cancelIfUnpaid(9L)).thenReturn(1);
        OrderItem item = new OrderItem();
        item.setProductId(1L);
        item.setQuantity(2);
        when(orderItemMapper.selectByOrderId(9L)).thenReturn(Collections.singletonList(item));
        when(productMapper.updateStock(anyLong(), anyInt())).thenReturn(1);
        when(paymentMapper.selectByOrderId(9L)).thenReturn(null);

        assertTrue(orderService.cancelTimeoutOrder(9L));
        verify(productMapper).updateStock(1L, 2);
        verify(notifyService).publish(com.petmall.notify.NotifyType.ORDER_TIMEOUT_CANCELLED, "order", 9L);
        verify(cacheListHelper).invalidateAfterCommit("order");
    }

    @Test
    void cancelTimeoutOrder_alreadyPaidOrCancelled_noop() {
        when(orderMapper.cancelIfUnpaid(9L)).thenReturn(0);   // 条件更新没抢到：已支付或已取消

        assertFalse(orderService.cancelTimeoutOrder(9L));
        verify(orderItemMapper, never()).selectByOrderId(anyLong());
        verify(notifyService, never()).publish(any(), anyString(), anyLong());
    }

    @Test
    void reconcileAlipayOrder_stillPending_schedulesNextBackoff() throws Exception {
        when(alipayProperties.isReady()).thenReturn(true);
        Payment p = new Payment();
        p.setId(5L);
        p.setOrderId(40L);
        p.setOrderNo("PT40");
        p.setStatus(0);
        when(paymentMapper.selectById(5L)).thenReturn(p);
        when(alipayGateway.query("PT40")).thenThrow(new RuntimeException("network down"));
        Order order = new Order();
        order.setId(40L);
        order.setStatus(0);
        when(orderMapper.selectById(40L)).thenReturn(order);

        orderService.reconcileAlipayOrder(5L, 0);

        ArgumentCaptor<com.petmall.task.TaskEvent> ev = ArgumentCaptor.forClass(com.petmall.task.TaskEvent.class);
        verify(taskProducer).send(ev.capture(), eq(60L));   // 第 2 跳：1 分钟
        assertEquals("ORDER_RECONCILE", ev.getValue().getType());
        assertEquals(1, ev.getValue().getStep());
    }

    @Test
    void reconcileAlipayOrder_paymentAlreadyPaid_stopsChain() throws Exception {
        when(alipayProperties.isReady()).thenReturn(true);
        Payment p = new Payment();
        p.setId(5L);
        p.setStatus(1);   // 回调已入账
        when(paymentMapper.selectById(5L)).thenReturn(p);

        orderService.reconcileAlipayOrder(5L, 0);

        verify(alipayGateway, never()).query(anyString());
        verify(taskProducer, never()).send(any(), anyLong());
    }

    @Test
    void reconcileAlipayOrder_lastStep_noMoreMessages() throws Exception {
        when(alipayProperties.isReady()).thenReturn(true);
        Payment p = new Payment();
        p.setId(5L);
        p.setOrderId(40L);
        p.setOrderNo("PT40");
        p.setStatus(0);
        when(paymentMapper.selectById(5L)).thenReturn(p);
        when(alipayGateway.query("PT40")).thenThrow(new RuntimeException("network down"));
        Order order = new Order();
        order.setId(40L);
        order.setStatus(0);
        when(orderMapper.selectById(40L)).thenReturn(order);

        orderService.reconcileAlipayOrder(5L, com.petmall.task.ReconcileBackoff.length() - 1);

        // 退避链跑完不再自投，交给 10 分钟一次的扫表兜底
        verify(taskProducer, never()).send(any(), anyLong());
    }
}
