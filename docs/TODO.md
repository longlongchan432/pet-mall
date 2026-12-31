# 待办清单（2026-12-03）

> 按确认顺序执行，每完成一项更新状态。

## 1. 前端商城秒杀页面 — ✅ 完成（2026-12-03）

- [x] 商品详情页展示秒杀信息（倒计时 / 名额 / 抢购按钮）
- [x] 抢购按钮：buy() → QUEUED → 轮询 result → 跳订单页
- [x] 修复 `/seckill/activities` 未登录 401（商品页要公开展示）
- [x] 本地编译 + 虚拟机容器部署，端到端验证通过

## 2. git 整理与提交 — ✅ 完成（2026-12-03）

- [x] 补 `.gitignore`：`admin/dist/`、`frontend/dist/`、`jmeter.log`、`jmx/*.csv`、`jmx/*.jtl`、`.vscode/`
- [x] 敏感文件（`.env`、`application-local.yml`、token CSV）已确认被忽略
- [x] 按主题分 5 个 commit：docs / backend / ai / web / chore
- [x] 工作区干净（`git status` 无输出）

## 3. 2000 并发 P99 超红线 — ✅ 已优化并达标（2026-12-03）

- [x] 快速拒绝（claim 存在 / 库存<=0 在碰 DB 前返回）+ 活动信息从 Redis 读
- [x] 重压测：QPS 213.9→481.6，成功请求 P99 2.700s→1.878s（达标），失败 P99 7.615s→2.633s
- [x] 数据 `jmx/result-2000-optimized.txt`（基线数据保留未覆盖），46 条单测全过

## 3c. Tomcat 线程数调优 — ✅ 已完成（2026-12-03）

- [x] `server.tomcat.threads.max` 200→400（环境变量可覆盖），部署后两轮压测
- [x] QPS 481.6→522~537、成功 P50 1.003s→0.42s、失败 P99 2.633s→1.9~2.1s
- [x] 数据 `jmx/result-2000-tomcat400.txt`，判定保留；网关层前置拒绝明确不做（理由见文档 §13）

## 3b. 2000 并发基线测量（历史记录） — ✅ 已完成

- [x] 隔离统计：QUEUED n=100 P99=2.700s；FAILED n=1900 P99=7.615s
- [x] 结论：**正确性通过，P99 未达 2s 红线**；200 并发 P99=1.409s 达标，
      安全上限约 200~1000 并发；2000 并发需进一步优化（令牌桶前置 / JWT 缓存 / 网关拒绝）
- [x] 数据 `jmx/result-2000-p99-isolated.txt`，未强行调优，如实记录性能边界

## 5. 秒杀价 + 端到端验收 — ✅ 完成（2026-12-03）

- [x] 活动表加 `seckill_price`，订单按秒杀价成交（瞬态覆盖价，不改订单表）
- [x] 管理端创建表单、活动列表、首页轮播、商品详情页都显示秒杀价
- [x] 端到端测试全链路通过（建活动→轮播→抢购→幂等→轮询→订单→监控→一致性）
- [x] 报告 `docs/perf/seckill-2026-12-03-e2e.md`，提交 `034ffec8` + 验收报告

## 4. JMeter CSV 0 采样 — ✅ 已修复（2026-12-03）

- [x] 根因：CSVDataSet 元素在本版 JMeter + 该 JMX 结构下导致 0 采样
- [x] 改用 **JSR223 预处理器**（Groovy 按线程号读 CSV 行设置 `${TOKEN}`）
- [x] 验证：3 线程冒烟测试通过；完整 2000 线程跑出 2000 请求、0 HTTP 错误
- [x] `jmx/seckill-2000.jmx` 现可一键复现（`jmeter -n -t ... -l ...`）

---

## 6. 商品/评价变更 → AI 知识库增量索引（RocketMQ 事件驱动） — ✅ 完成（2026-12-29）

> 设计文档：[`docs/ai/rag-event-index-v1.md`](ai/rag-event-index-v1.md)（含实测数据与踩坑）
> 背景：RAG 原来只在启动 + 每 6 小时全量重建（`ai-service/main.py`、`ai-service/rag.py#refresh_if_stale`），
> 新上架商品 / 新审核通过的评价最长 6 小时检索不到；且每次全量把 278 条 chunk 全部重新 embedding。

- [x] 后端引入 RocketMQ 客户端（原生 `rocketmq-client:5.3.2`，不用 starter——自动装配连不上会拖死启动），
      topic `PETMALL_RAG_INDEX`，key = productId
- [x] 本地与容器**共用同一份 name-server**（`192.168.100.129:9876;192.168.100.132:9876`），本机不装 MQ；
      集群不可达时只 warn 降级 + 60s 自动重连，不阻断后端启动（已用一次性容器实测）
- [x] 发布点复用现有 `invalidate("product")` 的位置：`ProductServiceImpl` 增/改/上下架/删 4 处
- [x] 发布点补评价侧：`ReviewController` 自动审核发布 + 管理员通过/拒绝/删除 4 处
- [x] 发送时机放在事务提交后（`TransactionSynchronization#afterCommit`），避免回滚后索引已更新
- [x] 后端消费者 `RagMqClient` → 调 AI 新增的 `POST /api/rag/index`（Python 不直连 RocketMQ，理由见文档 §2）
- [x] AI 侧增量接口：按 productId 重建该商品的 chunk 集，`delete(product_id==X)` + 重新 embedding + insert
- [x] 增量接口鉴权（`RAG_INDEX_TOKEN`，无 token 返回 401）；商品下架/删除时只删不建
      （`/product/public/{id}` 不按状态过滤，自己判 `status!=1`）
- [x] 全量重建保留但降频为 24h（`RAG_FULL_REBUILD_HOURS` 可调），失败 10 分钟重试
- [x] 失败链路：RocketMQ 重试 → `%DLQ%`；非法消息体直接 ACK 不进 DLQ；观测积压 `mqadmin consumerProgress`
- [x] 回归单测 113 条全绿（104 原有 + 9 新增）
- [x] 虚拟机 `docker compose up -d --build petmall-backend petmall-ai` 部署完成
- [x] 端到端：改描述 → 8 秒内 `rag_search` 命中（0.8778）；下架 → 8 秒内不再召回；
      停 AI 改商品 166ms 成功、恢复后自动补消费（0.9218）
- [x] 评价侧端到端：已完成订单提交评价（自动审核发布）→ 8 秒内 `doc_id=r-186` 进 Milvus、检索 0.7854；
      管理员删除 → 8 秒内该 doc_id 消失（测完已清理，不留测试评价）

## 7. 定时扫表 → RocketMQ 延时消息（三条链路） — ✅ 完成（2026-12-31）

> 只在第 6 项跑通、RocketMQ 接入链路稳定之后再动；这三条都碰资金/库存，**扫表兜底不能删，只能降频**。
>
> 实现：新增 `com.petmall.task` 包（`TaskProducer`/`TaskConsumer`/`TaskEvent`，
> 独立 topic `PETMALL_TASK` + group `petmall-task-consumer`，复用 2 主 2 从集群与
> NotifyProducer 同款"启动失败不抛、发送失败只 WARN、定时重连"骨架）。
> 刻意与站内信 `PETMALL_NOTIFY` 分开：这里碰资金/库存，一边失败重试不能拖累另一边。

- [x] **订单超时取消**：`OrderServiceImpl#cancelTimeoutOrders`（每 60s 扫 `status=0` 且超 30 分钟）
      → 下单后投 30min 延时消息，消费端复用现成的 `cancelIfUnpaid`（条件更新，幂等已在）；
      单条取消逻辑抽成 `cancelTimeoutOrder(orderId)`，消息与扫表共用（2026-12-31 实测：
      临时超时 2 分钟，订单 739/740/741 均在创建 +120s 整被消息取消（扫表已降为 10 分钟，
      不可能是扫表干的），库存回补、`ORDER_TIMEOUT_CANCELLED` 通知落库）
- [x] **支付/充值查单补偿**：`OrderServiceImpl#reconcilePendingAlipayOrders`（每 30s 扫最近 2 小时）、
      `RechargeServiceImpl#reconcilePendingRecharges` → 支付单创建后投 30s/1m/2m/5m/10m 退避重试；
      消费端回源查支付单/充值单最新状态，已支付/已取消/已转异常即终止链条（2026-12-31 实测：
      充值单 50 的链 step0→3 在 +30/60/120/300s 准点触发（误差 <1s）；
      支付单 121 的链在 step2 发现订单已被超时取消，正确终止）
- [x] **物流 5 节点推进**：`LogisticsServiceImpl#advanceTraces`（每 30min 一条全局 UPDATE）
      → 发货建单时投 5 条定时消息，逐节点推进并投下一条（2026-12-31 实测：
      向 broker 注入 step=1/step=4 消息，节点准点推进、末节点签收运单并落 `ORDER_SIGNED:742`；
      重复消息条件更新 0 行直接跳过。6h/18h 长延时与已验的 30s~300s 同一条
      `setDeliverTimeMs` 路径，链式自投由查单补偿链实测背书）
- [x] 三条各自的扫表任务降频（如 30min/10min）作为消息丢失的最终兜底：
      超时取消 60s→10min（`order.pay.fallback-scan-ms`）、订单查查 30s→10min（`alipay.reconcile-scan-ms`）、
      充值查查→10min 并**首次真正接上定时**（`recharge.reconcile-scan-ms`，此前该方法无任何调度入口）、
      物流推进 30min→1h（`logistics.advance-scan-ms`）；`petmall.task.enabled=false` 可整体回退纯扫表
- [x] 队列积压 / 消费失败 / 延时精度（误差 < 5s）三项验收：
      积压——`consumerProgress` Diff Total=0；消费失败——注入畸形 body 消息，
      实测按 10s/30s/1m/2m 退避重试（重试耗尽进 `%DLQ%petmall-task-consumer`，
      与站内信 DLQ 同一机制，上一轮已验证过查看/重投）；
      延时精度——超时取消 +120s、查单 +30/60/120/300s 全部误差 <1s
- [x] 明确不做：评价审核（纯 CPU 规则、毫秒级，异步化只会多一个"审核中"状态）、
      缓存失效（缓存本体在 Redis，一次 invalidate 全局生效，无广播需求）、
      短信验证码（用户同步等码）、AI 对话（SSE 请求-响应型）

---

## 8. 以图找同款 v2：视觉特征卡 + 向量召回 — ✅ 完成（2026-12-29）

> 设计文档：[`docs/ai/visual-product-match-v2.md`](ai/visual-product-match-v2.md)
> 触发：用户上传一张图，库里有一模一样的商品（`id=173`「狗狗雪糕」，用的就是这张 OSS 图），
> AI 却答"不属于宠物用品，所以找不到"。根因记录在 [`visual-product-match-v1.md` §7](ai/visual-product-match-v1.md)。
> 要害：v1 靠「文字粗筛」找候选，而这批商品名/描述与图片内容零关联；且"看第一眼不像宠物用品就拒答"
> 把真正想找货的用户挡在门外。
> 结果：特征卡 44 张全部生成、`source=image` chunk 166 条；**回归门禁通过**（发 173 的图 → 召回最高 0.95 →
> 精排只剩 173 → 卡片「狗狗雪糕 ¥500」）。落地时纠正了设计里的一条错误：`is_product_shot` **不能拦召回**
> （173 的图会被判成"不是商品照"，拦了就回到 v1），只能拦精排。

- [x] 新增 `ai-service/image_card.py`：特征卡 schema（固定枚举）+ `card_to_text()` 单一实现 + 单测
- [x] 商品图特征卡批量生成，按**图片 URL 去重**（166 商品只用到 44 张图）+ 本地缓存 `data/image_cards.json`
- [x] **前置数据动作**：39 张老图迁 OSS 并更新 `product.image`（在第 9 项里完成，实际 70 张）
- [x] `build_rag_index` 增加 `i-{pid}` chunk（`source=image`），Milvus schema 零改动
- [x] `rag.index_product` 增量补 image chunk（`chunks=6` 实测含图片卡，复用 `PETMALL_RAG_INDEX` 事件）
- [x] 新工具 `visual_search(features)`：本地 embedding + Milvus 检索 Top-8；弱图只回 Top-3 + `note`
- [x] 提示词改造：规则 13 收窄到纯文字提问；规则 29 重写（发图必走 `visual_search`，禁止前置拒答）
- [x] `selftest.py` 增补：枚举同源、特征卡文本一致、检索必须先于 `is_product_shot`
- [x] 虚拟机 `docker compose up -d --build petmall-ai` 部署 + 逐条验收（清单见设计文档 §11）
- [x] **回归门禁**：发 173 那张图 → 命中「狗狗雪糕 ¥500」，回答无"不属于宠物用品"

---

## 9. 图片存储统一到 OSS（删掉 local / sftp） — ✅ 完成（2026-12-29）

> 记录：[`docs/infra/oss-image-store-v1.md` §8](infra/oss-image-store-v1.md)。起因：三套实现 + 三条 URL 契约，
> 前端 8 处分流、两个 nginx 各挂一份共享目录；而且云端视觉模型取不到内网 `/upload/`，
> 「以图找同款」实际只覆盖 5/166 个商品（3%）。

- [x] 删 `LocalImageStore` / `SftpImageStore`，`OssImageStore` 成为唯一实现（去掉 `@ConditionalOnProperty`）
- [x] 凭据缺失行为反转：不再启动即失败，只 WARN + 上传时返回「未配置阿里云 OSS 凭据」
- [x] 删后端 `/upload/**` 直出、jsch 依赖、`file.storage`/`file.upload`/`file.sftp` 配置
- [x] 删两个 nginx 的 `/upload` location 与 deny 规则、compose 三份共享目录挂载
- [x] 前端 8 处 `getImageUrl` 简化成 `imagePath || '/images/default.jpg'`，dev 代理去掉 `/upload`
- [x] 70 张老图按同名 key 迁 OSS；虚拟机库 172 条、本机库 167 条、`sql/pet_mall.sql` 233 处引用全部改成 OSS URL
- [x] 回归 112 条单测全绿；容器部署后验证：上传返回 OSS URL 且可取回、老图商品正常显示、nginx 不再直出 `/upload`

---

## 10. 站内信 v1：事件驱动的站内通知 — ✅ 全部完成（2026-12-30）

> 设计文档：[`docs/trade/in-site-notification-v1.md`](trade/in-site-notification-v1.md)
> 起因：项目没有任何"服务端主动告知"的通道 —— 买家只能反复刷订单页看发货，商家靠人盯后台，
> 评价被拒没人知道，退款结果没有回执。
> 结论：用已在跑的 RocketMQ（延时 + 死信都是刚需），**扇出放消费端**，MySQL 存真相。
> 未读数实现改用 `COUNT(*) WHERE is_read=0`（项目只有 Redisson，不为红点引入双写计数），
> 与设计文档 §10 的差异已回写文档。
> 按代码盘点后 **P0 九条**：买家侧（已发货、退款结果、评价审核、已签收、待支付提醒、超时取消、
> **AI 用量 80%/用尽**）+ 商家侧（新订单待发货、买家申请退款）。
> AI 用量单独立论：限流已实现（`AI_RATE_LIMIT_DAILY=50`）却只有管理员能看 `/api/usage`，
> 用户被拦的那一刻才知道额度没了 —— 平台加的限制，就有义务告诉用户还剩多少，故列为 P0。
> P1：充值到账（买家）、订单被买家取消（商家）、收货后邀评、券将过期、库存告警、评价被删、公告。
> 顺带否决三件事：商品降价提醒（无收藏表/无价格快照）、购物车弃购提醒（页面可见，属骚扰）、
> 秒杀失败通知（失败是常态）。
> 虚拟机已部署并通过：MQ 双向量（发货→买家、买家取消→商家）实测落库；AI 额度两条（改 Redis 计数凑阈值，
> 只花 1 次真实对话）；内部写入口鉴权/白名单/幂等；未读数、已读、越权、未登录 401；前端铃铛红点与列表页。

- [x] 阶段 1：`notification` 表 + 事件枚举 + 生产者/消费者（复用 `RagMqClient` 骨架）+ 幂等
- [x] 阶段 2：买家侧四个即时事件（发货 / 退款结果 / 评价审核 / 签收）—— 代码完成，发货已实测
- [x] 阶段 3：商家侧两个即时事件（新订单待发货 / 买家申请退款）—— 代码完成
- [x] 阶段 4：AI 额度两条（80% / 用尽，Redis 计数触发不走 MQ）+ `GET /api/ai/usage/mine`
- [x] 阶段 5：充值到账 + 订单被买家取消（商家侧）—— 买家取消已实测
- [x] 阶段 6：列表 / 未读数 / 已读接口 + 前端铃铛与通知页
- [x] 阶段 7：延时消息（待支付提醒、超时取消、收货后邀评）+ 券 24 小时内到期提醒（定时任务）
- [x] 阶段 8：补漏任务（每 10 分钟扫最近 2 小时）+ DLQ 查看/一键重投接口
- [x] 阶段 9：系统公告（`announcement` + `announcement_read`，商城端通知页展示）
- [x] P1 补齐（2026-12-30 真实链路验收）：库存 ≤5 告警商家（1 小时 Redis 去重）、
      评价被管理员删除通知买家（文案带商品名）、`payment_anomaly` 落库通知所有管理员

---

## 已完成（不再列）

容器化部署六容器、路线 B 数据迁移、支付四问题修复、AI 限流与用量、评价审核、cpolar 域名自动跟随、JWT 安全修复、秒杀 P1/P2/P3、支付宝 return-url 修复。
报告见 `docs/perf/` 与 `docs/trade/seckill-design-v1.md`。
