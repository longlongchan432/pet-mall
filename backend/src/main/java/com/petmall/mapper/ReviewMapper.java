package com.petmall.mapper;

import com.petmall.entity.Review;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface ReviewMapper {
    Review selectById(Long id);
    List<Review> selectByProductId(Long productId);

    /** 商品详情页分页查评价（只查审核通过），前端分页用。 */
    List<Review> selectApprovedByProductId(@Param("productId") Long productId,
                                           @Param("offset") Integer offset,
                                           @Param("pageSize") Integer pageSize);

    /** 已通过评价总数（商品详情页分页用）。 */
    int countApprovedByProductId(@Param("productId") Long productId);
    List<Review> selectByOrderId(Long orderId);
    List<Review> selectByUserId(Long userId);
    int insert(Review review);
    int update(Review review);
    int delete(Long id);

    /** 同一订单同一商品是否已评价（防重复提交） */
    int countByOrderAndProduct(@Param("orderId") Long orderId, @Param("productId") Long productId);

    /** 某商品的评分分布（只统计审核通过的评价） */
    List<java.util.Map<String, Object>> countByRating(@Param("productId") Long productId);

    // 新增管理员相关方法
    // 分页查评价（status：0待审核/1通过/2拒绝）。用 String 精确匹配，避免 varchar 与 int 的隐式转换
    List<Review> selectByPage(
            @Param("status") String status,
            @Param("productId") Long productId,
            @Param("offset") Integer offset,
            @Param("pageSize") Integer pageSize
    );
    // 统计评价总数
    Integer count(
            @Param("status") String status,
            @Param("productId") Long productId
    );
    // 更新评价状态
    int updateStatus(
            @Param("id") Long id,
            @Param("status") Integer status
    );

    /**
     * 站内信补漏候选：一段时间内新提交并已审核（通过/拒绝）的评价。
     * review 表没有 update_time，用 create_time 近似（审核通常紧跟提交），
     * 必须带时间窗——否则会把几周前的历史评价一次性补发，变成对老用户的骚扰。
     */
    List<Review> selectAuditedForRepair(@Param("since") java.util.Date since, @Param("limit") int limit);
}



