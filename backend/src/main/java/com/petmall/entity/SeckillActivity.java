package com.petmall.entity;

import lombok.Data;
import java.util.Date;

@Data
public class SeckillActivity {
    private Long id;
    private Long productId;
    private Integer stock;
    private Date startTime;
    private Date endTime;
    private Integer status;   // 0未开始 1进行中 2已结束
    private Date createTime;
}
