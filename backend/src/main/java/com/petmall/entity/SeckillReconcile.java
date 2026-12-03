package com.petmall.entity;

import lombok.Data;
import java.util.Date;

/** 秒杀对账差异记录。 */
@Data
public class SeckillReconcile {
    private Long id;
    private Long activityId;
    private Integer redisStock;
    private Integer dbOrders;
    private Integer dbStock;
    private Integer expectedStock;
    private Integer diff;
    private Integer status;      // 0待处理 1已修复 2已忽略
    private Date createTime;
}
