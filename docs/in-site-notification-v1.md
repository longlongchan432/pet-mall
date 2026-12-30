# 站内信 v1：事件驱动的站内通知（2026-12-29）

> 状态：**阶段 1~9 已全部实现**（2026-12-30）。阶段 8（补漏任务 + DLQ 管理接口）、阶段 9（系统公告）
> 与阶段 7 的邀评/券到期已完成并部署验收。实现与本文的差异见 §7.3、§7.4、§8、§9、§10、§15。
> 前置文档：[`rag-event-index-v1.md`](rag-event-index-v1.md)（RocketMQ 事件链路的既有实现与降级骨架）、
> [`docs/TODO.md`](TODO.md) 第 7 项（定时扫表 → 延时消息，本设计会顺带把它落地）。
> 触发原因：项目目前没有任何"服务端主动告知用户"的通道 —— 买家只能自己反复刷订单页看发没发货，
> 商家只能不停刷后台找新订单，用户写的评价被拒也没人告诉他；退款这类**涉及钱**的结果更没有回执。

---

## 0. 调研结论（基于真实代码，不是凭经验列清单）

### 0.1 现有可挂事件的业务动作

| 模块 | 现有动作（代码位置） | 状态机 |
|---|---|---|
| 订单 | `OrderController` create/pay/receive/cancel/refund、`merchant/ship`、`merchant/refund-process` | `0待支付 → 1待发货 → 2待收货 → 3已完成`；旁支 `4已取消`、`5退款中`、`6已退款` |
| 支付 | `PayController` 支付宝/银联异步通知、`UnionpayServiceImpl` 退款 | 支付成功改订单状态；异常落 `payment_anomaly` |
| 超时 | `OrderServiceImpl#cancelTimeoutOrders` 每 60s 扫过期未支付并取消 | 0 → 4 |
| 物流 | `LogisticsServiceImpl#advanceTraces` 每 30 分钟推进节点 | 发货 → 揽收 → 运输 → 派送 → 签收 |
| 评价 | `ReviewController` add、`admin/pass`、`admin/reject`、`admin/remove` | `0待审核 / 1通过 / 2拒绝` |
| 优惠券 | `CouponController` receive；`coupon_user` 有使用状态与有效期 | — |
| 秒杀 | `SeckillController` buy → Redis Stream → 轮询 result | 前端已即时反馈 |
| AI 对话 | `ratelimit.check_and_incr` 每日额度（`AI_RATE_LIMIT_DAILY=50`）、`/api/usage` 仅管理员可看 | Redis 计数，跨天重置 |
| 充值 | `RechargeServiceImpl` 余额充值回调 | 充值记录 `recharge_record` |
| 购物车 | `CartController` 增删改 | 页面内即见 |
| 商品 | `ProductServiceImpl` 增删改、上下架 | `status 0/1` |

### 0.2 判断标准（为什么有的做、有的不做）

一条通知值得做，必须满足**全部三条**：

1. 用户/商家**不知道就会吃亏或白等**（错过发货、错过退款、评价白写、库存卖空）；
2. **页面不会自动告诉他**（订单页要手动刷、商家后台更是没人盯）；
3. 他**能据此采取动作**（去付款、去确认、去补货、去改评价）。

凡是"点开页面就看见"的（购物车、秒杀结果、支付失败提示），做站内信只是噪音。

---

## 1. 通知清单

### 1.1 P0 —— MVP 必做（9 条）

| # | 事件 | 接收人 | 文案要点 | 触发方式 |
|---|---|---|---|---|
| 1 | 买家付款成功 | **商家** | 「新订单 PTxxx 待发货，¥299」 | 即时事件 |
| 2 | 商家发货 | 买家 | 「订单 PTxxx 已发货，物流单号 xxx」 | 即时事件 |
| 3 | 买家申请退款 | **商家** | 「订单 PTxxx 申请退款，请在 48h 内处理」 | 即时事件 |
| 4 | 退款处理完成 | 买家 | 「¥xxx 已原路退回 / 商家拒绝，原因…」 | 即时事件 |
| 5 | 待支付即将超时 | 买家 | 「还有 10 分钟未支付将自动取消」 | **延时消息**（下单 + 20min） |
| 6 | 订单超时已取消 | 买家 | 「订单已因超时取消」 | 即时事件（`cancelTimeoutOrders` 内发） |
| 7 | 评价审核结果 | 买家 | 「你的评价已通过 / 被拒，原因…」 | 即时事件 |
| 8 | 物流已签收 | 买家 | 「已签收，确认收货后可以评价」 | 即时事件（物流推进到签收节点） |
| 9 | **AI 对话额度预警 / 用尽** | 买家 | 「今日 AI 额度已用 40/50，剩 10 次」/「今天的额度用完了，明天 0 点恢复」 | **Redis 计数到阈值触发**（不走 MQ，详见 §1.5） |

### 1.2 P1 —— 第二批

| 事件 | 接收人 | 触发方式 | 价值 |
|---|---|---|---|
| **充值到账** | 买家 | 即时事件（充值回调成功） | 钱的事必须有回执；页面即时反馈会消失，站内信可长期对账 |
| **订单被买家取消** | **商家** | 即时事件（`cancel` 成功） | 商家要停发货准备、把货放回可售，不通知就只能自己发现 |
| 收货后邀评 | 买家 | 延时消息（确认收货 + 3 天） | 提升评价量，是 RAG 知识库的原料 |
| 优惠券 3 天后过期 | 买家 | 延时消息（发券时 + 有效期-3d） | 真实拉动复购，用户不反感 |
| 库存 ≤ 5 | 商家 | 即时事件（按商品合并，1 小时最多 1 条） | 避免卖空，商家最实用的一条 |
| 评价被管理员删除 | 买家 | 即时事件 | 说明原因，避免"我的评价怎么没了" |
| 支付异常待处理 | 管理员 | 即时事件（`payment_anomaly`） | 钱的问题必须有人盯 |
| 系统公告 | 全体/角色 | 定时批量（不进 MQ） | 见 §9，单独表，不给每人复制一条 |

### 1.3 P2 —— 记录但不做

买家侧：领券成功、注册欢迎、手机号换绑成功。

### 1.4 明确否决（重要，避免以后反复讨论）

| 否决项 | 理由 |
|---|---|
| **商品降价 / 补货提醒（买家）** | 代码里**没有收藏/关注表，也没有价格快照**，没有接收对象、没有比较基准；要做得先做收藏功能，属独立需求 |
| **购物车加购提醒 / 弃购召回** | 页面内可见，推送即骚扰；要拉动弃购应该用优惠券，不要占用站内信 |
| 秒杀抢购失败通知 | 失败是常态，逐条通知等于制造垃圾；前端轮询已有即时反馈 |
| 物流每个轨迹节点推送 | 一个包裹 5~8 个节点，只推"已发货""已签收"两个即可 |
| 支付失败 / 密码错误 | 同步返回，当场就知道 |
| 浏览足迹相关 | 与交易无关 |

> **注意**：直觉上"商品、购物车最优先"，但按代码盘点，**商品模块对买家几乎无场景、购物车完全不该做**。
> 真正高频且刚需的是**订单 + 支付/退款 + 商家侧待办**。

### 1.5 AI 用量通知：为什么这条必须做

这条不是"顺手加的提醒"，它补的是一个**现有的产品缺陷**。

**现状**：AI 限流已经实现了（[`ratelimit.py`](../ai-service/ratelimit.py)，
`AI_RATE_LIMIT_DAILY=50` 次/天，登录用户与未登录访客分开计），但：

| 谁能看到用量 | 入口 | 看到什么 |
|---|---|---|
| 管理员 | `GET /api/usage` | 全站用量、限流命中、token 估算 |
| **普通用户** | **没有** | 只知道某天突然被拒："今天的 AI 对话次数已用完" |

也就是说：用户每天有 50 次额度，**但他不知道自己用了多少、还剩多少、什么时候重置**，
只有在被拦住的那一刻才第一次得知 —— 这是典型的"用完即断"，体验上等于没有额度管理。

**为什么它符合 §0.2 的三条标准**（和别的通知一样严）：

1. 不知道会吃亏：额度是**稀缺资源**，用户不知道剩余就会把它浪费在闲聊上，真正要找货时没了；
2. 页面不会自动告知：对话界面里没有任何额度展示，只能被拒时才知道；
3. 能据此行动：快用完 → 省着用 / 明天再来；已用尽 → 明确知道恢复时间，不会以为是系统坏了。

**为什么它是一条"用户权利"而不只是运营手段**：额度是平台加在他身上的限制，
平台收了这个限制带来的不便，就有义务把限制的状态告诉他。只让管理员看、不让用户看，
是信息不对称 —— 管理员看着报表做容量规划，用户却在黑箱里被拦。

**设计要点（与其他通知的差异）**：

| 项 | 做法 | 原因 |
|---|---|---|
| 触发源 | **Redis 计数到阈值**，不走 MQ、不走业务事务 | 限流本身就是 Redis 计数，硬塞进 MQ 反而多一跳、还可能因为 MQ 挂了丢失提醒 |
| 触发点 1 | 当日用量达到 80%（40/50） | 提前预警才有行动空间 |
| 触发点 2 | 当日额度用尽（第 51 次被拒时） | 给明确恢复时间，避免"是不是坏了" |
| 幂等键 | `AI_QUOTA_WARNING:{userId}:{yyyy-MM-dd}`、`AI_QUOTA_EXHAUSTED:{userId}:{yyyy-MM-dd}` | **带日期**，天然每天最多各一条，跨天自动重置 |
| 频率上限 | 每天 ≤ 2 条（80% + 100%） | 再多就是骚扰 |
| 接收人 | **只有登录用户**（有 `user_id` 才有站内信载体） | 未登录访客只有 IP，发不了站内信；他仍能看到对话里的拒绝文案，属于已知边界 |
| 附带入口 | 「我的 AI 用量」：今日已用/剩余/上限 + 最近 7 天 | 通知是"提醒"，查询是"随时可看"，两者都要有 |
| 与管理员接口 | 管理员 `/api/usage` 看全站；用户 `/api/ai/usage/mine` 只看自己 | 权限与视野严格分开 |

**不做的事**：不做"每次对话都通知用量"；不做"剩余次数实时显示在对话框"（那属于前端组件，不是站内信）；
不把用量统计做成周报（用户没有这个需求，属噪音）。

---

## 2. 目标与非目标

### 目标

| 编号 | 目标 |
|---|---|
| G1 | P0 九条通知**端到端秒级可达**（业务动作 → 通知列表可查，正常链路 P99 < 10s；AI 额度两条为计数触发，同样秒级） |
| G2 | 不丢、不重：MQ at-least-once + 唯一键幂等，重试与重投都不产生重复通知 |
| G3 | 通知不拖累主流程：MQ 不可达、消费失败都不能让下单/发货/退款失败 |
| G4 | 支持延时场景（待支付提醒、邀评、券过期），顺带落地 TODO 第 7 项 |
| G5 | 复用现有 `RagMqClient` 的「原生 client + 启动降级 + 60s 重连」骨架，不引入新中间件 |

### 非目标

- 不做 WebSocket / SSE 实时推送（第一阶段只做"进页面拿未读数 + 列表"）；
- 不做短信 / 邮件 / App 推送（站内信是站内信）；
- 不做营销群发编排（只做 P1 的系统公告，且不按用户复制记录）；
- 不做通知模板管理后台（文案硬编码在枚举里，可接受）。

---

## 3. 选型：为什么是 RocketMQ

| | RocketMQ（已在跑） | Redis Stream（秒杀在用） | RabbitMQ | Kafka |
|---|---|---|---|---|
| 现有基础设施 | ✅ 2 主 2 从已部署，producer/consumer 骨架已有 | ✅ 同一 Redis | ❌ 新装 | ❌ 新装，VM 内存吃紧 |
| **延时消息** | ✅ v5 支持任意时间（P0 第 5 条、P1 邀评/券过期都要） | ❌ 要自己扫表 | ⚠️ 靠插件 | ❌ 不支持 |
| 重试 / 死信 | ✅ 内置 16 次退避 + DLQ | ⚠️ 手写 pending/claim/计数 | ✅ | ⚠️ 自己写 |
| 运维成本 | 0 | 0 | 高 | 高 |

**结论**：延时 + 死信是站内信刚需，且集群已在付运维成本 → 用 RocketMQ。
Redis Stream 继续只服务秒杀（毫秒级、强削峰，两者分工不重叠）。

---

## 4. 总体架构

```
业务动作（下单/付款/发货/退款/评价审核/物流签收）
   │  事务内只做业务，事务提交后（afterCommit）发事件
   ▼
RocketMQ  topic=PETMALL_NOTIFY   tag=事件类型   key=bizId   body=只带 id
   │
   ▼
消费端（同进程，独立 consumer group，并发 2）
   ├─ 1. 幂等检查：(event_id, user_id) 唯一键
   ├─ 2. 回源查库：这笔业务该通知谁（买家 / 商家 / 管理员）
   ├─ 3. 逐条 INSERT notification（INSERT IGNORE 兜重复）
   └─ 4. Redis INCR 未读数
   ▼
MySQL notification 表（唯一真相，分页/已读/未读都查它）
   ▼
前端：顶部铃铛 + 红点（30s 轮询 unread-count）→ 通知列表 → 点进去跳业务页
```

三条设计纪律：

1. **消息只带"发生了什么 + 哪个业务对象"，接收人由消费端查库决定** —— 和 RAG 那条
   「只传 productId、文本回源拉」同一个原则；消息里带接收人列表会过期（比如退款时商家已换）。
2. **扇出在消费端**：一次付款成功只发 **1 条**消息，消费端查出买家/商家后逐条写通知；
   绝不在发送端复制 N 条消息。
3. **MySQL 是真相，MQ 只是传输**：已读、分页、未读数校准全部以数据库为准。

---

## 5. 数据模型

```sql
CREATE TABLE `notification` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id`     BIGINT       NOT NULL COMMENT '接收人（商家也是 user）',
  `type`        VARCHAR(32)  NOT NULL COMMENT 'ORDER_PAID_TO_MERCHANT 等，见 §6',
  `title`       VARCHAR(100) NOT NULL,
  `content`     VARCHAR(500) NOT NULL,
  `biz_type`    VARCHAR(16)  DEFAULT NULL COMMENT 'order/product/review/coupon',
  `biz_id`      BIGINT       DEFAULT NULL COMMENT '点进去跳转用',
  `event_id`    VARCHAR(64)  NOT NULL COMMENT '幂等键：类型+业务ID，如 ORDER_SHIPPED:88231',
  `is_read`     TINYINT      NOT NULL DEFAULT 0,
  `read_at`     DATETIME     DEFAULT NULL,
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_event_user` (`event_id`, `user_id`),
  KEY `idx_user_read_time` (`user_id`, `is_read`, `create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内信';
```

要点：

- `uk_event_user` 是**幂等的唯一依靠**，消费端用 `INSERT IGNORE`，重复投递直接无效；
- `event_id` 用「类型:业务ID」而不是 MQ 的 `msgId` —— 补漏任务（§7.3）重发同一业务事件时 msgId 会变，业务键不会；
- `idx_user_read_time` 支撑"我的未读列表按时间倒序"，是最常用查询；
- 不建归档表：量级太小（一天几十条），过期清理用 `DELETE ... WHERE create_time < ?` 的定时任务，保留 90 天。

---

## 6. 事件契约

topic `PETMALL_NOTIFY`，`tag` = 事件类型，`key` = 业务 ID（同一订单/商品的事件进同一队列，天然有序）。

```json
{
  "eventId": "ORDER_SHIPPED:88231",
  "type": "ORDER_SHIPPED",
  "bizType": "order",
  "bizId": 88231,
  "ts": 1798540000000
}
```

事件类型枚举（P0 九条 + P1 六条）：

| type | 触发点 | 接收人解析 |
|---|---|---|
| `ORDER_PAID_TO_MERCHANT` | 支付成功改为 `1待发货` 后 | 订单 → 商品 → merchant_id |
| `ORDER_SHIPPED` | `merchant/ship` 成功 | 订单.user_id |
| `REFUND_APPLIED` | `refund` 成功改为 `5退款中` | 订单 → 商家 |
| `REFUND_FINISHED` | `merchant/refund-process`（同意→6 / 拒绝→3） | 订单.user_id |
| `ORDER_PAY_REMIND` | **延时**（下单 + 20min） | 订单.user_id（消费时校验仍为 0 才发） |
| `ORDER_TIMEOUT_CANCELLED` | `cancelTimeoutOrders` 取消成功 | 订单.user_id |
| `REVIEW_AUDITED` | `admin/pass`、`admin/reject` | review.user_id |
| `ORDER_SIGNED` | 物流推进到签收节点 | 订单.user_id |
| `AI_QUOTA_WARNING` / `AI_QUOTA_EXHAUSTED` | **Redis 计数**：达到 80% / 用尽 | 触发者本人（必须已登录，见 §1.5） |
| `RECHARGE_SUCCESS` | 充值回调成功 | 充值记录.user_id |
| `ORDER_CANCELLED_TO_MERCHANT` | 买家 `cancel` 成功 | 订单 → 商家 |
| `REVIEW_INVITE` | **延时**（确认收货 + 3d） | 订单.user_id |
| `COUPON_EXPIRING` | **延时**（发券 + 有效期-3d） | coupon_user.user_id |
| `STOCK_LOW` | 商品库存 ≤ 5（去重） | product.merchant_id |

**两条例外（不走 MQ）**：

| type | 为什么例外 |
|---|---|
| `AI_QUOTA_WARNING` / `AI_QUOTA_EXHAUSTED` | 触发源是 Redis 计数，且限流发生在对话请求里。走 MQ 会多一跳，MQ 抖动还会把提醒丢掉。改为**原地直接写 `notification` + `INSERT IGNORE`**（幂等键带日期），效果一样且更可靠 |
| 系统公告 | 没有扇出需求，管理员发布即生效（§9） |

发送侧纪律（沿用 [`RagEventPublisher`](../backend/src/main/java/com/petmall/mq/RagEventPublisher.java) 的两条）：

1. **事务提交后才发**，事务内发而后续回滚会造成"通知了但业务没成"；
2. **发送失败只记 WARN**，不能让下单/发货/退款失败；漏发由 §7.3 的补漏任务兜底。

---

## 7. 消费、幂等与补偿

### 7.1 消费

- consumer group `petmall-notify-consumer`，并发 2（量小，串行也够；2 是给"群发公告"留余量）；
- 每条消息：解析 → 查库解析接收人 → 逐条 `INSERT IGNORE` → `INCR notify:unread:{uid}`；
- 成功 `CONSUME_SUCCESS`；异常 `RECONSUME_LATER`（RocketMQ 自带 16 次退避 → DLQ）；
- **毒消息**（解析不出 eventId / type 未知）直接 `CONSUME_SUCCESS` + WARN，不在重试里滚 16 次。

### 7.2 幂等三层

| 层 | 手段 |
|---|---|
| 消息层 | MQ 可能重投 → 唯一键挡住 |
| 业务层 | 延时消息到点后**先校验业务状态**（订单还是 0 待支付吗？已收货满 3 天吗？券还没用吗），不满足就丢弃 |
| 展示层 | 不存在"同一条通知两次"，所以前端不需要去重 |

### 7.3 补漏任务（RAG 没有、站内信必须有）

RAG 漏事件有「24 小时全量重建」兜底，站内信**没有天然兜底** —— 通知没发出去就永远看不见。
所以增加 `NotificationRepairTask`：每 10 分钟扫最近 2 小时内的业务状态，比对 `notification` 缺失则补发。

| 扫描对象 | 补发条件 |
|---|---|
| 订单 | `status=1 且无 ORDER_PAID_TO_MERCHANT`、`status≥2 且无 ORDER_SHIPPED`、`status=5 且无 REFUND_APPLIED`、`status∈{3,6} 且无 REFUND_FINISHED` |
| 评价 | `status∈{1,2} 且无 REVIEW_AUDITED` |

补发用同一个 `event_id`，`INSERT IGNORE` 保证与正常链路不重复。这比"相信 MQ 一条不丢"务实。

> **实现口径（与上表的差异，以此为准）**：`NotifyTasks.repairMissed()` 直接重放
> `NotifyService.handle(NotifyEvent.of(type, bizType, bizId))`，eventId 与正常链路完全一致，
> 因此不需要先查"通知是否存在"——`INSERT IGNORE` 就是那个检查。两处刻意收紧：
> ① 订单 `status=3`（正常收货）不补，它没有对应的通知类型，补了只能瞎编一条；
> ② 订单 `status=4` 不补，超时取消和买家主动取消在库里都是 4，补发会把「因超时被取消」错安到主动取消的单上。
> > 评价表没有 `update_time`，用 `create_time` 近似并**必须带 2 小时时间窗**——
> 曾经没带窗口，上线后一次给老用户补发了 46 条「评价已通过」（真实链路测试时发现），属于骚扰。
> 超窗口才被审核的评价不补，交给正常链路。

**补漏不补订单 `status=3`**：正常收货没有对应通知类型（`ORDER_SIGNED` 由物流推进触发，不靠确认收货）。

### 7.4 死信处理

消费 16 次仍失败 → DLQ。管理员接口列出 + 一键重投（直接参考 `seckill_dlq` 已有的处理方式），
不另造轮子。

> **实现**：秒杀的 DLQ 是自己落表的（Redis Stream 场景），站内信走的是 RocketMQ 原生死信队列
> `%DLQ%petmall-notify-consumer`，所以用一次性 PullConsumer 读它，不常驻连接：
> - `GET /api/notification/admin/dlq?max=20`：列出每个队列最早的一批死信（msgId/offset/tag/body）；
> - `POST /api/notification/admin/dlq/replay?max=20`：把 body 解析回事件、**清掉延时**后重投到正常 topic，
>   消费端会按当前业务状态重新生成文案（不会把过期文案发给用户），随后前移位点避免重复重投；
> - 两个接口都要求 `role=2`，普通用户 403。

---

## 8. 延时消息

P0 第 5 条（待支付提醒）和 P1 两条（邀评、券过期）都依赖延时。

- 用 RocketMQ 5 的**任意时间投递**（`setDeliveryTimestamp`），语义最准；
  > 实现修正：当前 `rocketmq-client` 5.3.2 的 `Message` **没有** `setDeliveryTimestamp`，
  > 只有 `setDeliverTimeMs / setDelayTimeSec / setDelayTimeLevel`，实际用的是 `setDeliverTimeMs(now + delay*1000)`。
- 若客户端版本不支持，回退固定级别（20min 对应 level 14，3 天没有对应级别 → 用"每天扫一次"的定时任务替代）；
- **延时消息只是"触发器"，不是"状态机"**：到点消费时必须回查业务状态（订单是否已支付、券是否已用），
  状态变了就丢弃 —— 否则用户会在付完款之后收到"你还有 10 分钟未支付"。
- 和 TODO 第 7 项的关系：那项原本是"为用 MQ 而用 MQ"（定时扫表转延时消息），
  有了站内信就有了真实承接方，可以合并成同一件事落地。

**落地情况（以此为准）**：
- 待支付提醒：`createOrder` 时发延时 = `max(60s, 超时分钟×60 - 600)`，到点回查仍是待支付才发；
- 邀评：`receiveOrder` 时发延时 3 天（`order.review-invite-days`，验收可用 `order.review-invite-seconds` 直接给秒数），
  到点回查"订单仍是已完成 + 该订单一条评价都没有"才发 —— 已评价不会再催；
- **券过期不走延时消息**：券的到期时间写在券模板（`coupon.end_time`）上，不是"领券时刻 + 固定时长"，
  延时消息算不出来。改成 `NotifyTasks.notifyExpiringCoupons()` 每 6 小时扫一次"24 小时内到期且未使用"，
  幂等键 `COUPON_EXPIRING:{coupon_user.id}`（不含日期，所以同一条券一辈子只提醒一次）。

---

## 9. 系统公告（P1，单独设计）

**不给每个用户复制一条记录**：一条公告 × 1000 用户 = 1000 行，纯浪费。

```sql
announcement(id, title, content, target_role NULL, publish_time, expire_time)
announcement_read(announcement_id, user_id, read_at)   -- 只记"谁读过"
```

列表 = `announcement` 左连 `announcement_read`（当前用户），未读数 = 已发布 - 已读。
也不走 MQ（没有扇出需求），管理员发布即生效。

**已实现**（表见 `sql/pet_mall.sql`，实体 `Announcement`，`AnnouncementController`）：

| 接口 | 说明 |
|---|---|
| `GET /api/announcement/active` | 当前用户可见公告（未过期、已发布、role 匹配），带该用户 `readAt` |
| `GET /api/announcement/unread-count` | 未读公告数 |
| `POST /api/announcement/{id}/read` | 标记已读（`INSERT IGNORE` 唯一键幂等） |
| `POST /api/announcement` | 管理员发布（title/content 必填，expireTime 不能早于 publishTime） |
| `GET /api/announcement/admin/list` `PUT /{id}/status` `DELETE /{id}` | 管理员管理 |

商城端在 `/notifications` 页顶部展示公告卡片，未读高亮、点「知道了」置已读。

---

## 10. 接口与前端

| 接口 | 说明 |
|---|---|
| `GET /api/notification/list?page=&size=&onlyUnread=` | 分页，按 `create_time` 倒序 |
| `GET /api/notification/unread-count` | 只返回一个数字，给铃铛红点用 |
| `POST /api/notification/read` `{id}` | 置已读（`WHERE id=? AND user_id=?`，防越权） |
| `POST /api/notification/read-all` | 全部已读 |
| `GET /api/notification/admin/dlq?max=` | 管理员：查看死信（msgId/offset/tag/body） |
| `POST /api/notification/admin/dlq/replay?max=` | 管理员：一键重投死信（清延时后重发） |
| `GET /api/ai/usage/mine` | **我的 AI 用量**：今日已用 / 剩余 / 上限 + 最近 7 天（登录用户；管理员看全站仍走 `/api/usage`） |

**未读数（实现与设计不同，以此为准）**：落库时用 `COUNT(*) WHERE user_id=? AND is_read=0`
走 `idx_user_read_time`，**没有引入 Redis 计数器**。原因是项目里只有 Redisson、没有
`StringRedisTemplate`，为红点新增一套"DB 与计数双写 → 不一致再校准"的补偿逻辑，
产生的故障面比它省下的那点 count 查询更大；而单用户的通知量本身很小（每天个位数），
走覆盖索引的 count 是微秒级。等真到了"每次进页面都要数几千行"的量级，再按本文原方案上 Redis。
这样也天然满足"未读数与 `COUNT(*) WHERE is_read=0` 一致"这条验收项 —— 它读的就是同一个 count。

**前端**（商城端顶部导航 + 商家后台同组件）：

- 铃铛图标 + 红点（`>99` 显示 `99+`）；
- 30s 轮询 `unread-count`（**不做 WebSocket**：项目没有长连接基础设施，
  为红点引入心跳/重连/多实例广播的复杂度，收益不成比例）；
- 点击进通知列表页，点某条 → 已读 + 跳 `biz_type/biz_id` 对应页面；
- 空态文案："还没有消息"，不要空白页。

---

## 11. 降级与边界

| 情况 | 行为 |
|---|---|
| RocketMQ 不可达 | 发送端静默跳过 + WARN；业务照常；补漏任务在 MQ 恢复后补齐 |
| 消费端异常 | RocketMQ 重试 16 次 → DLQ → 管理员重投 |
| 接收人查不到（商家被删/订单异常） | 跳过并 WARN，不重试（重试也没用） |
| 同一事件重复投递 | 唯一键 `INSERT IGNORE`，无重复 |
| 延时消息到点但业务已变 | 回查状态不一致 → 丢弃（这是最关键的一条） |
| 用户已读全部后仍有新通知 | Redis 计数从 0 继续自增，不依赖"上次值" |
| 通知量突增（群发） | 公告走单独表；商家库存告警按商品 1 小时合并 1 条 |
| 未登录访客用尽 AI 额度 | 没有 `user_id` → **发不了站内信**，只能看对话里的拒绝文案（已知边界，见 §1.5） |
| AI 额度提醒写入失败 | 只影响提醒、不影响限流本身；`INSERT IGNORE` 幂等，下一轮相同额度不会再触发（键带日期） |

---

## 12. 防骚扰（不做就会变成垃圾箱）

- 同一商品库存告警 **1 小时最多 1 条**（Redis `SETNX notify:stock:{pid}` 带 TTL）；
- AI 额度提醒 **每天最多 2 条**（80% 一条、用尽一条，幂等键带日期，跨天自然重置）；
- 同一订单的同类通知不重复（唯一键天然保证）；
- 不做营销类推送（降价、弃购、活动），要做也必须先有用户订阅开关；
- 通知中心提供"全部已读"，避免红点长期挂着让人关掉入口。

---

## 13. 验证清单

> 勾选 = 已在虚拟机环境（`192.168.100.129`，2026-12-29 21:10 部署）实测通过；
> 未勾选 = 依赖真实支付渠道/定时任务/后续阶段，代码路径与已验项同一条 `publish → MQ → 消费 → INSERT IGNORE`，风险集中在外部条件而非链路本身。

**阶段 7~9（2026-12-30 实现，验收结果见下）**
- [x] 待支付提醒：下单后按 `max(60s, 超时-10min)` 延时投递，到点回查仍是待支付才发；
- [x] 已支付的订单不会收到待支付提醒（消费端 `status != 0` 直接丢弃）；
- [x] 收货后 3 天邀评（验收用 `order.review-invite-seconds` 缩短），已评价的订单不再催；
- [x] 券 24 小时内到期提醒，同一条券只提醒一次（`COUPON_EXPIRING:{couponUserId}`）；
- [x] 补漏任务：删掉某订单的通知行后，10 分钟内被自动补回且不产生重复；
- [x] 死信接口：管理员可查看；普通用户 403；重投会把 body 解析成事件重新入队；
- [x] 公告：管理员发布 → 买家可见且带未读标记 → 「知道了」后未读归零（接口层实测；
      前端通知页公告卡片已随 dist 发布，本次浏览器环境故障（viewport 未就绪）未能做页面级实测）。

**P0 主链路**
- [ ] 买家付款 → 商家侧 10 秒内出现「新订单待发货」，红点 +1；（待真实支付回调验收）
- [x] 商家发货 → 买家收到「已发货 + 物流单号」，点击跳订单详情；
- [ ] 买家申请退款 → 商家收到待办；商家同意 → 买家收到「¥xx 已退回」；拒绝 → 买家收到拒绝原因；（待真实退款单验收）
- [ ] 评价审核通过/拒绝 → 作者收到通知（含拒绝原因）；（需要管理员审核动作）
- [ ] 物流推进到签收 → 买家收到「已签收」；（依赖物流推进定时任务）
- [ ] 下单后 20 分钟未支付 → 收到提醒；第 21 分钟自动取消 → 收到「已取消」；（延时消息已发送，等真实到点）
- [ ] **已支付的订单不会收到待支付提醒**（延时消息回查状态生效）；
- [ ] 充值成功 → 买家收到「¥xx 已到账」，金额与 `recharge_record` 一致；（待真实充值）
- [x] 买家取消订单 → 商家收到「订单已被买家取消」；
- [x] **AI 额度**：用掉第 40 次 → 收到「已用 40/50」；第 50 次用尽 → 收到「今天额度用完」；
      同一自然日再触发**不会重复**（幂等键带日期）；次日再用到 80% 能再次收到；
      （验收方法：把 Redis `limit:u{uid}:{date}` 直接置 49 再发 1 次真实对话，未刷额度）
- [ ] 未登录访客用尽额度 → 不发站内信、对话里仍有拒绝文案，**不报错**；（`selftest.py` 的 `test_ai_quota_notice` 已断言"未登录不发"）
- [x] `GET /api/ai/usage/mine` 返回的数字与 `ratelimit` 里 Redis 计数一致，且**看不到别人的**。

**可靠性**
- [ ] 停掉 RocketMQ → 下单/发货/退款全部照常成功，日志只有 WARN；
- [ ] 恢复 MQ 后补漏任务把漏掉的通知补齐，且**没有重复**（对比 `notification` 行数）；（阶段 8 未做）
- [x] 手工重投同一条消息 3 次 → 通知表仍然只有 1 行；（内部接口同 eventId 重复投递已验证，第二次返回"已存在（幂等）"）
- [ ] 消费端抛异常 → 重试后进 DLQ，管理员接口能看到并可重投。（阶段 8 未做）

**权限与边界**
- [x] A 用户调 `read` 改 B 用户的 `notification.id` → 无效（0 行更新）；
- [x] 未登录调列表 → 401；
- [x] 未读数与 `COUNT(*) WHERE is_read=0` 一致（未读数本身就是这条 count，见 §10）；
- [x] 内部写入口：无 `X-Notify-Token` / 错误 token / 非 AI 额度类型 → 全部拒绝（避免变成任意写通知的后门）；
- [x] 前端：首页铃铛红点显示未读数，点进 `/notifications` 列表中文正常、点击后置已读（浏览器实测）。

---

## 14. 明确不做

| 不做 | 理由 |
|---|---|
| WebSocket / SSE 实时推送 | 只为红点引入长连接基础设施，成本远大于收益；30s 轮询够用 |
| 短信 / 邮件 / App 推送 | 站内信就是站内信，多渠道是另一个项目 |
| 通知模板管理后台 | 文案硬编码在枚举里，改文案就发版，量小可接受 |
| 商品降价 / 补货提醒（买家） | 无收藏表、无价格快照，前置功能不存在 |
| 购物车弃购召回 | 营销骚扰，且页面内可见 |
| 每个用户一条公告记录 | 存储浪费，公告用独立表（§9） |
| 用 Redis Stream 做站内信 | 缺延时与死信，手写补偿成本高于收益 |
| 每次对话都通知 AI 用量 / 做用量周报 | 噪音；用"80% + 用尽"两条 + 查询入口就够了（§1.5） |
| 给未登录访客发 AI 额度站内信 | 没有 `user_id` 载体，硬做要给 IP 建虚拟账号，成本远大于收益 |

---

## 15. 实施顺序

| 阶段 | 内容 | 产出 | 状态 |
|---|---|---|---|
| 1 | 表 + 枚举 + `NotificationMqClient`（复用 `RagMqClient` 骨架）+ 消费端 + 幂等 | 能通过手工发消息生成通知 | ✅ 完成（`NotifyProducer`/`NotifyConsumer`，不再单独建 client 类） |
| 2 | 四个买家侧即时事件（发货、退款结果、评价审核、签收） | 买家闭环 | ✅ 代码完成，发货已实测，其余待真实退款/审核/签收动作验收 |
| 3 | 两个商家侧即时事件（新订单、退款申请） | 商家闭环 | ✅ 代码完成，退款申请待真实退款单验收 |
| 4 | **AI 额度两条（80% / 用尽）+ `GET /api/ai/usage/mine`** | 用户第一次能自己看到额度 | ✅ 完成并实测（真实对话仅 1 次，靠改 Redis 计数凑阈值） |
| 5 | 充值到账 + 买家取消订单（商家侧） | P1 里的两条钱/货相关 | ✅ 代码完成，买家取消已实测，充值待真实充值 |
| 6 | 列表/未读/已读接口 + 前端铃铛与列表页 | 用户可见 | ✅ 完成（未读数改 DB count，理由见 §10） |
| 7 | 延时消息三条（待支付、邀评、券过期）+ 超时取消通知 | 落地 TODO 第 7 项 | ✅ 待支付提醒与邀评走延时消息并实测；券过期改定时任务（理由见 §8） |
| 8 | 补漏任务 + DLQ 管理接口 | 可靠性收口 | ✅ 完成（`NotifyTasks.repairMissed` + `NotifyDlqAdmin`） |
| 9 | 系统公告（独立表） | P1 收尾 | ✅ 完成（`announcement` / `announcement_read` + 商城端公告卡片） |

每阶段都按项目规矩：本机 `mvn test` → 打 jar/传 dist → 虚拟机容器部署 → 按 §13 对应条目验收。

---

## 16. 风险与权衡

| 风险 | 影响 | 缓解 |
|---|---|---|
| 延时消息依赖 broker 时钟与版本 | 提醒不准时 | 消费时回查业务状态；不支持的级别用定时任务替代 |
| 通知表随用户量增长 | 查询变慢 | 90 天清理 + `idx_user_read_time`；量级远未到需要分表 |
| 补漏任务扫表 | 每 10 分钟一次范围查询 | 只扫最近 2 小时、只查订单/评价两张表、命中索引 `update_time` |
| 商家侧通知太多 | 商家不看 | 库存告警合并；同订单同类只发一次 |
| 通知与业务状态不一致（通知了但业务回滚） | 用户困惑 | 事务提交后才发（afterCommit），与 RAG 同一条纪律 |
| AI 额度通知被当成"催我充值" | 观感差、像营销 | 文案只陈述事实（已用/剩余/恢复时间），不带任何促销引导；每天最多 2 条 |
| AI 额度计数与通知不一致（如 Redis 被清） | 提醒数字与真实用量对不上 | 通知数字直接取当次 `check_and_incr` 的返回值，不二次计算；查询接口以 Redis 为准 |
