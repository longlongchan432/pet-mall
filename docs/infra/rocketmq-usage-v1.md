# RocketMQ 使用总览（v1）

> 整理时间：2026-12-31。汇总项目当前全部 RocketMQ 使用场景：链路分析 + 真实链路测试数据。
> 三条链路共用同一套集群，各自独立 topic + 消费组，互不拖累。

## 0. 集群概况

| 项 | 值 |
|---|---|
| 版本 | RocketMQ 5.3.0（apache/rocketmq 官方镜像，容器部署） |
| 拓扑 | 2 主 2 从：`rmqbroker-a` / `rmqbroker-b-s`（`192.168.100.129` / `.132`）+ `rmqnamesrv` + `rmqdashboard` |
| NameServer | `192.168.100.129:9876;192.168.100.132:9876`（环境变量 `ROCKETMQ_NAME_SERVER` 可覆盖） |
| 业务 topic | `PETMALL_RAG_INDEX`（RAG 增量索引）、`PETMALL_NOTIFY`（站内信）、`PETMALL_TASK`（延时任务） |
| 客户端 | 后端 Java 原生 `DefaultMQProducer`/`DefaultMQPushConsumer`（JDK8 + remoting 协议）；AI 服务不直连 MQ，由后端消费后 HTTP 调它 |
| 定时消息 | RocketMQ 5 定时消息：`msg.setDeliverTimeMs(绝对投递时间)`，三条链路的延时能力都来自这一个 API |

> 踩坑记录（排障时先想到这两条，少绕弯路）：
> ① 定时消息**投递时刻才建 key 索引**——未到期时 `queryMsgByKey` 查不到属正常，别当成没发出去；
> ② `mqadmin sendMessage -p` 传的是**消息体本身**而不是文件路径，传路径会让 fastjson 报 `invalid comment`。

---

## 1. 链路一：RAG 知识库增量索引（`PETMALL_RAG_INDEX`）

设计文档：[rag-event-index-v1.md](../ai/rag-event-index-v1.md)（TODO 第 6 项，2026-12-29 完成）

### 1.1 链路分析

```
商家改商品/上下架/评价过审/删评
   → RagEventPublisher 投 {productId | reviewId}（只传 ID，文本回源拉）
   → 后端 RagIndexConsumer 消费
   → HTTP 调 AI 服务 POST /api/rag/index（带内部 token，无 token 401）
   → AI 重建该商品/评价的 chunk → 写 Milvus
```

- **解决什么**：新商品在全量重建（6 小时一轮）前搜不到；改 1 条却全量重算 278 条的浪费。
- **失败路径**：消费失败 `RECONSUME_LATER` → 退避重试 16 次 → `%DLQ%`；AI 服务挂了消息自动重试补消费；
  MQ 不可达只 WARN、启动不 crash；毒消息直接吞，不进 DLQ 空转。
- **兜底**：6 小时全量重建，事件丢了最坏延后一轮。

### 1.2 测试数据（2026-12-29，`.129` 七容器 + 2 主 2 从集群实测）

| 场景 | 结果 |
|---|---|
| 改商品描述 | 8 秒内 `rag_search` 命中新描述（score 0.8778 / 0.9218），积压 diff=0 |
| 商品下架 | 8 秒内不再被召回；还原描述后旧标记不再命中 |
| 停 `petmall-ai` 再改商品 | 仍 166ms 成功；恢复后消息自动补消费 |
| namesrv 写错地址（`127.0.0.1:9876`） | 只 WARN 降级，应用正常 Started，不 crash loop |
| 非法消息体 `garbage-not-json` | WARN 丢弃、不进 DLQ、积压 diff=0 |
| 评价全链路 | 已完成订单提交评价（自动过审）→ 8 秒内 Milvus 出现 `doc_id=r-186`（命中 0.7854）；管理员删除 → 8 秒内消失 |
| 内部接口鉴权 | 无 token 从宿主机 curl `:8082/api/rag/index` → 401 |

---

## 2. 链路二：站内信事件（`PETMALL_NOTIFY`）

设计文档：[in-site-notification-v1.md](../trade/in-site-notification-v1.md)（TODO 第 10 项，2026-12-30 全部完成）

### 2.1 链路分析

```
业务代码 notifyService.publish / publishDelay
   → NotifyProducer（即时，或 setDeliverTimeMs 定时消息）
   → NotifyConsumer → NotifyService.handle
   → 回源查库解析接收人 + 生成文案 → INSERT IGNORE 写 notification
     （唯一键 uk_event_user(event_id, user_id) 幂等）
   → 买家 / 商家 / 管理员三端轮询铃铛
```

- **事件三类**：
  - 即时：付款→商家、发货、退款申请/结果、评价审核、评价被删、充值到账、支付异常、签收、取消、库存告警…；
  - 延时：待支付提醒（`max(60s, 超时-10min)`）、收货 3 天邀评；
  - 不走 MQ 直写：AI 额度提醒（80%/用尽，幂等键带日期）、补漏任务。
- **可靠性三件套**：`event_id` 业务幂等键（不依赖 MQ 原生 msgId）；
  `NotifyTasks.repairMissed` 每 10 分钟补扫**最近 2 小时**（必须有时间窗，见 2.2 教训）；
  死信管理 `NotifyDlqAdmin`（管理员查看/一键重投 `%DLQ%petmall-notify-consumer`，固定管理组 + 位点 persist）。

### 2.2 测试数据（2026-12-30，真实用户赵四 id=7 走完整业务链路）

| 场景 | 数据 |
|---|---|
| 付款→商家 | 订单 734 触发 `ORDER_PAID_TO_MERCHANT:734`，红点 +1 |
| 退款 | 735 同意退款 ¥15 已退回余额；734 拒绝→买家收「退款未通过…恢复为待收货」 |
| 评价审核 | 190 通过 / 189 拒绝，文案带商品名（「清宵的袜子」「小型犬猫咪碗」） |
| 物流签收 | 订单 738 轨迹时间提前 + 重启触发，`ORDER_SIGNED:738` 落库 |
| 支付异常 | 通知 345 指向 admin（`PT_TEST_ANOMALY4` / ¥88.00） |
| 充值到账 | 真实支付宝沙箱付款 ¥1 → 余额到账 + 「¥1.00 已到账」通知 |
| 幂等 | 同 eventId 重投 3 次仍只有 1 行 |
| DLQ | 注入 2 条真实死信 → 查看 2 → 重投 2 → 再列 0（位点持久化生效） |
| MQ 降级 | 不可达 namesrv 重启：下单 + 支付照常成功，日志仅 WARN |
| 恢复补漏 | 恢复地址后补漏任务补出 `ORDER_PAID_TO_MERCHANT:738`，无重复 |
| **教训** | 补漏任务不设时间窗 → 历史存量评价被批量重发 46 条刷屏，修复为只扫最近 2 小时 |

---

## 3. 链路三：延时任务（`PETMALL_TASK`）

设计依据：[TODO.md 第 7 项](../TODO.md)（2026-12-31 完成），代码在 `com.petmall.task` 包

### 3.1 链路分析

```
① 订单超时取消：下单投"支付超时"时刻定时消息
     → 消费端 cancelTimeoutOrder（cancelIfUnpaid 条件更新抢"取消权"，回补库存/关支付宝单/通知）
② 支付/充值查单补偿：支付单/充值单创建后投 30s/1m/2m/5m/10m 退避链
     → 消费端回源查最新状态：已支付/已取消/已转异常 → 终止；
       仍未支付且链没跑完 → 自投下一跳；跑完仍未支付 → 交给降频扫表
③ 物流节点推进：发货建单投第 1 跳（+6h）
     → 消费端推进该节点并自投下一跳；末节点签收运单 + 发 ORDER_SIGNED
```

- **为什么独立 topic**：这条链路碰资金/库存，与站内信混用会让一边失败重试拖累另一边，排障也分不清谁的积压。
- **扫表兜底只降频不删除**（消息是快路径、扫表是最终兜底）：
  超时取消 60s→10min（`order.pay.fallback-scan-ms`）、订单查查 30s→10min（`alipay.reconcile-scan-ms`）、
  充值查查→10min（`recharge.reconcile-scan-ms`，该方法此前无任何调度入口，本次首次接上定时）、
  物流推进 30min→1h（`logistics.advance-scan-ms`）；`petmall.task.enabled=false` 可整体回退纯扫表。
- **幂等**：全部靠条件更新（`WHERE status=0` 影响行数 0 即跳过），消息重投 / 消费端与扫表并发都安全。

### 3.2 测试数据（2026-12-31 实测，临时超时 2 分钟环境，数据已清理）

| 场景 | 数据 |
|---|---|
| 超时取消 | 订单 739/740/741 均在创建 +120s 整被消息取消（09:35:40/09:35:41/09:39:59；扫表已降为 10min，不可能是它触发），库存回补、`ORDER_TIMEOUT_CANCELLED` 通知落库，误差 ~1s |
| 查单链终止 | 支付单 121 三跳后，step2 发现订单已被超时取消 → 正确终止不再续跳 |
| 查单链跑满 | 充值单 50（¥100）5 跳准点触发（+30/60/120/300/600s，误差 <1s），第 5 跳后自终止、无第 6 跳 |
| 物流节点 | 订单 742（¥15 余额支付 + merchant1 以 YTO 发货）注入 step1/step4 → 节点准点推进、末节点签收运单并落 `ORDER_SIGNED:742` |
| 幂等 | 重复超时消息对已取消订单条件更新 0 行，直接跳过不重复取消/通知 |
| 消费失败 | 畸形 body 消息按 10s/30s/1m/2m 退避重试（耗尽后进 `%DLQ%petmall-task-consumer`，与站内信 DLQ 同一机制） |
| 积压 | `consumerProgress` Diff Total = 0 |
| 延时精度 | 全部实测误差 <1s，满足验收红线 <5s |

---

## 4. 三条链路的共同纪律

1. **消息只带「发生了什么 + 哪个业务对象」**（事件标识 + 业务 ID），消费端回源查最新状态再动作——
   消息在队列里躺多久都不会做出过期决定。
2. **MQ 是快路径，不是唯一路径**：RAG 靠全量重建兜底、站内信靠补漏任务兜底、延时任务靠降频扫表兜底。
   发送失败永远只 WARN，绝不反压下单/支付主流程。
3. **幂等靠业务唯一键 / 条件更新**（`uk_event_user`、`WHERE status=0`），不依赖 MQ 原生去重。
4. **毒消息直接吞**：结构非法的消息 WARN 后丢弃，不在重试里滚 16 次再进 DLQ；
   真正的消费异常才走重试 → 死信，死信有管理入口（站内信已有查看/重投接口）。
5. **集群不可达一律「降级 + 定时重连」**：启动失败不抛异常、不把 Spring 上下文拖死，
   与 Redis / OSS / 短信的「故障降级不阻断」口径一致。
