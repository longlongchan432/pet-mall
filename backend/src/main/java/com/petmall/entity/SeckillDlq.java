package com.petmall.entity;

import lombok.Data;
import java.util.Date;

/** 秒杀 DLQ：消费最终失败的消息，等人工处理。 */
@Data
public class SeckillDlq {
    private Long id;
    private Long activityId;
    private Long userId;
    private String messageId;
    private String reason;
    private Integer retryCount;
    private Integer status;      // 0待处理 1已处理 2已重试成功
    private Date createTime;
    private Date handleTime;
}
