package com.petmall.notify;

import com.petmall.entity.Order;
import com.petmall.entity.RechargeRecord;
import com.petmall.entity.Review;
import com.petmall.mapper.CouponUserMapper;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.RechargeRecordMapper;
import com.petmall.mapper.ReviewMapper;
import com.petmall.service.NotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 站内信的两个定时任务（docs/trade/in-site-notification-v1.md §7.3、§8）。
 *
 * <ol>
 *   <li><b>券到期提醒</b>：券的过期时间写在券模板上（coupon.end_time），不是"领券时刻 + 固定时长"，
 *       所以没法用延时消息，改成定时扫"24 小时内到期且未使用"；</li>
 *   <li><b>补漏</b>：MQ 丢了就永远没有这条通知，每 10 分钟把最近 2 小时的业务状态重放一遍
 *       {@link NotifyService#handle}，靠 notification 的唯一键幂等，正常链路已经写过的会自动忽略。</li>
 * </ol>
 */
@Component
public class NotifyTasks {
    private static final Logger log = LoggerFactory.getLogger(NotifyTasks.class);

    @Autowired private NotifyService notifyService;
    @Autowired private OrderMapper orderMapper;
    @Autowired private ReviewMapper reviewMapper;
    @Autowired private RechargeRecordMapper rechargeRecordMapper;
    @Autowired private CouponUserMapper couponUserMapper;

    /** 提前多少小时提醒券到期 */
    @Value("${petmall.notify.coupon-warn-hours:24}")
    private int couponWarnHours;

    /** 补漏开关（压测/排障时可临时关掉） */
    @Value("${petmall.notify.repair-enabled:true}")
    private boolean repairEnabled;

    /** 券到期提醒：每 6 小时扫一次，同一条券只提醒一次（event_id 带 coupon_user.id，不含日期） */
    @Scheduled(initialDelay = 60_000L, fixedDelay = 6 * 60 * 60 * 1000L)
    public void notifyExpiringCoupons() {
        Date before = new Date(System.currentTimeMillis() + Math.max(1, couponWarnHours) * 3600_000L);
        int sent = 0;
        try {
            List<Map<String, Object>> rows = couponUserMapper.selectExpiringUnused(before, 200);
            for (Map<String, Object> row : rows) {
                Long userId = toLong(row.get("userId"));
                Long couponUserId = toLong(row.get("couponUserId"));
                String name = str(row.get("couponName"), "优惠券");
                String endTime = str(row.get("endTime"), "");
                boolean created = notifyService.create(userId, NotifyType.COUPON_EXPIRING, "优惠券即将过期",
                        "你的优惠券「" + name + "」将于 " + endTime + " 过期，记得尽快使用。",
                        "coupon", couponUserId, "COUPON_EXPIRING:" + couponUserId);
                if (created) {
                    sent++;
                }
            }
        } catch (Exception e) {
            log.warn("券到期提醒扫描失败: {}", e.getMessage());
        }
        if (sent > 0) {
            log.info("券到期提醒：新发 {} 条", sent);
        }
    }

    /**
     * 补漏：最近 2 小时内有状态变化的订单/充值/评价，重放一遍消费逻辑。
     *
     * <p>为什么不检查"通知是否已存在"再决定发不发：{@code INSERT IGNORE} 本身就是这个检查，
     * 唯一键（event_id + user_id）与正常链路完全一致，所以重复扫描只会命中冲突、不会产生第二条。
     *
     * <p>刻意不补的两类：订单 status=3（正常收货，没有对应的通知类型）、status=4
     * （超时取消和买家主动取消无法区分，补发会把"超时取消"错安到主动取消的单上）。
     */
    @Scheduled(initialDelay = 120_000L, fixedDelay = 10 * 60 * 1000L)
    public void repairMissed() {
        if (!repairEnabled) {
            return;
        }
        Date since = new Date(System.currentTimeMillis() - 2 * 3600_000L);
        int scanned = 0;
        try {
            for (Order o : orderMapper.selectRepairCandidates(since, 300)) {
                if (o.getStatus() == null) {
                    continue;
                }
                NotifyType type;
                switch (o.getStatus()) {
                    case 1: type = NotifyType.ORDER_PAID_TO_MERCHANT; break;
                    case 2: type = NotifyType.ORDER_SHIPPED; break;
                    case 5: type = NotifyType.REFUND_APPLIED; break;
                    case 6: type = NotifyType.REFUND_FINISHED; break;
                    default: continue;
                }
                notifyService.handle(NotifyEvent.of(type, "order", o.getId()));
                scanned++;
            }
            for (RechargeRecord r : rechargeRecordMapper.selectPaidSince(since, 200)) {
                notifyService.handle(NotifyEvent.of(NotifyType.RECHARGE_SUCCESS, "recharge", r.getId()));
                scanned++;
            }
            // review 表没有 update_time，用 create_time 近似；必须带 2 小时窗口，
            // 否则历史存量评价会被一次性补发（实测刷了 46 条"评价已通过"，纯骚扰）
            for (Review r : reviewMapper.selectAuditedForRepair(since, 50)) {
                notifyService.handle(NotifyEvent.of(NotifyType.REVIEW_AUDITED, "review", r.getId()));
                scanned++;
            }
        } catch (Exception e) {
            log.warn("站内信补漏扫描失败: {}", e.getMessage());
        }
        if (scanned > 0) {
            log.info("站内信补漏：本轮重放 {} 条（已存在的通知被唯一键忽略）", scanned);
        }
    }

    private static Long toLong(Object v) {
        if (v == null) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(v));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String str(Object v, String def) {
        return v == null ? def : String.valueOf(v);
    }
}
