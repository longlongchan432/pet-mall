package com.petmall.mapper;

import com.petmall.entity.SeckillDlq;
import com.petmall.entity.SeckillReconcile;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** P3 运营：DLQ 死信 + 对账记录。 */
public interface SeckillOpsMapper {
    // DLQ
    int insertDlq(SeckillDlq dlq);
    List<SeckillDlq> selectDlq(@Param("status") Integer status);
    int markDlqHandled(@Param("id") Long id, @Param("status") Integer status);
    int incrementDlqRetry(@Param("messageId") String messageId);

    // 对账
    int insertReconcile(SeckillReconcile rec);
    List<SeckillReconcile> selectReconcile(@Param("status") Integer status);
    int markReconcile(@Param("id") Long id, @Param("status") Integer status);

    // 统计
    int countPendingDlq();
    int countPendingReconcile();
}
