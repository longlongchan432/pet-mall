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

/** 模拟物流系统单测（docs/trade/logistics-v1.md）。 */
class LogisticsServiceImplTest {
    @Mock private LogisticsMapper mapper;
    @Mock private com.petmall.service.NotifyService notifyService;
    @Mock private com.petmall.task.TaskProducer taskProducer;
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

    // ---- 定时消息节点推进链（docs/TODO.md 第 7 项） ----

    @Test
    void createRecord_schedulesFirstNodeMessage() {
        when(mapper.selectByOrderId(1L)).thenReturn(null);
        service.createRecord(1L, "SF", "123456789012");

        org.mockito.ArgumentCaptor<com.petmall.task.TaskEvent> ev =
                org.mockito.ArgumentCaptor.forClass(com.petmall.task.TaskEvent.class);
        verify(taskProducer).send(ev.capture(), eq(6 * 3600L));   // 第 1 跳在发货后 6 小时
        assertEquals("LOGISTICS_ADVANCE", ev.getValue().getType());
        assertEquals(1L, ev.getValue().getBizId());
        assertEquals(1, ev.getValue().getStep());
    }

    @Test
    void advanceNode_midNode_advancesAndSchedulesNext() {
        LogisticsRecord rec = new LogisticsRecord();
        rec.setId(10L); rec.setOrderId(1L); rec.setStatus(0);
        when(mapper.selectByOrderId(1L)).thenReturn(rec);
        when(mapper.advanceTrace(eq(10L), eq(1), any(Date.class))).thenReturn(1);

        service.advanceNode(1L, 1);

        // 下一跳（第 2 节点）延时 = 24h - 6h = 18h
        org.mockito.ArgumentCaptor<com.petmall.task.TaskEvent> ev =
                org.mockito.ArgumentCaptor.forClass(com.petmall.task.TaskEvent.class);
        verify(taskProducer).send(ev.capture(), eq(18 * 3600L));
        assertEquals(2, ev.getValue().getStep());
        verify(mapper, never()).signRecord(anyLong());
        verify(notifyService, never()).publish(any(), anyString(), anyLong());
    }

    @Test
    void advanceNode_finalNode_signsAndNotifies() {
        LogisticsRecord rec = new LogisticsRecord();
        rec.setId(10L); rec.setOrderId(1L); rec.setStatus(0);
        when(mapper.selectByOrderId(1L)).thenReturn(rec);
        when(mapper.advanceTrace(eq(10L), eq(4), any(Date.class))).thenReturn(1);

        service.advanceNode(1L, 4);

        verify(mapper).signRecord(1L);
        verify(notifyService).publish(com.petmall.notify.NotifyType.ORDER_SIGNED, "order", 1L);
        verify(taskProducer, never()).send(any(), anyLong());
    }

    @Test
    void advanceNode_duplicateMessage_stopsQuietly() {
        // 消息重投或扫表已推进过：条件更新 0 行 → 不重复签收、不重复发通知、不再投下一条
        LogisticsRecord rec = new LogisticsRecord();
        rec.setId(10L); rec.setOrderId(1L); rec.setStatus(0);
        when(mapper.selectByOrderId(1L)).thenReturn(rec);
        when(mapper.advanceTrace(eq(10L), eq(2), any(Date.class))).thenReturn(0);

        service.advanceNode(1L, 2);

        verify(mapper, never()).signRecord(anyLong());
        verify(notifyService, never()).publish(any(), anyString(), anyLong());
        verify(taskProducer, never()).send(any(), anyLong());
    }

    @Test
    void advanceNode_alreadySignedRecord_skips() {
        // 用户提前确认收货（signOnReceive）后，迟到的定时消息直接跳过
        LogisticsRecord rec = new LogisticsRecord();
        rec.setId(10L); rec.setOrderId(1L); rec.setStatus(1);
        when(mapper.selectByOrderId(1L)).thenReturn(rec);

        service.advanceNode(1L, 3);

        verify(mapper, never()).advanceTrace(anyLong(), anyInt(), any(Date.class));
        verify(notifyService, never()).publish(any(), anyString(), anyLong());
    }
}
