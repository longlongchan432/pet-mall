package com.petmall.service.impl;

import com.petmall.entity.PetProfile;
import com.petmall.mapper.PetProfileMapper;
import com.petmall.service.PetProfileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

/**
 * 宠物档案。
 *
 * <p>同品种多只（两只金毛、三只布偶）靠 name 区分，因此这里额外保证三条规则：
 * <ol>
 *   <li>同一用户下名字唯一（DB 有 uk_user_name 兜底）；</li>
 *   <li>任何时候最多一只主宠物；</li>
 *   <li>有档案时至少一只主宠物（首只自动为主，删除后自动补位）。</li>
 * </ol>
 */
@Service
public class PetProfileServiceImpl implements PetProfileService {
    @Autowired
    private PetProfileMapper petProfileMapper;

    @Override
    public List<PetProfile> getPetProfiles(Long userId) {
        return petProfileMapper.selectByUserId(userId);
    }

    @Override
    @Transactional
    public boolean addPetProfile(PetProfile profile) {
        normalizeName(profile);
        fixPrimary(profile, null);
        profile.setCreateTime(new Date());
        profile.setUpdateTime(new Date());
        return petProfileMapper.insert(profile) > 0;
    }

    @Override
    @Transactional
    public boolean updatePetProfile(PetProfile profile) {
        normalizeName(profile);
        fixPrimary(profile, profile.getId());
        profile.setUpdateTime(new Date());
        return petProfileMapper.update(profile) > 0;
    }

    @Override
    @Transactional
    public boolean deletePetProfile(Long id) {
        PetProfile target = petProfileMapper.selectById(id);
        if (target == null) {
            return false;
        }
        if (petProfileMapper.delete(id) == 0) {
            return false;
        }
        // 删掉的可能是主宠物，剩下的没人当主 → 把最早的一只补上
        List<PetProfile> rest = petProfileMapper.selectByUserId(target.getUserId());
        boolean hasPrimary = rest.stream().anyMatch(p -> Integer.valueOf(1).equals(p.getIsPrimary()));
        if (!rest.isEmpty() && !hasPrimary) {
            petProfileMapper.promoteOldest(target.getUserId());
        }
        return true;
    }

    /** 名字去掉首尾空格；空串按“未填”处理（老数据/AI 没问到名字时仍然是 NULL） */
    private void normalizeName(PetProfile profile) {
        String name = profile.getName();
        if (name != null) {
            name = name.trim();
            profile.setName(name.isEmpty() ? null : name);
        }
    }

    /**
     * 主宠物归一化：
     * 本次设为主 → 先把其他档案置 0；本次没设为主但当前一只主宠物都没有 → 让最早的那只当主。
     */
    private void fixPrimary(PetProfile profile, Long selfId) {
        List<PetProfile> others = petProfileMapper.selectByUserId(profile.getUserId()).stream()
                .filter(p -> selfId == null || !selfId.equals(p.getId()))
                .collect(java.util.stream.Collectors.toList());
        // 第一只宠物直接设为主，否则 AI 推荐时不知道优先用哪只
        if (others.isEmpty()) {
            profile.setIsPrimary(1);
            return;
        }
        boolean settingPrimary = Integer.valueOf(1).equals(profile.getIsPrimary());
        if (settingPrimary) {
            petProfileMapper.clearPrimary(profile.getUserId());
            return;
        }
        boolean hasPrimary = others.stream().anyMatch(p -> Integer.valueOf(1).equals(p.getIsPrimary()));
        if (!hasPrimary) {
            petProfileMapper.promoteOldest(profile.getUserId());
        }
    }
}
