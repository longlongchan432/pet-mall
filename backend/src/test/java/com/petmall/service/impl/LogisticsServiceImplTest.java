package com.petmall.service.impl;

import com.petmall.entity.LogisticsRecord;
import com.petmall.entity.LogisticsTrace;
import com.petmall.mapper.LogisticsMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 模拟物流系统单测（docs/logistics-v1.md）。 */
class LogisticsServiceImplTest {
    @Mock private LogisticsMapper mapper;
    @InjectMocks private LogisticsServiceImpl service;

    @BeforeEach
    void setUp() { MockitoAnnotations.openMocks(this); }

    @Test
    void validateTrackingNo_byCompany() {
        assertNull(service.validateTrackingNo("SF", "123456789012"), "顺丰12位应合法");
        assertNull(service.validateTrackingNo("EMS", "AB123456789CN"), "EMS格式应合法");
        assertNotNull(service.validateTrackingNo("SF", "abc"), "顺丰字母单号应拒绝");
        assertNotNull(service.validateTrackingNo("EMS", "123456789012"), "EMS纯数字应拒绝");
        assertNotNull(service.validateTrackingNo("UNKNOWN", "123456789012"), "未知公司应拒绝");
    }

    @Test
    void createRecord_generatesFiveTraces() {
        when(mapper.selectByOrderId(1L)).thenReturn(null);
        service.createRecord(1L, "SF", "123456789012");
        verify(mapper).insertRecord(any(LogisticsRecord.class));
        verify(mapper, times(5)).insertTrace(any(LogisticsTrace.class));
    }

    @Test
    void createRecord_isIdempotent() {
        when(mapper.selectByOrderId(1L)).thenReturn(new LogisticsRecord());
        service.createRecord(1L, "SF", "123456789012");
        verify(mapper, never()).insertRecord(any());
    }

    @Test
    void legacyOrder_noRecord_returnsEmpty() {
        when(mapper.selectByOrderId(1L)).thenReturn(null);
        List<Map<String, Object>> traces = service.getTraces(1L);
        assertTrue(traces.isEmpty(), "老订单无运单应返回空列表");
    }

    @Test
    void signOnReceive_marksFinal() {
        LogisticsRecord rec = new LogisticsRecord();
        rec.setId(10L); rec.setOrderId(1L); rec.setTrackingNo("123456789012"); rec.setStatus(0);
        when(mapper.selectByOrderId(1L)).thenReturn(rec);
        service.signOnReceive(1L);
        verify(mapper).signFinalTrace(eq(10L), any(Date.class));
        verify(mapper).signRecord(1L);
    }

    @Test
    void duplicateTrackingNo_isRejected() {
        when(mapper.selectByOrderId(1L)).thenReturn(null);
        when(mapper.countByTrackingNo("123456789012")).thenReturn(1);
        try {
            service.createRecord(1L, "ZTO", "123456789012");
            fail("重复单号应抛异常");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("已被其它订单使用"));
        }
        verify(mapper, never()).insertRecord(any());
    }

    @Test
    void generateTrackingNo_matchesCompanyRule() {
        when(mapper.countByTrackingNo(anyString())).thenReturn(0);
        String sf = service.generateTrackingNo("SF");
        assertTrue(sf.matches("\\d{12,15}|SF\\d{10,15}"), "顺丰单号格式: " + sf);
        String ems = service.generateTrackingNo("EMS");
        assertTrue(ems.matches("[A-Z]{2}\\d{9}CN"), "EMS单号格式: " + ems);
        String post = service.generateTrackingNo("POST");
        assertTrue(post.matches("\\d{13}"), "邮政单号格式: " + post);
    }

    @Test
    void generateTrackingNo_avoidsUsed() {
        // 第一次生成撞库，第二次可用
        when(mapper.countByTrackingNo(anyString())).thenReturn(1, 0);
        String no = service.generateTrackingNo("ZTO");
        assertTrue(no.matches("\\d{12,15}"));
        verify(mapper, times(2)).countByTrackingNo(anyString());
    }

    @Test
    void companies_containsSeven() {
        assertEquals(7, service.companies().size(), "应有7家物流公司");
    }
}
