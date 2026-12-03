# 已知问题清单 v1

> 记录时间：2026-11-14（支付链路 2026-11-15、AI 限流 2026-12-03 补记，8 项已全部修复）
> 来源：本地全链路（Spring Boot + Vue + FastAPI）实际运行与联调中发现的问题
> 性质：**记录问题、根因与修复结果**；每条标题下标注当前状态
> 判定标准：能影响资金正确性、数据真实性、性能或部署成本，属于"该修"而不是"可以加分"

## 优先级总表

> **总览：8 项全部已修复。** 2026-11-14 处理 1~3、2026-11-15 处理第 5 节的支付四项、2026-12-03 处理第 4 项。
> 各节保留「现象 → 定位 → 影响 → 修复建议 → 验证方法」的原始记录，标题下附最终修复状态。

| # | 问题 | 类型 | 影响面 | 状态 | 完成日期 |
|---|------|------|--------|------|---------|
| 1 | 退款按订单原价退，用过券的订单会多退钱 | 资金正确性 | 退款用户 / 商家 | ✅ 已修复 | 2026-11-14 |
| 2 | 商品列表与搜索一次返回全量，无分页/排序/价格筛选 | 性能与体验 | 全部用户 | ✅ 已修复 | 2026-11-14 |
| 3 | 评价链路：入口、状态与校验都有问题（含已购校验与评分汇总） | 数据真实性 | 全部用户 | ✅ 已修复 | 2026-11-14 |
| 4 | AI 对话接口无任何限流与用量统计 | 成本与安全 | 部署方 | ✅ 已修复 | 2026-12-03 |
| 5.1 | 支付宝参数可被 `/order/pay` 绕过（免费下单） | 资金正确性 | 全部用户 | ✅ 已修复 | 2026-11-15 |
| 5.2 | 退款不区分渠道，支付宝订单退进余额 | 资金正确性 | 支付宝用户 | ✅ 已修复 | 2026-11-15 |
| 5.3 | 同一订单两条支付记录，退款/关单失准 | 对账一致性 | 支付用户 | ✅ 已修复 | 2026-11-15 |
| 5.4 | 订单不该收款时回调返回 failure，钱留在第三方 | 对账一致性 | 支付用户 | ✅ 已修复 | 2026-11-15 |

> 第 5 节「支付链路」为支付宝沙箱接入后补记的四条问题，均已修复。

---

## 1. 退款金额按订单原价退，用券订单会多退钱

> **状态：已修复（2026-11-14）**。`processRefund` 改为按 `payment.amount`（实付）退款，缺支付记录时回退订单原价并打 WARN；新增 2 个单测覆盖两种分支。以下保留原始分析与修复建议。

### 现象

用户用「满 100 减 20」的券支付一笔 120 元的订单，实付 100 元。之后申请退款并被同意，余额增加的是 **120 元**，多退 20 元。

### 定位

下单支付时扣的是**券后金额**：

```java
// backend/src/main/java/com/petmall/service/impl/OrderServiceImpl.java:135
java.math.BigDecimal paidAmount = couponService.applyCoupon(order.getTotalAmount(), couponUserId, order.getUserId());
// ... userMapper.updateBalance(order.getUserId(), paidAmount.negate());
```

但退款时退回的是**订单原价**：

```java
// backend/src/main/java/com/petmall/service/impl/OrderServiceImpl.java:274
userMapper.updateBalance(order.getUserId(), order.getTotalAmount());
```

`payment` 表里存的就是实付金额（`payment.setAmount(paidAmount)`，见同文件 159 行），退款时却没有用它。

### 影响

- 每发生一次用券订单的退款，平台就多付一次券面差额；
- 金额越大、券越大，偏差越大，且当前没有任何对账手段能发现。

### 修复建议

1. `processRefund` 里改为按支付记录的实际金额退款：

   ```java
   Payment payment = paymentMapper.selectByOrderId(orderId);
   BigDecimal refundAmount = (payment != null && payment.getAmount() != null)
           ? payment.getAmount() : order.getTotalAmount();
   userMapper.updateBalance(order.getUserId(), refundAmount);
   ```

2. 兜底：`payment` 缺失时退回原价并打 WARN 日志，避免静默按错金额处理。
3. 顺带在 `payment` 或订单上记录 `refund_amount`，退款记录可追溯。
4. 可选：把商家拒绝退款的理由落库，并在用户端订单卡片展示（现在只有"等待商家处理"这句静态文案）。

### 验证方法

1. 用券下单 → 支付 → 记录余额变化（应为券后金额）；
2. 申请退款 → 商家同意 → 再次核对余额；
3. 期望：两次金额一致（券后价），`payment.status = 2`。

### 备注

当前退款会**全量回补库存**（`processRefund` 里遍历所有 `order_item`）。因为状态机只允许"已完成（3）"的订单退款，而货物此时可能已经发出，严格来说属于业务简化，不在本次范围内，但值得在设计文档里写明。

---

## 2. 商品列表与搜索无分页、无排序、无价格筛选

> **状态：已修复（2026-11-14）**。`/product/public/list` 与 `/product/public/search` 改为分页返回 `{total, list}`，支持 `sort`（new / sales_desc / price_asc / price_desc）与 `minPrice` / `maxPrice`，`size` 上限 60；商家端与后台列表仍返回全量数组（不带 offset/size 即不分页），未破坏旧页面；`ai-service` 的 `search_products` / `recommend_hot_products` 已适配新结构。以下保留原始分析与修复建议。

### 现象

首页和搜索页一次拉取**全部商品**。实测当前 166 个商品时，`/api/product/public/list` 单次响应 **112 KB**；商家继续上架到几百上千条时，首屏会明显变慢。

### 定位

```java
// backend/src/main/java/com/petmall/controller/ProductController.java:18-30
@GetMapping("/public/list")
public Result<List<Product>> getProductList(@RequestParam(required = false) String name,
                                            @RequestParam(required = false) Long categoryId,
                                            @RequestParam(required = false) Integer status) { ... }

@GetMapping("/public/search")
public Result<List<Product>> searchProducts(@RequestParam String keyword) { ... }
```

Mapper 也没有 `LIMIT`，且固定按创建时间倒序：

```xml
<!-- backend/src/main/resources/mapper/ProductMapper.xml:29-49 -->
<select id="selectList" resultMap="BaseResultMap">
    SELECT p.*, c.name as category_name, u.username as merchant_name
    FROM product p ...
    ORDER BY p.create_time DESC
</select>
```

### 影响

- 首页/搜索页数据量随商品增长线性膨胀，移动端尤其明显；
- 用户无法按"价格从低到高""销量优先""价格区间"筛选，只能靠关键词；
- 分页缺失也意味着无法做"加载更多"这类交互。

### 修复建议

1. 后端在 `selectList` / `selectByKeyword` 上加 `page`、`size`、`sort`（`price_asc` / `price_desc` / `sales_desc` / `new`）、`minPrice`、`maxPrice` 参数，SQL 用 `LIMIT #{offset}, #{size}`，返回结构改成 `{ total, list }`。
2. 前端 `Index.vue` / `Search.vue` 接入 `<el-pagination>`，排序与价格区间放在筛选条上。
3. 搜索无结果时给"同类热销"兜底，而不是空白页。
4. 注意兼容：`ai-service` 的 `search_products` 走的是同一个 `/product/public/search`，改返回结构时要同步 `mall_tools.py`（当前取的是 `data` 数组）。

### 验证方法

1. `GET /api/product/public/list?page=1&size=20&sort=price_asc` 返回 20 条且价格递增；
2. 前端翻页后商品不重复、不遗漏；
3. `search_products` 工具仍能正常返回商品（AI 对话可见卡片）。

---

## 3. 评价链路：入口、状态与校验都有问题

> **状态：已修复（2026-11-14）**。改造内容：① `insert` 显式写入 `status='0'`，DB 默认值从 `'pending'` 改为 `'0'`，后台标签兼容历史 `pending`，管理员列表参数由 `Integer` 改为 `String`（精确匹配，不再依赖隐式类型转换）；② `addReview` 增加校验：订单必填且属于本人、状态必须为 3（已完成）、订单内必须含该商品、同一订单+商品不可重复（另加唯一索引 `uk_order_product`），并发重复提交由索引兜底；③ 订单页已评价的商品置灰显示「已评价」/「已全部评价」；④ 新增公开接口 `GET /review/summary/{productId}`，商品页展示平均分与星级分布。**附带数据清理**：删除历史重复评价 id 4 / 7 / 8 / 21（每组保留最早一条）；`sql/petmall.sql` 的 `review` 表同步为新默认值 + 唯一索引。未做：商品页评价列表分页、`review.images` 展示。以下保留改造前的分析。

### 先更正一处表述

之前写成"任何登录用户都能给任意商品打分"，容易被理解成"商品详情页上可以直接写评价"。**页面并没有这个入口**：写评价只能从「我的订单 → 已完成订单」点「评价」进入，商品详情页只做展示。那句话说的是**直接调接口**（curl 绕开页面）的情况，两件事不能混为一谈。

### 现状（实测）

| 环节 | 事实 |
|---|---|
| 写评价入口 | 仅 `OrderList.vue:30/40`，条件 `order.status === 3`（已完成）；商品详情页只有 `GET /review/product/{id}` 展示 |
| 提交校验 | 只校验 `rating` 在 1~5、`productId` 非空（`ReviewController.java:42-47`） |
| 订单归属 | **不校验**。`orderId` 收下后只落库不用来校验，随便填也不影响 |
| 重复评价 | **没有任何限制**。库里已有 3 组重复：订单 9/商品 37 三条、订单 8/商品 3 两条、订单 37/商品 29 两条 |
| 状态取值 | 控制器 `setStatus("0")` **实际被忽略**——`ReviewMapper.xml` 的 `insert` 不含 `status` 列，落库取的是 DB 默认值 `'pending'` |
| 可见性 | 商品页只查 `status = 1`；后台"待审核"筛 `status = 0`，靠 MySQL 把 `'pending'` 隐式转成 0 才查得到；后台状态标签只认 `'0'/'1'/'2'`，`pending` 显示为空白 |
| 评分汇总 | 无平均分、无星级分布，商品页只有逐条星级；`review.images` 字段前端从未使用 |

实测证据（提交一条评价后立刻查库）：

```
提交评价: code=200
落库结果: id=24 status='pending'
商品页可见: [23]（新评价不在列表里）
后台待审核(status=0) 共 1 条，新评价在其中   ← 靠隐式类型转换才查得到
我的评价里能看到: True
```

### 影响

- **评价状态依赖隐式类型转换**：`'pending' = 0` 成立，后台才查得到。一旦查询参数改成字符串、或 DB 默认值调整，新评价会彻底"消失"（商品页不显示、后台审不到），而且不报任何错；
- **同一订单同一商品能反复评价**，评分可被同一人堆高；
- 接口层不校验订单归属，脚本直接调接口就能对任意商品刷分，审核只是内容层过滤；
- 商品页看不到 4.6 分这类汇总指标，`review.images` 一直空转。

### 修复建议

1. **统一状态取值**：`insert` 补上 `status` 列并写 `'0'`；或约定只用 `0/1/2` 并把历史 `'pending'` 迁成 `'0'`。后台标签同时兼容 `pending`。
2. **提交时校验**：
   - `orderId` 必填，属于当前用户且 `status = 3`（已完成）；
   - 该订单的 `order_item` 中存在该 `productId`；
   - 同一 `order_id + product_id` 只允许一条（DB 加唯一索引更稳）。
3. **前端**：订单里已评价的商品显示"已评价"并禁用按钮（可结合 `/review/my-list` 的 `orderId + productId` 判断）。
4. 新增 `GET /review/summary/{productId}`：`avgRating`、`total`、各星级条数（只统计 `status = 1`）。
5. 商品页展示平均分 + 星级分布；评价列表加分页。

### 验证方法

1. 同一订单同一商品提交两次 → 第二次被拒绝；
2. 用未购买该商品的账号直接 `POST /review/add` → 明确报错；
3. 新评价落库 `status='0'`，后台"待审核"能查到且标签显示"待审核"；
4. 审核通过后商品页出现，`summary` 的 `avgRating` 与列表一致。

---

## 4. AI 对话接口无任何限流与用量统计

> **状态：已修复（2026-12-03）**。新增 `ai-service/ratelimit.py`：Redis `INCR + EXPIRE` 实现每日次数窗口（登录用户按 user_id、未登录按 IP，上限 `AI_RATE_LIMIT_DAILY=50`，默认次日 0 点重置），`HINCRBY` 累计估算 token；Redis 故障自动降级放行，不因统计组件挂掉挡住用户。`GET /api/usage?days=N` 供管理员查看（需 role=2），后台新增「AI 用量」页面。自检新增离线限流测试。以下保留原始分析。

### 现象

`POST /api/chat/stream` 谁都能刷。一次对话在 ReAct 循环里最多可触发 **5 轮 LLM 调用 × 每轮 1 次工具往返**，成本不可控；目前既没有次数限制，也没有任何用量记录。

### 定位

```python
# ai-service/main.py:49
@app.post("/api/chat/stream")
async def chat_stream(req: ChatRequest):
```

```python
# ai-service/config.py:20-22
MAX_HISTORY = 10
# Agent 单次任务最多调用工具的轮数（防止死循环烧钱）
MAX_TOOL_ROUNDS = 5
```

`MAX_TOOL_ROUNDS` 只管**单次请求**不会死循环，管不了**同一个人反复请求**。

### 影响

- 项目仓库是公开的，`DEEPSEEK_API_KEY` 通过 `.env` 注入，一旦部署到公网，任何人都能消耗你的额度；
- 出了问题（比如某个 prompt 导致工具死循环）也没有数据支撑排查，只能翻日志。

### 修复建议

1. 按 `user_id`（未登录按 IP）做日限额：如每天 30 次对话，超限返回友好提示（SSE `error` 事件）。
2. 记录用量：每次对话结束后追加一条 `{user_id, session_id, rounds, tokens_estimate, ts}`，可复用 `memory.json` 的落盘方式，无需新依赖。
3. 后台加一个 `GET /api/usage/summary`（需登录，按用户聚合），至少能看到"今天谁用了多少次、多少 token"。
4. 可选：单条消息长度上限（现在没有），防止超长输入烧上下文。

### 验证方法

1. 连续发第 31 条消息 → 返回"今日次数已用完"；
2. 记录文件里出现对应条目，`rounds` 与前端工具轨迹条数一致；
3. 重启服务后计数不丢（落盘而非内存）。

---

## 5. 支付链路：余额支付 vs 支付宝沙箱（2026-11-15 补记）

> **状态：已修复（2026-11-15）**。4 个子问题（5.1 免费下单 / 5.2 退款渠道串道 / 5.3 一单两条支付记录 / 5.4 回调无效重试）全部修完；`payment` 加 `uk_order_id`、新增 `payment_anomaly` 流水表及管理接口，种子 SQL 同步。以下保留发现过程与证据。

接入支付宝沙箱后，系统里同时存在两条支付链路：

| 链路 | 入口 | 动谁的钱 | 落哪张表 |
|---|---|---|---|
| 余额支付 | `POST /order/pay`（`paymentMethod=4`） | `user.balance`（虚拟账户） | `payment` + 扣余额 |
| 支付宝 | `POST /pay/alipay/{orderId}` → 回调 `POST /pay/alipay/notify` | 真实资金 | `payment`（待支付 → 已支付） |

逐项核对"钱从哪进、从哪出"后发现 4 个问题，**均已修复**：

| # | 问题 | 严重度 | 状态 |
|---|---|---|---|
| 5.1 | `/order/pay` 传 `paymentMethod=1` 可不付钱把订单置为已支付 | **致命**（资损 / 白拿商品） | 已修复 |
| 5.2 | 退款不区分渠道，支付宝订单的钱退进了平台余额 | **严重**（资损） | 已修复 |
| 5.3 | 同一订单可能产生两条支付记录（一条待支付 + 一条已支付） | 中（对账 / 关单失准） | 已修复 |
| 5.4 | 订单不该收款时回调返回 `failure`，支付宝无限重试，钱留在第三方 | 中（需人工退款） | 已修复 |

### 5.1 `/order/pay` 可绕过支付（已修复）

**现象**：`POST /order/pay` 传 `{"paymentMethod":1}`，不经过任何支付宝交互：

```
HTTP 200 操作成功
订单状态 = 1（待发货）
payment = ('PAY1794724382498', payment_method=1, status=1, trade_no=NULL)
```

**根因**：`payOrder` 只对 `paymentMethod == 4` 做余额扣减，**没有白名单**——其它值直接跳过扣款，然后照样插入 `status=1` 的支付记录并调用 `payIfUnpaid`。

```java
// 修复前的分支逻辑
if (paymentMethod != null && paymentMethod == 4) { /* 只有余额才扣钱 */ }
// 下面无条件插 payment(status=1) 并把订单置为已支付
```

历史数据也印证了这一点：`payment` 表 id 1 / 2 / 4 三条 `payment_method=1, status=1` 的记录，`trade_no` 全为空（2026-01-18、2026-02-03），正是该入口留下的。

**修复**：

```java
// 只接受余额支付；支付宝必须走 /pay/*（要有第三方回调才算成功）
if (paymentMethod == null || paymentMethod != 4) {
    throw new RuntimeException("该支付方式需通过对应支付渠道完成，请重新选择");
}
```

**验证**：`paymentMethod` 分别传 1 / 2 / 3 → 均返回「该支付方式需通过对应支付渠道完成」；订单仍为 0（待支付）、无支付记录、余额与库存不变。单测 `payOrder_rejectsThirdPartyMethodSoNobodyPaysForFree`。

### 5.2 退款不区分渠道（已修复）

**现象**：`processRefund` 无论 `paymentMethod` 是什么，一律 `userMapper.updateBalance(+amount)`。用支付宝付 199 的订单退款后，**余额 +199，支付宝里那笔钱没退**，平台凭空多一笔负债。

**修复**：按渠道分流，且失败必须回滚。

```java
int method = payment.getPaymentMethod() == null ? 4 : payment.getPaymentMethod();
if (method == 1) {
    tradeNo 为空 → 历史脏数据，不动钱，只改状态 + 回补库存并打 ERROR
    否则 → alipayGateway.refund(tradeNo, orderNo, amount)
            失败 → throw（事务回滚，订单留在“退款中”让商家重试）
} else {
    userMapper.updateBalance(...)   // 余额支付仍退回余额
}
```

`AlipayGateway.refund()` 用 `alipay.trade.refund`，`out_request_no` 传订单号保证幂等。

**验证**：余额单退款 → 余额回到起始值；支付宝单（无 `trade_no`）→ 订单置 6 但**余额纹丝不动**；支付宝单（交易不存在）→ 返回「支付宝退款失败，请稍后重试或联系客服」，订单仍 5、支付记录仍 1、余额不变（回滚生效）。

**补充**：`OrderController.processRefund` 原先没有 try/catch，异常会变成空白 500；已补上，把可读原因回给商家。

### 5.3 同一订单两条支付记录（已修复）

**现象**：先发起支付宝（落一条 `method=1, status=0`），再用余额付同一单：

```
(('PAYPT1794724382524E96B23', 1, 0, None),   ← 支付宝待支付
 ('PAY1794724382603', 4, 1, None))           ← 余额已支付
```

三个后果：

- 退款读 `selectByOrderId`（按创建时间取最新一条），读到哪条全看时间；
- 超时关单同样只处理最新一条，**支付宝那条待支付单不会被 close**，用户还能继续付；
- 用户若在旧收银台页面继续付款，回调会因订单已支付而落入 5.4 场景。

**修复**：

1. `payment` 加 `UNIQUE KEY uk_order_id (order_id)`（建索引前已确认无重复数据）；
2. `payOrder` 改为先查后写：已有记录就**复用并更新**（`payment_method`/`amount`/`status`/`pay_time`），没有才插入；
3. 余额付完后若此前存在支付宝待支付单，调 `alipay.trade.close()` 关掉；
4. `PaymentMapper.update` 增加 `payment_method`、`amount` 两个可更新字段。

**验证**：发起支付宝后支付记录为 `(1,0,299)`；余额支付后变为 `(4,1,299)`，**始终只有 1 条**。

### 5.4 回调异常时不能让支付宝无限重试（已修复）

**现象**：订单已支付 / 已取消时收到支付宝回调，原实现返回 `failure`，支付宝连续重试 8 次后放弃，钱留在支付宝里，只能人工退。

**修复**：`confirmAlipayPayment` 返回值由 `boolean` 改为枚举 `AlipayPayResult { PAID, DUPLICATE, ANOMALY }`：

- `PAID` / `DUPLICATE`：正常入账 / 同一 `trade_no` 重复通知；
- `ANOMALY`：订单已支付、已取消、金额不符、订单不存在。

回调接口对三种结果**统一返回 `success`**（验签失败仍返回 `failure`）。`ANOMALY` 时执行：

1. 先尝试原路退款 `alipay.trade.refund`；
2. 落一条流水到新表 `payment_anomaly`（订单号 / 交易号 / 金额 / 原因 / 是否已自动退款 / 是否已处理）；
3. 自动退款成功 → `auto_refunded=1, handled=1`；失败 → `handled=0, remark=需人工退款`，等人工核对；
4. `trade_no` 有唯一索引，支付宝重发通知不会重复插入。

新增管理接口：`GET /pay/anomalies`（待处理流水）、`PUT /pay/anomalies/{id}`（标记已处理）。

**验证**：

- 单测 3 条：余额先付后再收到支付宝付款 → 记异常并退款、不改订单状态；订单已取消且自动退款失败 → `handled=0` 待人工；同一 `trade_no` 重复通知 → `DUPLICATE`，不退款不记异常。
- 接口层：未登录 401、管理员 200、`handled=1` 不出现在待处理列表、标记处理后从列表消失、伪造回调仍返回 `failure`。
- **限制**：合法回调需要支付宝私钥签名，无法手工构造；真实链路需在沙箱里故意制造（余额付完后再回到收银台付款），届时日志会出现 `订单 ... 已通过渠道 4 支付，又收到支付宝付款`。

### 确认不冲突的部分

| 检查点 | 结论 |
|---|---|
| 同一订单并发支付 | 两条链路都走 `payIfUnpaid` 条件更新，只有一个能成功 |
| 优惠券 | 只在余额链路生效（`applyCoupon` 试算 + `useCoupon` 核销）；支付宝按订单原价，前端也禁用了券选择 |
| 余额充值 | `recharge_record` 与两条链路无数据交集，是"虚拟记账 + 人工审核"，不参与订单支付 |
| 超时取消 | `cancelIfUnpaid` 与支付条件互斥，不会既取消又支付；取消时若存在支付宝待支付单会调 `trade.close` |

> 相关表结构变更均已同步进 `sql/petmall.sql`：`payment` 增加 `trade_no`/`notify_time`/`uk_trade_no`/`uk_order_id`，新增 `payment_anomaly` 表。

---

## 附录：顺带发现、未纳入本次清单的点

以下问题同样存在，但优先级或影响面低于上面四条，记录备查：

- **鉴权白名单用路径包含匹配**：`AuthInterceptor` 用 `uri.contains("/login")`、`contains("/public")` 放行，任何路径只要包含这些片段就免鉴权，建议改为精确前缀匹配。

  ```java
  // backend/src/main/java/com/petmall/common/AuthInterceptor.java:30
  if (uri.contains("/login") || uri.contains("/register") || uri.contains("/public")) { return true; }
  ```

- **一次下单多商家商品会串单**：`createOrder` 只取第一个商品的商家作为订单归属，购物车里若有多个商家的商品，商家端会看到不属于自己的订单。

  ```java
  // backend/src/main/java/com/petmall/service/impl/OrderServiceImpl.java:53-55
  if (merchantId == null) { merchantId = product.getMerchantId(); }
  ```

- **种子数据已重新导出（此前的缺口已解决）**：`sql/petmall.sql` 现为 13 张表，包含 `coupon` / `coupon_user` / `user_address` 的数据、全部商品（描述为细化后的版本），`pet_profile` 也已含 `name` 列。早期"只有 10 张表、38 个商品"的问题不再存在。
