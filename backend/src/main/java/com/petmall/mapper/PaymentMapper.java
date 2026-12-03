package com.petmall.mapper;

import com.petmall.entity.Payment;
import org.apache.ibatis.annotations.Param;
import java.util.Date;
import java.util.List;

public interface PaymentMapper {
    Payment selectById(Long id);
    Payment selectByOrderId(Long orderId);
    Payment selectByPaymentNo(String paymentNo);
    /** 近一段时间内仍待支付的支付宝记录（定时查单兜底用）。 */
    List<Payment> selectPendingAlipay(@Param("since") Date since, @Param("limit") int limit);
    int insert(Payment payment);
    int update(Payment payment);
}



