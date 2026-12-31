package com.petmall.mapper;

import com.petmall.entity.Order;
import org.apache.ibatis.annotations.Param;
import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.Map;

public interface OrderMapper {
    Order selectById(Long id);
    Order selectByOrderNo(String orderNo);
    List<Order> selectByUserId(Long userId);

    /** 用户端订单分页（SQL LIMIT + COUNT）。 */
    List<Order> selectUserPage(@Param("userId") Long userId, @Param("status") Integer status,
                               @Param("offset") Integer offset, @Param("pageSize") Integer pageSize);
    int countUserPage(@Param("userId") Long userId, @Param("status") Integer status);
    /** 秒杀消费者幂等：该用户该活动是否已有订单（DuplicateKeyException 时查已有单号）。 */
    Order selectByUserAndActivity(@Param("userId") Long userId, @Param("activityId") Long activityId);
    /** P3 对账：活动已下单数。 */
    int countByActivity(@Param("activityId") Long activityId);
    List<Order> selectByMerchantId(Long merchantId);
    List<Order> selectAll(@Param("status") Integer status);
    /** 分页版：订单列表 SQL LIMIT（管理端按 status / 商家端按 merchantId）。 */
    List<Order> selectPage(@Param("status") Integer status, @Param("merchantId") Long merchantId,
                           @Param("offset") Integer offset, @Param("pageSize") Integer pageSize);
    int countPage(@Param("status") Integer status, @Param("merchantId") Long merchantId);
    int insert(Order order);
    int update(Order order);
    int updateStatus(@Param("id") Long id, @Param("status") Integer status);
    int updateLogistics(@Param("id") Long id, 
                       @Param("logisticsNo") String logisticsNo,
                       @Param("logisticsCompany") String logisticsCompany);
    long countOrders(@Param("merchantId") Long merchantId);
    BigDecimal sumSales(@Param("merchantId") Long merchantId);
    List<Map<String, Object>> dailySales(@Param("merchantId") Long merchantId, @Param("days") int days);

    // —— 状态机并发保护：条件更新，返回 0 表示状态已被别的请求改掉 ——
    int payIfUnpaid(@Param("id") Long id, @Param("payTime") Date payTime);
    int cancelIfUnpaid(@Param("id") Long id);
    /** 超时未支付的订单 id（供定时任务扫描）。 */
    List<Long> selectExpiredUnpaidIds(@Param("deadline") Date deadline);

    /**
     * 站内信补漏候选：最近一段时间内有状态变化的订单。
     * 按 update_time 扫，比"相信 MQ 一条不丢"务实（docs/trade/in-site-notification-v1.md §7.3）。
     */
    List<Order> selectRepairCandidates(@Param("since") Date since, @Param("limit") int limit);
}

