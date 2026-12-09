package com.petmall.common;

import lombok.Data;

import java.util.List;

/** 统一分页返回结构：{@code { total, list }}。 */
@Data
public class PageResult<T> {
    private long total;
    private List<T> list;

    public PageResult() {}   // Jackson 反序列化缓存 JSON 需要

    public PageResult(long total, List<T> list) {
        this.total = total;
        this.list = list;
    }

    public static <T> PageResult<T> of(long total, List<T> list) {
        return new PageResult<>(total, list);
    }
}
