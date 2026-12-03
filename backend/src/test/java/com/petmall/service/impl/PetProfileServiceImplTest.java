package com.petmall.service.impl;

import com.petmall.entity.PetProfile;
import com.petmall.mapper.PetProfileMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 宠物档案的主宠物规则与名字归一化。
 *
 * <p>同品种多只靠名字区分，主宠物必须「恰好一只」，否则 AI 推荐时不知道优先按哪只算。
 */
@ExtendWith(MockitoExtension.class)
class PetProfileServiceImplTest {

    @Mock
    private PetProfileMapper petProfileMapper;

    @InjectMocks
    private PetProfileServiceImpl petProfileService;

    private PetProfile firstPet;
    private PetProfile newPet;

    @BeforeEach
    void setUp() {
        firstPet = new PetProfile();
        firstPet.setId(1L);
        firstPet.setUserId(7L);
        firstPet.setName("豆豆");
        firstPet.setPetType("dog");
        firstPet.setIsPrimary(1);

        newPet = new PetProfile();
        newPet.setUserId(7L);
        newPet.setPetType("dog");
    }

    private PetProfile capturedInsert() {
        ArgumentCaptor<PetProfile> captor = ArgumentCaptor.forClass(PetProfile.class);
        verify(petProfileMapper).insert(captor.capture());
        return captor.getValue();
    }

    @Test
    void addFirstPet_becomesPrimaryAutomatically() {
        when(petProfileMapper.selectByUserId(7L)).thenReturn(Collections.emptyList());
        when(petProfileMapper.insert(any(PetProfile.class))).thenReturn(1);

        newPet.setName("球球");
        assertTrue(petProfileService.addPetProfile(newPet));
        // 第一只没得选，必须当主宠物，否则 AI 不知道优先按谁推荐
        assertEquals(Integer.valueOf(1), capturedInsert().getIsPrimary());
    }

    @Test
    void addSecondPetAsPrimary_clearsPreviousPrimary() {
        when(petProfileMapper.selectByUserId(7L)).thenReturn(Collections.singletonList(firstPet));
        when(petProfileMapper.insert(any(PetProfile.class))).thenReturn(1);

        newPet.setName("球球");
        newPet.setIsPrimary(1);
        assertTrue(petProfileService.addPetProfile(newPet));
        // 先把旧的置 0，保证不会出现两只“主宠物”
        verify(petProfileMapper).clearPrimary(7L);
        assertEquals(Integer.valueOf(1), capturedInsert().getIsPrimary());
    }

    @Test
    void addSecondPetWithoutPrimary_keepsExistingPrimary() {
        when(petProfileMapper.selectByUserId(7L)).thenReturn(Collections.singletonList(firstPet));
        when(petProfileMapper.insert(any(PetProfile.class))).thenReturn(1);

        newPet.setName("球球");
        newPet.setIsPrimary(0);
        assertTrue(petProfileService.addPetProfile(newPet));
        verify(petProfileMapper, never()).clearPrimary(anyLong());
        verify(petProfileMapper, never()).promoteOldest(anyLong());
        assertEquals(Integer.valueOf(0), capturedInsert().getIsPrimary());
    }

    @Test
    void addPetWhenNoPrimaryExists_promotesOldest() {
        PetProfile orphan = new PetProfile();
        orphan.setId(2L);
        orphan.setUserId(7L);
        orphan.setName("球球");
        orphan.setIsPrimary(0);

        when(petProfileMapper.selectByUserId(7L)).thenReturn(Collections.singletonList(orphan));
        when(petProfileMapper.insert(any(PetProfile.class))).thenReturn(1);

        newPet.setName("毛毛");
        newPet.setIsPrimary(0);
        assertTrue(petProfileService.addPetProfile(newPet));
        // 已有档案却没人当主宠物：补一只，而不是让所有档案都是 0
        verify(petProfileMapper).promoteOldest(7L);
    }

    @Test
    void deletePrimaryPet_promotesRemainingOne() {
        when(petProfileMapper.selectById(1L)).thenReturn(firstPet);
        when(petProfileMapper.delete(1L)).thenReturn(1);

        PetProfile rest = new PetProfile();
        rest.setId(2L);
        rest.setUserId(7L);
        rest.setName("球球");
        rest.setIsPrimary(0);
        when(petProfileMapper.selectByUserId(7L)).thenReturn(Collections.singletonList(rest));

        assertTrue(petProfileService.deletePetProfile(1L));
        verify(petProfileMapper).promoteOldest(7L);
    }

    @Test
    void deleteLastPet_doesNotPromoteAnything() {
        when(petProfileMapper.selectById(1L)).thenReturn(firstPet);
        when(petProfileMapper.delete(1L)).thenReturn(1);
        when(petProfileMapper.selectByUserId(7L)).thenReturn(Collections.emptyList());

        assertTrue(petProfileService.deletePetProfile(1L));
        verify(petProfileMapper, never()).promoteOldest(anyLong());
    }

    @Test
    void blankNameIsStoredAsNull() {
        when(petProfileMapper.selectByUserId(7L)).thenReturn(Collections.emptyList());
        when(petProfileMapper.insert(any(PetProfile.class))).thenReturn(1);

        newPet.setName("   ");
        assertTrue(petProfileService.addPetProfile(newPet));
        // 空名字按“未填”存 NULL：DB 的唯一索引允许多个 NULL，不会互相冲突
        assertNull(capturedInsert().getName());
    }

    @Test
    void nameIsTrimmed() {
        when(petProfileMapper.selectByUserId(7L)).thenReturn(Arrays.asList(firstPet));
        when(petProfileMapper.insert(any(PetProfile.class))).thenReturn(1);

        newPet.setName("  球球  ");
        assertTrue(petProfileService.addPetProfile(newPet));
        assertEquals("球球", capturedInsert().getName());
    }
}
