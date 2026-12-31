package com.petmall.entity;

import lombok.Data;
import java.util.Date;

/** 物流运单（docs/trade/logistics-v1.md）。 */
@Data
public class LogisticsRecord {
    private Long id;
    private Long orderId;
    private String companyCode;
    private String companyName;
    private String trackingNo;
    private Integer status;          // 0在途 1已签收
    private Date estDelivery;
    private Date createdAt;
    private Date updatedAt;
}
