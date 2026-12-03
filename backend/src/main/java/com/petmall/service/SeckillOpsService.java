package com.petmall.service;

import com.petmall.entity.SeckillDlq;
import com.petmall.entity.SeckillReconcile;

import java.util.List;
import java.util.Map;

/** P3 运营：对账、DLQ 管理、监控。 */
public interface SeckillOpsService {
    /** 对账任务：扫描进行中的活动，对比 Redis 名额与 DB 订单/库存，差异落表。 */
    int reconcile();

    /** DLQ 列表（status=null 查全部）。 */
    List<SeckillDlq> listDlq(Integer status);

    /** 标记 DLQ 已处理。 */
    boolean handleDlq(Long id, Integer status);

    /** 对账差异列表。 */
    List<SeckillReconcile> listReconcile(Integer status);

    /** 标记对账记录（已修复/已忽略）。 */
    boolean handleReconcile(Long id, Integer status);

    /** 监控快照：队列长度、待处理 DLQ/对账数、消费组状态。 */
    Map<String, Object> monitor();
}
