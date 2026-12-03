package com.petmall.mapper;

import com.petmall.entity.PetProfile;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface PetProfileMapper {
    List<PetProfile> selectByUserId(Long userId);
    PetProfile selectById(Long id);
    int insert(PetProfile petProfile);
    int update(PetProfile petProfile);
    int delete(Long id);

    /** 清掉该用户的主宠物标记（保证最多一只主宠物） */
    int clearPrimary(@Param("userId") Long userId);

    /** 把最早创建的一只设为主宠物（删掉主宠物后补位） */
    int promoteOldest(@Param("userId") Long userId);
}
