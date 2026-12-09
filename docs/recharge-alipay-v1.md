# 支付宝充值设计 v1（2026-12-07）

> 状态：**已实现，端到端验证通过（2026-12-07）**。81 条单测全过（新增 7 条充值测试）。
> 验证：发起充值返回 RC 单号 + 支付宝表单、DB status=0、状态查询、金额上限、旧人审接口 404。
> **真实付款到账需沙箱手动付款验证**（回调要支付宝服务器经 cpolar 访问），单测已覆盖幂等/金额核对/退款/并发。
> 2026-12-07 调研修正：砍掉人工审核（理由见 §2.1），充值全自动。

## 0. 为什么要做

当前 `POST /user/recharge` 只是插一条 `status=0` 待审核记录，管理员点"通过"就凭空加余额——**钱根本没动过**。
订单支付已经跑通支付宝沙箱（验签、回调幂等、异常退款、定时查单、cpolar 域名跟随），
充值却还是"口头说充了 100"。面试官问"充值怎么保证钱到账"，现在这套答不上来。

目标：复用现有支付宝基建，让充值变成**用户真实付款 → 支付宝异步通知 → 验签 + 幂等 → 余额自动到账**。

## 1. 核心设计决策：一个回调入口，用单号前缀区分业务

### 1.1 为什么不分两个回调地址

支付宝回调地址是全局配置（`ALIPAY_NOTIFY_URL`），要分两个地址得：
- 发起支付时动态传 `notify_url`（支付宝支持，但要把回调地址暴露给客户端篡改风险面）；
- 或维护两个应用/两套配置。

**都不值当。** 现有 `/pay/alipay/notify` 已经做了验签 + app_id 校验，继续用它，
在业务分发层按 `out_trade_no` 前缀区分即可：

```
PT...  → 订单支付（现有 confirmAlipayPayment）
RC...  → 支付宝充值（本次新增 confirmRechargePayment）
```

现有订单号就是 `PT` 开头（`OrderServiceImpl` 生成），充值单号是 `RC` 开头（`RechargeRecord` 生成）——
**前缀天然存在，不用改任何已有单号**。

### 1.2 回调分发流程

```
POST /pay/alipay/notify
  → 验签（现有，不变）
  → app_id 校验（现有，不变）
  → trade_status 判断（现有，不变）
  → out_trade_no 前缀分发：
      ├─ PT → orderService.confirmAlipayPayment(orderNo, tradeNo, amount)   [现有]
      └─ RC → rechargeService.confirmAlipayPayment(rechargeNo, tradeNo, amount) [新增]
  → 统一返回 "success"（异常落 payment_anomaly，不让支付宝重发）
```

**安全性**：`out_trade_no` 来自支付宝回调（已验签），不是客户端传的，前缀可信。
而且 `confirmAlipayPayment` 内部还会核对 DB 里的充值单金额与回调金额一致，双重保险。

## 2. 数据模型

### 2.1 复用 `recharge_record` 表，扩展状态语义

现有表：
```
recharge_record(id, user_id, recharge_no, amount, payment_method,
                status 0待审核/1通过/2拒绝, create_time)
```

改造后 `status` 语义（**砍掉人工审核，状态比原方案更简洁**）：

| 值 | 含义 | 说明 |
|---|---|---|
| 0 | 待支付 | 用户发起充值，等支付宝回调 |
| 1 | 已到账 | 支付宝回调确认，余额已自动加 |
| 3 | 异常（已退款） | 金额不符等情况，已自动原路退款 + 落异常流水 |

**为什么没有"待审核/拒绝"状态**（2026-12-07 调研结论）：

主流平台保留人工审核，是因为它们有①线下转账充值（支付信息不在系统里，要人工核对）、
②提现出金（资金流出，风控必需）、③大额异常风控。本项目**三者都没有**：
无线下业务、不支持提现、沙箱 + 单次上限 5000 无真实大额。人审在这里没有用武之地，
留着反而是"为了有而有的功能"。所以充值全自动：回调幂等入账、金额不符自动退款、
异常落流水供**监控**（不是审核）。原 `status=2`（审核拒绝）删除——用户付了钱，
要么到账要么退款，没有"拒绝"这一说。

新增字段（DDL）：

```sql
ALTER TABLE recharge_record
  ADD COLUMN trade_no varchar(64) DEFAULT NULL COMMENT '支付宝交易号',
  ADD COLUMN pay_time datetime DEFAULT NULL COMMENT '支付时间',
  ADD COLUMN notify_time datetime DEFAULT NULL COMMENT '回调到达时间',
  ADD UNIQUE KEY uk_trade_no (trade_no);
```

`trade_no` 唯一索引是**幂等关键**：重复回调时同一笔交易的 trade_no 只能落一次。

### 2.2 不复用 `payment` 表

`payment` 表有 `uk_order_id`（order_id NOT NULL），充值没有订单 ID，塞进去要造假的 order_id，
语义混乱。**充值记录就用 `recharge_record` 自己**，支付流水字段（trade_no/pay_time/notify_time）加在它上面。

`payment_anomaly` 继续复用：充值金额不符时插一条（`order_no` 列存充值单号），
管理员在现有异常页能看到。

## 3. 接口设计

### 3.1 发起充值

```
POST /user/recharge/alipay
Body: { "amount": 100.00 }
返回: { "form": "<自动提交的HTML表单>" }
```

流程：

```
1. 校验金额：>0，且 ≤ 单次上限（配置项 recharge.max-amount，默认 5000，防误操作）
2. 生成充值单号 RC + 时间戳 + 随机串（复用现有 generateRechargeNo 逻辑）
3. INSERT recharge_record(user_id, recharge_no, amount, payment_method=1, status=0)
4. alipayGateway.buildPagePayForm(rechargeNo, amount, "宠旅驿站账户充值 " + rechargeNo)
   ← 复用现有方法，out_trade_no = 充值单号
5. 返回 form 给前端（和订单支付完全一样的交互）
```

**幂等**：用户重复点"发起充值"会生成新的充值单号（新的一笔交易），这是合理的——
和订单支付"同一订单反复发起是同一笔"不同，充值本来就可以有多笔。

### 3.2 回调确认（核心）

```
rechargeService.confirmAlipayPayment(rechargeNo, tradeNo, amount)
```

流程（参考 `OrderServiceImpl.confirmAlipayPayment` 的成熟逻辑）：

```
1. SELECT recharge_record WHERE recharge_no = rechargeNo
2. 若不存在 → 记异常流水（order_no=rechargeNo, reason="充值单不存在"）→ 返回 ANOMALY
3. 幂等检查：若 record.status == 1（已到账）
   → 直接返回 SUCCESS（不重复加余额！）
4. 金额核对：record.amount.compareTo(amount) != 0
   → 记异常流水 + 尝试 alipayGateway.refund(tradeNo, rechargeNo, amount) 原路退款
   → status 改 3（异常）→ 返回 ANOMALY
5. 条件更新余额 + 充值单状态（关键，必须原子或条件更新）：
   UPDATE user SET balance = balance + amount WHERE id = userId
   UPDATE recharge_record SET status=1, trade_no=?, pay_time=NOW(), notify_time=NOW()
     WHERE recharge_no=? AND status=0   ← 条件更新，防并发重复回调
6. 受影响行数 0（被别的线程先改了）→ 返回 SUCCESS（幂等成功）
7. 返回 SUCCESS
```

**为什么金额核对是必须的**：攻击者如果改了前端传的 amount（比如把 100 改成 1），
但支付宝回调的是他实际付的 1 元——这时 `record.amount=100` 与回调 `amount=1` 不符，
必须拒绝并退款，不能按 100 到账。

### 3.3 查单兜底

```
GET /user/recharge/status/{rechargeNo}
```

前端发起充值后轮询（和订单支付一样）：

```
1. SELECT recharge_record WHERE recharge_no=? AND user_id=当前用户（防越权）
2. 若 status==0 且配了支付宝 → alipayGateway.query(rechargeNo) 主动查单
   → 查到 TRADE_SUCCESS → 调 confirmAlipayPayment（和回调走同一逻辑）
3. 返回 { status, paid, tradeNo }
```

这样即使 cpolar 回调丢了，用户刷新页面也能自动到账。

### 3.4 管理端：只读查询，不审核

**删除** `PUT /user/admin/recharge/audit` 审核接口和页面上的通过/拒绝按钮。
`GET /user/admin/recharge/list` **保留但改为只读**——查看谁充了多少、什么状态，不具备修改能力。

异常单（status=3）不在这个页面处理，而是和订单支付的异常一起，在现有
`GET /pay/anomalies` 异常流水页**监控**：管理员看到金额不符的记录，核对已自动退款即可，
不需要"审批"动作。这就是监控与审核的区别——人只看不批。

C 端 UI 里充值入口直接走支付宝，没有"填金额等审核"这一步。

## 4. 前端改动

`frontend/src/views/User.vue`（充值入口）：

| 现状 | 改造后 |
|---|---|
| 填金额 → 提交申请 → 提示"等待审核" | 填金额 → 调 `/user/recharge/alipay` → 新窗口打开支付宝表单 |
| 无结果反馈 | 打开收银台后轮询 `/user/recharge/status/{rechargeNo}` → 到账后刷新余额 |

交互和订单支付**完全一致**（复用同一套 `openAlipayForm` 逻辑），用户无学习成本。

## 5. 边界与异常处理

| 场景 | 处理 |
|---|---|
| 重复回调（支付宝重发） | `status=1` 直接返回 SUCCESS，不加余额 |
| 并发两个回调同时到 | 条件更新 `WHERE status=0`，只有一个成功 |
| 金额不符 | 记 `payment_anomaly` + 原路退款 + status=3 |
|  recharge_no 不存在 | 记异常流水（可能是伪造回调，但已验签所以极少） |
| 回调一直没到 | 前端轮询触发 `alipayGateway.query` 主动查单 |
| 用户付了款但余额没到账（极端） | 管理员在异常页看到，或用户凭 trade_no 联系客服 |
| 支付宝未配置 | 发起接口返回"支付宝未配置"，和订单支付一致 |
| 单次充值金额过大 | 配置项 `recharge.max-amount` 默认 5000，超限拒绝 |

## 6. 配置项

```yaml
recharge:
  max-amount: 5000    # 单次充值上限，防误操作
```

## 7. 验证清单

- [ ] 发起充值：返回自动提交表单，`out_trade_no` 是 `RC` 开头；
- [ ] 沙箱付款后回调：余额增加、recharge_record status=0→1、trade_no 写入；
- [ ] 重复模拟回调同一笔：余额只加一次（幂等）；
- [ ] 篡改金额（回调金额 ≠ 充值单金额）：记异常流水 + 原路退款 + status=3；
- [ ] 不存在的充值单回调：记异常，不崩；
- [ ] 回调丢失：轮询接口主动查单后到账；
- [ ] 越权查他人充值状态：拒绝；
- [ ] 管理端充值列表只读（无通过/拒绝按钮），异常单在 `/pay/anomalies` 可见；
- [ ] 旧 `/user/recharge`、`/user/admin/recharge/audit` 接口已删除（返回 404）；
- [ ] 前端充值后余额刷新、订单支付不受影响（回归）；
- [ ] 单测覆盖：回调幂等、金额核对、异常退款、查单兜底。

## 8. 实现清单

| 文件 | 改动 |
|---|---|
| `sql/pet_mall.sql` + 两边 DB | recharge_record 加 trade_no/pay_time/notify_time + uk_trade_no |
| `application.yml` | `recharge.max-amount` |
| `RechargeRecord.java` | 加 3 个字段 |
| `RechargeRecordMapper.java/xml` | 加按 recharge_no 查、条件更新状态、幂等更新 |
| `RechargeService.java` + Impl | 新增：发起充值、confirmAlipayPayment、按单号查状态 |
| `PayController.java` | 回调分发：PT→订单，RC→充值 |
| `UserController.java` | 新增 `/user/recharge/alipay`、`/user/recharge/status/{no}`；**删除** `/user/recharge`（旧的填金额等审核）和 `/user/admin/recharge/audit`（人审）；`/user/admin/recharge/list` 保留为只读 |
| `UserServiceImpl.java` | `updateUserBalance` 复用（余额增加） |
| `frontend/src/views/User.vue` | 充值改走支付宝 + 轮询 |
| 单测 | 新增 `RechargeServiceImplTest` |

## 9. 明确不做

- 不做微信/银行卡充值（沙箱只有支付宝，没凭据）；
- 不做充值优惠（"充 100 送 10"是营销功能，用户说等方案 A 实现后再考虑）;
- **不做人工审核**（无线下转账/提现/大额风控场景，人审无实际用途）；管理端充值列表只读，异常在支付异常页监控；
- 不改 `payment` 表（充值用 recharge_record 自己的流水字段）。
