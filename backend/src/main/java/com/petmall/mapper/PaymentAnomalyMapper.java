package com.petmall.mapper;

import com.petmall.entity.PaymentAnomaly;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface PaymentAnomalyMapper {
    int insert(PaymentAnomaly anomaly);

    /** 待人工处理的流水（handled=0），后台对账用 */
    List<PaymentAnomaly> selectPending();

    /** 站内信消费端回源用：按 id 取一条异常流水生成文案 */
    PaymentAnomaly selectById(Long id);

    int markHandled(@Param("id") Long id, @Param("remark") String remark);
}
