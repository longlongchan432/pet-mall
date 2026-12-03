package com.petmall.mapper;

import com.petmall.entity.SeckillActivity;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface SeckillActivityMapper {
    SeckillActivity selectById(Long id);
    List<SeckillActivity> selectActive();
    int insert(SeckillActivity activity);
    int updateStatus(@Param("id") Long id, @Param("status") Integer status);
}
