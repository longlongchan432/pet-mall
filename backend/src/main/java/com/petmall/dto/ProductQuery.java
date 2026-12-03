package com.petmall.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 商品查询条件。
 *
 * <p>{@code offset}/{@code size} 留空表示不分页，商家端与后台的旧调用照原样返回全量；
 * 公开列表与搜索会带上这两个字段。
 */
@Data
public class ProductQuery {
    private String name;
    private String keyword;        // 搜索词：匹配商品名 / 描述 / 分类名
    private Long categoryId;
    private Long merchantId;
    private Integer status;
    private BigDecimal minPrice;
    private BigDecimal maxPrice;
    private String sort;           // new(默认) | price_asc | price_desc | sales_desc
    private Integer offset;
    private Integer size;
}
