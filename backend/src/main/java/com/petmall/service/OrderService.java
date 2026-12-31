package com.petmall.service;

import com.petmall.entity.Order;
import com.petmall.pay.AlipayPayResult;
import java.math.BigDecimal;
import java.util.List;

public interface OrderService {
    Order createOrder(Order order);
    Order getOrderById(Long id);
    Order getOrderByOrderNo(String orderNo);
    List<Order> getUserOrders(Long userId);

    /** 用户端订单分页（SQL分页 + Redis缓存）。 */
    java.util.Map<String, Object> getUserOrderPage(Long userId, Integer status, int pageNum, int pageSize);
    List<Order> getMerchantOrders(Long merchantId);
    List<Order> getAllOrders(Integer status);

    /** 分页订单：merchantId=null 管理端全平台，否则商家端（SQL分页 + Redis缓存）。 */
    java.util.Map<String, Object> getOrderPage(Integer status, Long merchantId, int pageNum, int pageSize);
    boolean payOrder(Long orderId, Integer paymentMethod, String password, Long couponUserId);
    boolean shipOrder(Long orderId, String logisticsNo, String logisticsCompany);
    boolean receiveOrder(Long orderId);
    boolean cancelOrder(Long orderId);
    boolean refundOrder(Long orderId);
    boolean processRefund(Long orderId, boolean agree);

    /** 支付宝预下单：落一条待支付记录（幂等，同一订单只建一条） */
    void prepareAlipayPayment(Order order);

    /** 支付宝回调/查单确认支付：校验金额、幂等更新；订单不该收款时落异常流水并原路退回 */
    AlipayPayResult confirmAlipayPayment(String orderNo, String tradeNo, BigDecimal amount);

    /** 主动向支付宝查一单并同步状态；查不到/未支付静默跳过，返回是否确认入账。 */
    boolean syncAlipayPayment(String orderNo);

    /**
     * 取消一笔超时未支付订单（回补库存、关支付宝单、通知买家），条件更新幂等。
     * 由延时消息消费端和降频扫表兜底共用；返回是否真正取消了这笔单。
     */
    boolean cancelTimeoutOrder(Long orderId);

    /** 支付宝订单查单补偿链：查这笔支付单，仍未支付则投下一条退避消息（step=第几次，0 起）。 */
    void reconcileAlipayOrder(Long paymentId, int step);
}



