package com.petmall.mapper;

import com.petmall.entity.OrderItem;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface OrderItemMapper {
    List<OrderItem> selectByOrderId(Long orderId);
    List<OrderItem> selectByOrderNo(String orderNo);
    /** 批量取多个订单的商品项（分页列表用，避免 N+1） */
    List<OrderItem> selectByOrderIds(@Param("orderIds") List<Long> orderIds);
    int insert(OrderItem orderItem);
    int insertBatch(List<OrderItem> orderItems);
}
