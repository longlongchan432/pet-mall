package com.petmall.service;

import java.util.List;
import java.util.Map;

/** 模拟物流系统（docs/trade/logistics-v1.md）。 */
public interface LogisticsService {
    /** 校验物流公司+单号格式，错误返回提示；合法返回 null。 */
    String validateTrackingNo(String companyCode, String trackingNo);

    /** 单号是否已被占用（在改订单状态之前调用，避免状态改了却建单失败）。 */
    boolean isTrackingNoUsed(String trackingNo);

    /** 按物流公司规则生成一个未被占用的测试运单号（系统保证唯一，避免用户手填撞库）。 */
    String generateTrackingNo(String companyCode);

    /** 发货：建运单 + 生成 5 条轨迹节点（status=0 待发生）。 */
    void createRecord(Long orderId, String companyCode, String trackingNo);

    /** 查轨迹（只读 DB，不再现算）。返回 [{time, description, status}]。 */
    List<Map<String, Object>> getTraces(Long orderId);

    /** 用户确认收货：末节点立即签收 + 运单 status=1。 */
    void signOnReceive(Long orderId);

    /** 定时任务：把 node_time<=now 的待发生节点推进为已发生，返回推进条数。 */
    int advanceTraces();

    /**
     * 延时消息驱动的单节点推进：把 orderId 运单的第 seq 个节点置为已发生，
     * 并投递下一个节点的定时消息；末节点则签收并发「已签收」通知。重复消息/已签收运单直接跳过。
     */
    void advanceNode(Long orderId, int seq);
}
