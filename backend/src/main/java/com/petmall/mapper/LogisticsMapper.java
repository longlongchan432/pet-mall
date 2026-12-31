package com.petmall.mapper;

import com.petmall.entity.LogisticsRecord;
import com.petmall.entity.LogisticsTrace;
import org.apache.ibatis.annotations.Param;

import java.util.Date;
import java.util.List;

/** 物流运单与轨迹（docs/trade/logistics-v1.md）。 */
public interface LogisticsMapper {
    int insertRecord(LogisticsRecord record);
    LogisticsRecord selectByOrderId(@Param("orderId") Long orderId);
    /** 单号是否已被其它运单占用（uk_tracking_no 唯一约束的友好校验）。 */
    int countByTrackingNo(@Param("trackingNo") String trackingNo);
    int signRecord(@Param("orderId") Long orderId);

    int insertTrace(LogisticsTrace trace);
    /** 查轨迹：按 seq 升序。 */
    List<LogisticsTrace> selectTraces(@Param("recordId") Long recordId);
    /** 把 node_time<=now 且待发生的节点推进为已发生，返回影响行数。 */
    int advanceTraces(@Param("now") Date now);
    /** 定时消息单节点推进：仅该节点仍待发生时置为已发生，返回影响行数（0=重复消息/已被兜底推进）。 */
    int advanceTrace(@Param("recordId") Long recordId, @Param("seq") int seq, @Param("now") Date now);
    /** 即将在本次推进中"最后一跳（签收）"落地的订单 id：用于发「已签收」站内信。 */
    List<Long> selectArrivingOrderIds(@Param("now") Date now);
    /** 用户确认收货时立即签收最后一个节点。 */
    int signFinalTrace(@Param("recordId") Long recordId, @Param("now") Date now);
}
