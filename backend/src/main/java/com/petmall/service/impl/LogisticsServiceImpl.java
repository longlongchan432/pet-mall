package com.petmall.service.impl;

import com.petmall.entity.LogisticsRecord;
import com.petmall.entity.LogisticsTrace;
import com.petmall.mapper.LogisticsMapper;
import com.petmall.service.LogisticsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.*;

/** 模拟物流系统：结构真实（DB+状态机+时间推进），数据是测试环境模拟（docs/trade/logistics-v1.md）。 */
@Service
public class LogisticsServiceImpl implements LogisticsService {
    private static final Logger log = LoggerFactory.getLogger(LogisticsServiceImpl.class);

    /** 物流公司：code → 名称 + 单号正则。 */
    private static final Map<String, String[]> COMPANIES = new LinkedHashMap<>();
    static {
        COMPANIES.put("SF",   new String[]{"顺丰速运", "\\d{12,15}|SF\\d{10,15}"});
        COMPANIES.put("ZTO",  new String[]{"中通快递", "\\d{12,15}"});
        COMPANIES.put("YTO",  new String[]{"圆通速递", "\\d{12,15}"});
        COMPANIES.put("YD",   new String[]{"韵达快递", "\\d{12,15}"});
        COMPANIES.put("JD",   new String[]{"京东物流", "\\d{12,15}"});
        COMPANIES.put("EMS",  new String[]{"EMS", "[A-Z]{2}\\d{9}CN"});
        COMPANIES.put("POST", new String[]{"中国邮政", "\\d{13}"});
    }

    /** 节点偏移与描述（相对发货时间）。 */
    private static final long[] OFFSETS = {0L, 6L, 24L, 42L, 48L};
    private static final String[] STAGES = {"已揽收", "已发出", "已到达", "正在派送", "已签收"};

    @Autowired private LogisticsMapper mapper;
    @Autowired private com.petmall.service.NotifyService notifyService;
    /** 延时任务生产端（docs/TODO.md 第 7 项）：节点推进改逐节点定时消息，扫表降频兜底 */
    @Autowired private com.petmall.task.TaskProducer taskProducer;

    @Override
    public String validateTrackingNo(String companyCode, String trackingNo) {
        if (companyCode == null || !COMPANIES.containsKey(companyCode)) {
            return "请选择有效的物流公司";
        }
        if (trackingNo == null || !trackingNo.matches(COMPANIES.get(companyCode)[1])) {
            return "单号格式与所选物流公司不符（" + COMPANIES.get(companyCode)[0] + "）";
        }
        return null;
    }

    @Override
    public boolean isTrackingNoUsed(String trackingNo) {
        return trackingNo != null && mapper.countByTrackingNo(trackingNo) > 0;
    }

    @Override
    public String generateTrackingNo(String companyCode) {
        if (companyCode == null || !COMPANIES.containsKey(companyCode)) {
            throw new IllegalArgumentException("请选择有效的物流公司");
        }
        SecureRandom rnd = new SecureRandom();
        for (int attempt = 0; attempt < 5; attempt++) {
            String no;
            switch (companyCode) {
                case "EMS": {
                    StringBuilder sb = new StringBuilder();
                    sb.append((char) ('A' + rnd.nextInt(26))).append((char) ('A' + rnd.nextInt(26)));
                    for (int i = 0; i < 9; i++) sb.append(rnd.nextInt(10));
                    no = sb.append("CN").toString();
                    break;
                }
                case "POST": {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < 13; i++) sb.append(rnd.nextInt(10));
                    no = sb.toString();
                    break;
                }
                default: {
                    // 12~15 位数字：时间戳后 8 位 + 4~7 位随机，保证同一毫秒多次生成也不同
                    StringBuilder sb = new StringBuilder(String.format("%08d",
                            System.currentTimeMillis() % 100000000L));
                    int extra = 4 + rnd.nextInt(4);
                    for (int i = 0; i < extra; i++) sb.append(rnd.nextInt(10));
                    no = sb.toString();
                }
            }
            if (!isTrackingNoUsed(no)) return no;
        }
        throw new IllegalStateException("生成运单号失败（连续 5 次冲突），请稍后重试");
    }

    /** 供前端下拉：[[{code,name}]]。 */
    public List<Map<String, String>> companies() {
        List<Map<String, String>> out = new ArrayList<>();
        for (Map.Entry<String, String[]> e : COMPANIES.entrySet()) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("code", e.getKey()); m.put("name", e.getValue()[0]);
            out.add(m);
        }
        return out;
    }

    @Override
    @Transactional
    public void createRecord(Long orderId, String companyCode, String trackingNo) {
        if (mapper.selectByOrderId(orderId) != null) return;  // 幂等：一单一运单
        // 单号唯一约束的友好校验：重复时抛业务异常，不让 DB 抛 DuplicateKey 变成 500
        if (mapper.countByTrackingNo(trackingNo) > 0) {
            throw new IllegalArgumentException("该物流单号已被其它订单使用（" + trackingNo + "），请换一个");
        }

        String[] company = COMPANIES.get(companyCode);
        LogisticsRecord rec = new LogisticsRecord();
        rec.setOrderId(orderId);
        rec.setCompanyCode(companyCode);
        rec.setCompanyName(company[0]);
        rec.setTrackingNo(trackingNo);
        rec.setStatus(0);
        Date now = new Date();
        rec.setEstDelivery(new Date(now.getTime() + 3L * 24 * 3600_000));
        mapper.insertRecord(rec);

        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm");
        for (int i = 0; i < OFFSETS.length; i++) {
            LogisticsTrace t = new LogisticsTrace();
            t.setRecordId(rec.getId());
            t.setSeq(i);
            t.setNodeTime(new Date(now.getTime() + OFFSETS[i] * 3600_000));
            t.setLocation(location(i));
            t.setDescription(company[0] + "：" + STAGES[i] +
                    (i == 0 ? "，运单号 " + trackingNo : "") + "【模拟物流数据】");
            // 第 0 个节点（揽收）发货时即已发生
            t.setStatus(i == 0 ? 1 : 0);
            mapper.insertTrace(t);
        }
        // 节点推进改定时消息链（docs/TODO.md 第 7 项）：投第 1 跳，消费端推进后逐跳自投；
        // 消息断了由降频扫表（每小时）兜底，轨迹的 node_time 早已预置，扫表能原样补齐
        taskProducer.send(com.petmall.task.TaskEvent.of(
                        com.petmall.task.TaskType.LOGISTICS_ADVANCE, orderId, 1),
                OFFSETS[1] * 3600L);
        log.info("物流运单已创建 orderId={} company={} no={} 预计送达={}",
                 orderId, company[0], trackingNo, fmt.format(rec.getEstDelivery()));
    }

    private String location(int seq) {
        switch (seq) {
            case 0: return "发货地网点";
            case 1: return "发货地转运中心";
            case 2: return "目的地转运中心";
            case 3: return "目的地派送网点";
            default: return "收货地址";
        }
    }

    @Override
    public List<Map<String, Object>> getTraces(Long orderId) {
        LogisticsRecord rec = mapper.selectByOrderId(orderId);
        if (rec == null) return Collections.emptyList();  // 老订单无运单 → 空，不报错
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        List<Map<String, Object>> out = new ArrayList<>();
        for (LogisticsTrace t : mapper.selectTraces(rec.getId())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("time", fmt.format(t.getNodeTime()));
            m.put("description", t.getDescription());
            m.put("status", t.getStatus());
            out.add(m);
        }
        Collections.reverse(out);  // 最新的在前
        return out;
    }

    @Override
    @Transactional
    public void signOnReceive(Long orderId) {
        LogisticsRecord rec = mapper.selectByOrderId(orderId);
        if (rec == null || rec.getStatus() == 1) return;
        mapper.signFinalTrace(rec.getId(), new Date());
        mapper.signRecord(orderId);
        log.info("物流签收 orderId={} no={}", orderId, rec.getTrackingNo());
    }

    /**
     * 定时消息驱动的单节点推进（docs/TODO.md 第 7 项的物流链消费端逻辑）。
     *
     * <p>回源查最新状态再动作：运单已签收（用户提前确认收货）或节点已被扫表兜底推进过，
     * 条件更新返回 0 行，直接终止本条链——重复消息不会重复签收、不会重复发通知。
     */
    @Override
    public void advanceNode(Long orderId, int seq) {
        LogisticsRecord rec = mapper.selectByOrderId(orderId);
        if (rec == null || Integer.valueOf(1).equals(rec.getStatus())
                || seq < 0 || seq >= OFFSETS.length) {
            return; // 无运单 / 已签收 / 脏步号，链终止
        }
        if (mapper.advanceTrace(rec.getId(), seq, new Date()) == 0) {
            return; // 重复消息或已被扫表推进过，后一条由首次成功的那轮负责投递
        }
        if (seq >= OFFSETS.length - 1) {
            mapper.signRecord(orderId);
            notifyService.publish(com.petmall.notify.NotifyType.ORDER_SIGNED, "order", orderId);
            log.info("物流签收（定时消息）orderId={} no={}", orderId, rec.getTrackingNo());
            return;
        }
        taskProducer.send(com.petmall.task.TaskEvent.of(
                        com.petmall.task.TaskType.LOGISTICS_ADVANCE, orderId, seq + 1),
                (OFFSETS[seq + 1] - OFFSETS[seq]) * 3600L);
    }

    /** 扫表兜底（已降为 1 小时一次，docs/TODO.md 第 7 项）：快路径是逐节点定时消息，这里补消息断链的场景。 */
    @Override
    @Scheduled(initialDelay = 60_000L, fixedDelayString = "${logistics.advance-scan-ms:3600000}")
    public int advanceTraces() {
        Date now = new Date();
        // 必须先查：advanceTraces 一执行，status 就被改成 1，再也分不清哪些是本次签收的
        List<Long> arriving = null;
        try {
            arriving = mapper.selectArrivingOrderIds(now);
        } catch (Exception e) {
            log.warn("查询即将签收的订单失败（不影响轨迹推进）: {}", e.getMessage());
        }
        int n = mapper.advanceTraces(now);
        if (n > 0) log.info("物流轨迹推进 {} 个节点", n);
        for (Long orderId : arriving == null ? Collections.<Long>emptyList() : arriving) {
            // 消费端会再校验订单仍是"待收货"，重复推进也只发一次（唯一键）
            notifyService.publish(com.petmall.notify.NotifyType.ORDER_SIGNED, "order", orderId);
        }
        return n;
    }
}
