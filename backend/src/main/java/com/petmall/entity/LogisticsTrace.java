package com.petmall.entity;

import lombok.Data;
import java.util.Date;

/** 物流轨迹节点（docs/trade/logistics-v1.md）。status=0待发生 1已发生。 */
@Data
public class LogisticsTrace {
    private Long id;
    private Long recordId;
    private Integer seq;
    private Date nodeTime;
    private String location;
    private String description;
    private Integer status;
}
