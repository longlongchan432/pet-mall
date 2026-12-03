package com.petmall.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.util.Date;

/**
 * 支付异常流水：钱收到了但订单不该收（被余额付过、已取消、金额不符）。
 *
 * <p>这类钱不能算营收，也不该让支付宝无限重试，所以统一落一条记录并尽量自动原路退回。
 */
@Data
public class PaymentAnomaly {
    private Long id;
    private String orderNo;
    private String tradeNo;
    private BigDecimal amount;
    private String reason;
    private Integer autoRefunded; // 0-未自动退款 1-已自动原路退回
    private Integer handled;      // 0-待人工处理 1-已处理
    private Date createTime;
    private Date handleTime;
    private String remark;
}
