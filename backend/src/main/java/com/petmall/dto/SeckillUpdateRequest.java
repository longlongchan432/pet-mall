package com.petmall.dto;

import lombok.Data;
import java.math.BigDecimal;
import java.util.Date;

/** §15 秒杀活动编辑请求；字段为 null 表示不修改。 */
@Data
public class SeckillUpdateRequest {
    private Date startTime;
    private Date endTime;
    private BigDecimal seckillPrice;
    private Integer stock;
}
