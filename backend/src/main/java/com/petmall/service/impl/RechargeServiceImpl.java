package com.petmall.service.impl;

import com.petmall.config.AlipayProperties;
import com.petmall.entity.PaymentAnomaly;
import com.petmall.entity.RechargeRecord;
import com.petmall.entity.User;
import com.petmall.mapper.PaymentAnomalyMapper;
import com.petmall.mapper.RechargeRecordMapper;
import com.petmall.mapper.UserMapper;
import com.petmall.pay.AlipayGateway;
import com.petmall.pay.AlipayPayResult;
import com.petmall.service.RechargeService;
import com.alipay.api.response.AlipayTradeQueryResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 支付宝充值：全自动到账，无人工审核（docs/payment/recharge-alipay-v1.md）。
 *
 * <p>幂等三道门：① status=1 直接返回；② 条件更新 WHERE status=0；
 * ③ recharge_record.trade_no 唯一索引。金额不符记异常并原路退款。</p>
 */
@Service
public class RechargeServiceImpl implements RechargeService {
    private static final Logger log = LoggerFactory.getLogger(RechargeServiceImpl.class);

    @Autowired private RechargeRecordMapper rechargeMapper;
    @Autowired private UserMapper userMapper;
    @Autowired private PaymentAnomalyMapper anomalyMapper;
    @Autowired private AlipayGateway alipayGateway;
    @Autowired private AlipayProperties alipayProperties;
    @Autowired private com.petmall.service.NotifyService notifyService;
    /** 延时任务生产端（docs/TODO.md 第 7 项）：充值查单补偿改退避定时消息 */
    @Autowired private com.petmall.task.TaskProducer taskProducer;

    @Value("${recharge.max-amount:5000}")
    private BigDecimal maxAmount;

    @Override
    public String createAlipayRecharge(Long userId, BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("充值金额必须大于0");
        }
        if (maxAmount != null && amount.compareTo(maxAmount) > 0) {
            throw new IllegalArgumentException("单次充值不能超过 " + maxAmount + " 元");
        }
        RechargeRecord record = new RechargeRecord();
        record.setUserId(userId);
        record.setRechargeNo("RC" + System.currentTimeMillis()
                + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
        record.setAmount(amount.setScale(2, BigDecimal.ROUND_HALF_UP));
        record.setPaymentMethod(1);   // 支付宝
        record.setStatus(0);          // 待支付
        record.setCreateTime(new Date());
        rechargeMapper.insert(record);
        // 查单补偿链启动（docs/TODO.md 第 7 项）：30s 后第一条，之后 1m/2m/5m/10m 退避。
        // 此前充值单只有前端轮询 queryStatus 一条核对路径，定时消息让"付了钱没到账"能被主动补齐
        taskProducer.send(com.petmall.task.TaskEvent.of(
                        com.petmall.task.TaskType.RECHARGE_RECONCILE, record.getId(), 0),
                com.petmall.task.ReconcileBackoff.SECONDS[0]);
        return record.getRechargeNo();
    }

    /**
     * @Transactional 保证"改状态 + 加余额"原子：崩溃时两者一起回滚，
     * 查单补偿能重新入账。退款是异常低频路径，放在事务内可接受（订单支付也同样处理）。
     */
    @Override
    @Transactional
    public AlipayPayResult confirmAlipayPayment(String rechargeNo, String tradeNo, BigDecimal amount) {
        RechargeRecord record = rechargeMapper.selectByRechargeNo(rechargeNo);
        if (record == null) {
            log.warn("充值回调：充值单不存在 rechargeNo={}", rechargeNo);
            recordAnomaly(rechargeNo, tradeNo, amount, "充值单不存在");
            return AlipayPayResult.ANOMALY;
        }
        // ① 幂等：已到账直接返回，不加余额
        if (Integer.valueOf(1).equals(record.getStatus())) {
            if (tradeNo != null && tradeNo.equals(record.getTradeNo())) {
                return AlipayPayResult.DUPLICATE;
            }
            // 同一充值单又收到另一笔交易的钱：不该收，原路退
            log.warn("充值单 {} 已到账，又收到新交易 tradeNo={}，按异常处理", rechargeNo, tradeNo);
            recordAnomaly(rechargeNo, tradeNo, amount, "充值单已到账");
            return AlipayPayResult.ANOMALY;
        }
        // ② 金额核对：用户篡改金额时不能按大额到账
        if (record.getAmount() == null || record.getAmount().compareTo(amount) != 0) {
            log.error("充值回调金额不一致 rechargeNo={} 记录={} 回调={}",
                    rechargeNo, record.getAmount(), amount);
            recordAnomaly(rechargeNo, tradeNo, amount, "金额与充值单不一致");
            rechargeMapper.markAbnormal(rechargeNo, tradeNo);
            safeRefund(tradeNo, rechargeNo, amount);
            return AlipayPayResult.ANOMALY;
        }
        // ③ 先条件更新充值单状态抢"入账权"（WHERE status=0）：
        //    并发重复回调只有一个能成功，另一个直接 DUPLICATE——绝不能先加余额再判重，
        //    否则两个线程都会加钱。
        int rows = rechargeMapper.confirmPaid(rechargeNo, tradeNo, 1);
        if (rows == 0) {
            log.info("充值回调并发重复 rechargeNo={} tradeNo={}，已幂等处理", rechargeNo, tradeNo);
            return AlipayPayResult.DUPLICATE;
        }
        // ④ 抢到入账权后才加余额（updateBalance 是原子 UPDATE balance = balance + amount）
        int updated = userMapper.updateBalance(record.getUserId(), amount);
        if (updated <= 0) {
            // 极端：用户不存在（登录用户发起，几乎不会发生）。改为 status=3 + 退款
            log.error("充值到账失败：用户不存在 userId={} rechargeNo={}", record.getUserId(), rechargeNo);
            rechargeMapper.markAbnormal(rechargeNo, tradeNo);
            recordAnomaly(rechargeNo, tradeNo, amount, "用户不存在，余额未加");
            safeRefund(tradeNo, rechargeNo, amount);
            return AlipayPayResult.ANOMALY;
        }
        log.info("充值到账成功 rechargeNo={} tradeNo={} amount={}", rechargeNo, tradeNo, amount);
        // 通知买家：钱到账了（afterCommit；写失败只 WARN，不影响入账）
        notifyService.publish(com.petmall.notify.NotifyType.RECHARGE_SUCCESS, "recharge", record.getId());
        return AlipayPayResult.PAID;
    }

    @Override
    public Map<String, Object> queryStatus(Long userId, String rechargeNo) {
        RechargeRecord record = rechargeMapper.selectByRechargeNo(rechargeNo);
        Map<String, Object> data = new LinkedHashMap<>();
        if (record == null || !record.getUserId().equals(userId)) {
            data.put("status", -1);      // 不存在或越权
            data.put("paid", false);
            return data;
        }
        // 待支付且支付宝已配置 → 主动查单（回调丢失兜底）
        if (Integer.valueOf(0).equals(record.getStatus()) && alipayProperties.isReady()) {
            syncFromAlipay(rechargeNo);
            record = rechargeMapper.selectByRechargeNo(rechargeNo); // 重新读
        }
        data.put("status", record.getStatus());
        data.put("paid", Integer.valueOf(1).equals(record.getStatus()));
        data.put("tradeNo", record.getTradeNo());
        data.put("amount", record.getAmount());
        return data;
    }

    /**
     * 扫表兜底（docs/TODO.md 第 7 项，10 分钟一次）：快路径是充值单创建后投的退避定时消息，
     * 这里只补消息链路失败的场景。此前这个方法没有任何调度入口，等于充值查单补偿只在
     * 前端轮询 queryStatus 时被动发生——顺带把它真正接上定时。
     */
    @Override
    @Scheduled(initialDelay = 40_000L, fixedDelayString = "${recharge.reconcile-scan-ms:600000}")
    public int reconcilePendingRecharges() {
        if (!alipayProperties.isReady()) return 0;
        Date since = new Date(System.currentTimeMillis() - 2 * 60 * 60 * 1000L);
        List<RechargeRecord> pending = rechargeMapper.selectPendingAlipay(since, 50);
        int synced = 0;
        for (RechargeRecord r : pending) {
            if (syncFromAlipay(r.getRechargeNo())) synced++;
        }
        return synced;
    }

    /**
     * 支付宝充值查单补偿链的消费端逻辑：回源查这笔充值单，status 仍是待支付(0)就向支付宝查单，
     * 到账/转异常(3)即终止；仍未支付且退避链没跑完，就投下一条定时消息。
     */
    @Override
    public void reconcileRecharge(Long recordId, int step) {
        if (!alipayProperties.isReady()) {
            return;
        }
        RechargeRecord record = rechargeMapper.selectById(recordId);
        if (record == null || !Integer.valueOf(0).equals(record.getStatus())) {
            return; // 已到账/已转异常/脏数据，链终止
        }
        syncFromAlipay(record.getRechargeNo());
        RechargeRecord fresh = rechargeMapper.selectById(recordId);
        if (fresh == null || !Integer.valueOf(0).equals(fresh.getStatus())) {
            return; // 这次查到了（或已转异常），链终止
        }
        if (step + 1 < com.petmall.task.ReconcileBackoff.length()) {
            taskProducer.send(com.petmall.task.TaskEvent.of(
                            com.petmall.task.TaskType.RECHARGE_RECONCILE, recordId, step + 1),
                    com.petmall.task.ReconcileBackoff.SECONDS[step + 1]);
        }
        // 链跑完仍未支付：不再自投，交给 10 分钟一次的扫表兜底
    }

    /** 向支付宝查单并走同一套确认逻辑（和订单支付一致）。 */
    private boolean syncFromAlipay(String rechargeNo) {
        try {
            AlipayTradeQueryResponse resp = alipayGateway.query(rechargeNo);
            if (resp == null || !resp.isSuccess()) return false;
            String status = resp.getTradeStatus();
            if (!"TRADE_SUCCESS".equals(status) && !"TRADE_FINISHED".equals(status)) return false;
            BigDecimal amount = new BigDecimal(resp.getTotalAmount());
            AlipayPayResult result = confirmAlipayPayment(rechargeNo, resp.getTradeNo(), amount);
            if (result == AlipayPayResult.PAID) {
                log.info("充值查单补偿到账 rechargeNo={} tradeNo={}", rechargeNo, resp.getTradeNo());
                return true;
            }
            return false;
        } catch (Exception e) {
            log.debug("充值查单未成功 rechargeNo={}: {}", rechargeNo, e.getMessage());
            return false;
        }
    }

    private void recordAnomaly(String rechargeNo, String tradeNo, BigDecimal amount, String reason) {
        try {
            PaymentAnomaly a = new PaymentAnomaly();
            a.setOrderNo(rechargeNo);
            a.setTradeNo(tradeNo);
            a.setAmount(amount);
            a.setReason(reason);
            anomalyMapper.insert(a);
            // 钱的问题必须有人盯：通知管理员
            if (a.getId() != null) {
                notifyService.publish(com.petmall.notify.NotifyType.PAYMENT_ANOMALY,
                        "payment_anomaly", a.getId());
            }
        } catch (Exception e) {
            log.error("充值异常流水落库失败 rechargeNo={}: {}", rechargeNo, e.getMessage());
        }
    }

    private void safeRefund(String tradeNo, String rechargeNo, BigDecimal amount) {
        if (tradeNo == null) return;
        try {
            boolean ok = alipayGateway.refund(tradeNo, rechargeNo, amount);
            log.warn("充值异常原路退款 rechargeNo={} tradeNo={} 结果={}", rechargeNo, tradeNo, ok);
        } catch (Exception e) {
            log.error("充值异常退款调用失败 rechargeNo={}: {}", rechargeNo, e.getMessage());
        }
    }
}
