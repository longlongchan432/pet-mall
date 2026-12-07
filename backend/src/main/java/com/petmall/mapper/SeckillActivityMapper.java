package com.petmall.mapper;

import com.petmall.entity.SeckillActivity;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface SeckillActivityMapper {
    SeckillActivity selectById(Long id);
    List<SeckillActivity> selectActive();
    int insert(SeckillActivity activity);
    int updateStatus(@Param("id") Long id, @Param("status") Integer status);

    /** 编辑活动：只更新传入的字段（§15）。返回受影响行数。 */
    int updateSelective(SeckillActivity activity);
}
