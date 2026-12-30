package com.petmall.service;

import com.petmall.entity.Coupon;
import com.petmall.entity.CouponUser;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public interface CouponService {
    List<Coupon> getAvailableCoupons();
    boolean addCoupon(Coupon coupon);
    List<Map<String, Object>> getMyCoupons(Long userId);
    boolean receiveCoupon(Long couponId, Long userId);
    // 计算券应付金额，券不可用返回原金额
    BigDecimal applyCoupon(BigDecimal amount, Long couponUserId, Long userId);
    // 支付成功后标记券已用
    void useCoupon(Long couponUserId, Long orderId);

    /**
     * 订单取消时退还该订单占用的券（回到未使用，可再次使用）。
     * 退款（商家同意退回钱）不退券——钱已经按券后价退给用户了。
     */
    void releaseCoupon(Long orderId);
}