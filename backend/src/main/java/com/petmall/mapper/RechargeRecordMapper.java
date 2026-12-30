package com.petmall.mapper;

import com.petmall.entity.RechargeRecord;
import org.apache.ibatis.annotations.Param;
import java.util.List;

public interface RechargeRecordMapper {
    int insert(RechargeRecord record);
    List<RechargeRecord> selectByUserId(@Param("userId") Long userId);

    // 新增方法（匹配XML中的id）
    List<RechargeRecord> selectByPage(
            @Param("userId") Long userId,
            @Param("status") Integer status,
            @Param("offset") Integer offset,
            @Param("pageSize") Integer pageSize
    );

    Integer count(@Param("userId") Long userId, @Param("status") Integer status);

    RechargeRecord selectById(Long id);

    int updateAuditStatus(
            @Param("id") Long id,
            @Param("status") Integer status
    );

    /** 按充值单号查（回调/查单用）。 */
    RechargeRecord selectByRechargeNo(@Param("rechargeNo") String rechargeNo);

    /**
     * 条件确认到账：仅 status=0 时更新为已到账 + 流水字段。
     * 返回受影响行数；0 表示已被其它线程/回调处理（幂等）。
     */
    int confirmPaid(@Param("rechargeNo") String rechargeNo,
                    @Param("tradeNo") String tradeNo,
                    @Param("status") Integer status);

    /** 标记异常（金额不符等，已退款）。 */
    int markAbnormal(@Param("rechargeNo") String rechargeNo, @Param("tradeNo") String tradeNo);

    /** 待支付的支付宝充值单（定时查单补偿用）。 */
    List<RechargeRecord> selectPendingAlipay(@Param("since") java.util.Date since, @Param("limit") int limit);

    /** 站内信补漏：最近到账的充值单（正常链路丢消息时兜底重放） */
    List<RechargeRecord> selectPaidSince(@Param("since") java.util.Date since, @Param("limit") int limit);
}
