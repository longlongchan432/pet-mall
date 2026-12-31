package com.petmall.service.impl;

import com.petmall.entity.Notification;
import com.petmall.entity.Order;
import com.petmall.entity.RechargeRecord;
import com.petmall.entity.Review;
import com.petmall.mapper.NotificationMapper;
import com.petmall.mapper.OrderMapper;
import com.petmall.mapper.RechargeRecordMapper;
import com.petmall.mapper.ReviewMapper;
import com.petmall.notify.NotifyEvent;
import com.petmall.notify.NotifyProducer;
import com.petmall.notify.NotifyType;
import com.petmall.service.NotifyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

/**
 * 站内信实现（docs/trade/in-site-notification-v1.md §4 ~ §7）。
 *
 * <p>三条纪律：
 * <ol>
 *   <li><b>扇出在消费端</b>：一次业务动作只发一条消息，这里再查出该通知谁；</li>
 *   <li><b>回源取文案</b>：消息里只有 type + bizId，文案与接收人都在这里查库生成，
 *       消息即使延迟也不会带出过期信息；</li>
 *   <li><b>幂等靠唯一键</b>：所有写入走 INSERT IGNORE，重投/补发都只有一行。</li>
 * </ol>
 */
@Service
public class NotifyServiceImpl implements NotifyService {
    private static final Logger log = LoggerFactory.getLogger(NotifyServiceImpl.class);

    private static final int MAX_PAGE_SIZE = 50;

    @Autowired private NotificationMapper notificationMapper;
    @Autowired private NotifyProducer producer;
    @Autowired private OrderMapper orderMapper;
    @Autowired private ReviewMapper reviewMapper;
    @Autowired private RechargeRecordMapper rechargeRecordMapper;
    @Autowired private com.petmall.mapper.ProductMapper productMapper;
    @Autowired private com.petmall.mapper.PaymentAnomalyMapper anomalyMapper;
    @Autowired private com.petmall.mapper.UserMapper userMapper;

    /** 库存低于等于这个值就提醒商家（docs/trade/in-site-notification-v1.md §1.2） */
    @org.springframework.beans.factory.annotation.Value("${petmall.notify.low-stock-threshold:5}")
    private int lowStockThreshold;

    // ── 发送侧 ─────────────────────────────────────────────────────────

    @Override
    public void publish(NotifyType type, String bizType, Long bizId) {
        publishEvent(NotifyEvent.of(type, bizType, bizId), true);
    }

    @Override
    public void publishDelay(NotifyType type, String bizType, Long bizId, long delaySeconds, String eventId) {
        NotifyEvent e = NotifyEvent.of(type, bizType, bizId);
        e.setDelaySeconds(delaySeconds);
        if (eventId != null) {
            e.setEventId(eventId);
        }
        publishEvent(e, false);
    }

    /**
     * 事务提交后才发：事务内发而后续回滚，会造成"通知了但业务没成"（与 RAG 同一条纪律）。
     * 延时事件不注册 afterCommit —— 它本来就晚很久才投递，且没有回滚风险。
     */
    private void publishEvent(NotifyEvent event, boolean afterCommitNeeded) {
        if (afterCommitNeeded && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    producer.send(event);
                }
            });
        } else {
            producer.send(event);
        }
    }

    // ── 消费侧 ─────────────────────────────────────────────────────────

    @Override
    public void handle(NotifyEvent event) {
        NotifyType type = NotifyType.of(event.getType());
        Long bizId = event.getBizId();
        switch (type) {
            case ORDER_PAID_TO_MERCHANT: {
                Order o = orderMapper.selectById(bizId);
                if (o == null || o.getStatus() == null || o.getStatus() != 1 || o.getMerchantId() == null) {
                    return;
                }
                create(o.getMerchantId(), type, "新订单待发货",
                        "订单 " + o.getOrderNo() + " 已付款，金额 ¥" + money(o.getTotalAmount()) + "，请尽快发货。",
                        "order", bizId, event.getEventId());
                return;
            }
            case ORDER_SHIPPED: {
                Order o = orderMapper.selectById(bizId);
                if (o == null || o.getStatus() == null || o.getStatus() < 2 || o.getUserId() == null) {
                    return;
                }
                StringBuilder sb = new StringBuilder("订单 " + o.getOrderNo() + " 已发货");
                if (o.getLogisticsCompany() != null && !o.getLogisticsCompany().isEmpty()) {
                    sb.append("，").append(o.getLogisticsCompany());
                }
                if (o.getLogisticsNo() != null && !o.getLogisticsNo().isEmpty()) {
                    sb.append(" 单号 ").append(o.getLogisticsNo());
                }
                sb.append("。");
                create(o.getUserId(), type, "订单已发货", sb.toString(), "order", bizId, event.getEventId());
                return;
            }
            case REFUND_APPLIED: {
                Order o = orderMapper.selectById(bizId);
                if (o == null || o.getStatus() == null || o.getStatus() != 5 || o.getMerchantId() == null) {
                    return;
                }
                create(o.getMerchantId(), type, "买家申请退款",
                        "订单 " + o.getOrderNo() + " 申请退款 ¥" + money(o.getTotalAmount()) + "，请及时处理。",
                        "order", bizId, event.getEventId());
                return;
            }
            case REFUND_FINISHED: {
                Order o = orderMapper.selectById(bizId);
                if (o == null || o.getStatus() == null || o.getUserId() == null) {
                    return;
                }
                if (o.getStatus() == 6) {
                    create(o.getUserId(), type, "退款已完成",
                            "订单 " + o.getOrderNo() + " 的退款 ¥" + money(o.getTotalAmount()) + " 已原路退回。",
                            "order", bizId, event.getEventId());
                } else if (o.getStatus() == 3) {
                    create(o.getUserId(), type, "退款未通过",
                            "订单 " + o.getOrderNo() + " 的退款申请未通过，商家已拒绝，订单恢复为已完成。",
                            "order", bizId, event.getEventId());
                } else if (o.getStatus() == 1 || o.getStatus() == 2) {
                    // 已付款未完成的订单被拒绝退款时，以前这里没有分支：买家什么通知都收不到，
                    // 只能自己去订单页猜「钱到底退没退」。待发货/待收货都要给回执。
                    create(o.getUserId(), type, "退款未通过",
                            "订单 " + o.getOrderNo() + " 的退款申请未通过，商家已拒绝，订单恢复为"
                                    + (o.getStatus() == 1 ? "待发货" : "待收货") + "。",
                            "order", bizId, event.getEventId());
                }
                return;
            }
            case ORDER_TIMEOUT_CANCELLED: {
                Order o = orderMapper.selectById(bizId);
                if (o == null || o.getStatus() == null || o.getStatus() != 4 || o.getUserId() == null) {
                    return;
                }
                create(o.getUserId(), type, "订单已自动取消",
                        "订单 " + o.getOrderNo() + " 因超时未支付已自动取消，库存已释放。",
                        "order", bizId, event.getEventId());
                return;
            }
            case ORDER_PAY_REMIND: {
                // 延时消息只是触发器：到点必须回查，已支付/已取消就不提醒（否则会"付完还催付"）
                Order o = orderMapper.selectById(bizId);
                if (o == null || o.getStatus() == null || o.getStatus() != 0 || o.getUserId() == null) {
                    return;
                }
                create(o.getUserId(), type, "订单待支付提醒",
                        "订单 " + o.getOrderNo() + " 还未支付，超时将自动取消，请尽快完成付款。",
                        "order", bizId, event.getEventId());
                return;
            }
            case ORDER_SIGNED: {
                Order o = orderMapper.selectById(bizId);
                if (o == null || o.getStatus() == null || o.getStatus() != 2 || o.getUserId() == null) {
                    return;
                }
                create(o.getUserId(), type, "包裹已签收",
                        "订单 " + o.getOrderNo() + " 已签收，确认收货后可以评价。",
                        "order", bizId, event.getEventId());
                return;
            }
            case ORDER_CANCELLED_TO_MERCHANT: {
                Order o = orderMapper.selectById(bizId);
                if (o == null || o.getStatus() == null || o.getStatus() != 4 || o.getMerchantId() == null) {
                    return;
                }
                create(o.getMerchantId(), type, "订单已被买家取消",
                        "订单 " + o.getOrderNo() + " 已被买家取消，无需再发货。",
                        "order", bizId, event.getEventId());
                return;
            }
            case REVIEW_AUDITED: {
                Review r = reviewMapper.selectById(bizId);
                if (r == null || r.getUserId() == null || r.getStatus() == null) {
                    return;
                }
                // selectById 不 JOIN 商品表，审核列表才有 productName；这里兜底查一次，
                // 否则通知文案会变成「你在「该商品」的评价已通过」
                String pname = r.getProductName();
                if ((pname == null || pname.isEmpty()) && r.getProductId() != null) {
                    com.petmall.entity.Product p = productMapper.selectById(r.getProductId());
                    if (p != null) {
                        pname = p.getName();
                    }
                }
                if ("1".equals(r.getStatus())) {
                    create(r.getUserId(), type, "评价已通过",
                            "你在「" + nvl(pname) + "」的评价已通过审核。",
                            "review", bizId, event.getEventId());
                } else if ("2".equals(r.getStatus())) {
                    create(r.getUserId(), type, "评价未通过",
                            "你在「" + nvl(pname) + "」的评价未通过审核，可修改后重新提交。",
                            "review", bizId, event.getEventId());
                }
                return;
            }
            case RECHARGE_SUCCESS: {
                RechargeRecord rr = rechargeRecordMapper.selectById(bizId);
                if (rr == null || rr.getUserId() == null || rr.getStatus() == null || rr.getStatus() != 1) {
                    return;
                }
                create(rr.getUserId(), type, "充值到账",
                        "充值 ¥" + money(rr.getAmount()) + " 已到账（单号 " + rr.getRechargeNo() + "）。",
                        "recharge", bizId, event.getEventId());
                return;
            }
            case ORDER_REVIEW_INVITE: {                // 延时 3 天到点：订单必须仍是已完成，且这一单确实一条评价都没有才提醒
                Order o = orderMapper.selectById(bizId);
                if (o == null || o.getStatus() == null || o.getStatus() != 3 || o.getUserId() == null) {
                    return;
                }
                List<Review> reviewed = reviewMapper.selectByOrderId(bizId);
                if (reviewed != null && !reviewed.isEmpty()) {
                    return;   // 已经评过，别再催（避免"评完还催评"）
                }
                create(o.getUserId(), type, "评价一下这次购物吧",
                        "订单 " + o.getOrderNo() + " 已收货，花 10 秒给商品打个分，能帮到后来的买家。",
                        "order", bizId, event.getEventId());
                return;
            }
            case STOCK_LOW: {
                // 回查库存：补货之后到点的告警要丢掉，不能"补完货还催补货"
                com.petmall.entity.Product p = productMapper.selectById(bizId);
                if (p == null || p.getMerchantId() == null) {
                    return;
                }
                int stock = p.getStock() == null ? 0 : p.getStock();
                if (stock > lowStockThreshold) {
                    return;
                }
                create(p.getMerchantId(), type, "商品库存不足",
                        "「" + nvl(p.getName()) + "」仅剩 " + Math.max(stock, 0) + " 件，建议尽快补货。",
                        "product", bizId, event.getEventId());
                return;
            }
            case PAYMENT_ANOMALY: {
                // 钱的问题必须有人盯：通知所有管理员（不是某个业务用户）
                com.petmall.entity.PaymentAnomaly a = anomalyMapper.selectById(bizId);
                if (a == null) {
                    return;
                }
                String tail = (a.getHandled() != null && a.getHandled() == 1)
                        ? "，已自动原路退回" : "，需人工核对";
                for (com.petmall.entity.User admin : userMapper.selectAll(2, 1)) {
                    create(admin.getId(), type, "支付异常待处理",
                            "单号 " + nvl(a.getOrderNo()) + " 收到 ¥" + money(a.getAmount())
                                    + "，原因：" + nvl(a.getReason()) + tail + "。",
                            "payment_anomaly", bizId, event.getEventId());
                }
                return;
            }
            default:
                log.debug("站内信事件无需消费端处理 type={}（AI 额度/券过期/评价删除走直写）", event.getType());
        }
    }

    @Override
    public boolean create(Long userId, NotifyType type, String title, String content,
                          String bizType, Long bizId, String eventId) {
        if (userId == null || type == null || eventId == null) {
            return false;
        }
        Notification n = new Notification();
        n.setUserId(userId);
        n.setType(type.name());
        n.setTitle(trim(title, 100));
        n.setContent(trim(content, 500));
        n.setBizType(bizType);
        n.setBizId(bizId);
        n.setEventId(trim(eventId, 64));
        try {
            return notificationMapper.insertIgnore(n) > 0;
        } catch (Exception e) {
            // 写通知失败绝不能影响业务：调用方（限流、发货）都只当"这次没提醒"
            log.warn("站内信写入失败 userId={} type={}: {}", userId, type, e.getMessage());
            return false;
        }
    }

    // ── 查询 ───────────────────────────────────────────────────────────

    @Override
    public List<Notification> list(Long userId, boolean onlyUnread, int page, int size) {
        if (userId == null) {
            return Collections.emptyList();
        }
        int p = Math.max(1, page);
        int s = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        return notificationMapper.selectPage(userId, onlyUnread, (p - 1) * s, s);
    }

    @Override
    public int count(Long userId, boolean onlyUnread) {
        return userId == null ? 0 : notificationMapper.countByUser(userId, onlyUnread);
    }

    @Override
    public int unreadCount(Long userId) {
        return userId == null ? 0 : notificationMapper.countUnread(userId);
    }

    @Override
    public boolean markRead(Long userId, Long id) {
        return userId != null && id != null && notificationMapper.markRead(userId, id) > 0;
    }

    @Override
    public int markAllRead(Long userId) {
        return userId == null ? 0 : notificationMapper.markAllRead(userId);
    }

    private static String money(BigDecimal v) {
        return v == null ? "0" : v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private static String nvl(String s) {
        return s == null || s.isEmpty() ? "该商品" : s;
    }

    private static String trim(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
