package com.petmall.mapper;

import com.petmall.entity.CouponUser;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface CouponUserMapper {
    int insert(CouponUser couponUser);
    CouponUser selectById(Long id);
    List<CouponUser> selectByUserId(@Param("userId") Long userId);
    int markUsed(@Param("id") Long id, @Param("orderId") Long orderId);
    /**
     * 退还某订单占用的券：订单取消时调用，券回到"未使用"。
     * 幂等——订单没用券时更新 0 行，不会报错。
     */
    int releaseByOrderId(@Param("orderId") Long orderId);
    /**
     * 即将过期（before 之前到期）且还没用的券，供到期提醒定时任务扫描。
     * 返回 Map：couponUserId/userId/couponName/type/threshold/value/endTime。
     */
    List<java.util.Map<String, Object>> selectExpiringUnused(@Param("before") java.util.Date before,
                                                            @Param("limit") int limit);
    // 查某用户是否已领过某券（防重复领取）
    CouponUser selectByUserAndCoupon(@Param("userId") Long userId, @Param("couponId") Long couponId);
}