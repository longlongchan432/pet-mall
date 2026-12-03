package com.petmall.entity;

import lombok.Data;
import java.math.BigDecimal;
import java.util.Date;

@Data
public class SeckillActivity {
    private Long id;
    private Long productId;
    private Integer stock;
    private BigDecimal seckillPrice;  // 秒杀价（NULL 表示按商品原价，兼容已有活动）
    private Date startTime;
    private Date endTime;
    private Integer status;   // 0未开始 1进行中 2已结束
    private Date createTime;

    /** 首页轮播用：JOIN product 带出的展示字段（非表字段） */
    private String productName;
    private String productImage;
    private BigDecimal productPrice;
}
