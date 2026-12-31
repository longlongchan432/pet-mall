# 物流模块重构：从假轨迹到模拟物流系统（2026-12-09）

> 状态：**已实现（2026-12-09）**。100 条单测全过。
> **单号生成（2026-12-09 追加）**：运单号由系统按公司规则生成（`GET /order/logistics/suggest-no`），
> 生成时查库避让 + DB `uk_tracking_no` 唯一索引兜底；发货弹窗打开自动预填，可点"换一个"重新生成，
> 也允许改成真实单号。重复单号在改订单状态之前校验并友好拒绝（400），不再 500。
> 实测五种公司格式全部正确、连续 5 次生成不重复。
> 两表 DDL 已在线上执行、三端编译部署健康 200、公司下拉接口返回 7 家。
> 轨迹从 DB 读（不再按 ship_time 现算），发货校验单号格式，确认收货联动末节点签收，
> 每 30 分钟推进到期的轨迹节点。前端明确标注"测试环境模拟物流数据"。
> 触发原因：现有物流轨迹是 `ship_time + 固定偏移(0/6h/24h/48h)` 现算出来的假数据，
> 物流单号/公司手填无校验，DB 里只是 order 表两个字段——面试官一问就露馅。
> 真实快递 API（快递100/快递鸟）个人申请不了（需企业资质），所以做**结构正确的物流模拟器**：
> 和支付沙箱一样，明确标注模拟数据，但数据模型/状态机/时间推进都是真实工程。

## 0. 现状

| 环节 | 现状 |
|---|---|
| 商家发货 | 手填物流单号 + 物流公司（纯文本，无校验） |
| DB | `order.logistics_no` / `logistics_company` / `ship_time`，无独立物流表 |
| 用户查轨迹 | `GET /order/track/{id}` 按发货时间 + 固定偏移现算 4 条假轨迹，注释自认"假号" |
| 前端 | el-timeline 展示假轨迹 |

## 1. 设计目标

1. **独立数据模型**：运单表 + 轨迹表，轨迹落库不再现算；
2. **状态机完整**：待揽收 → 已揽收 → 运输中 → 派送中 → 已签收，可演进；
3. **轨迹可推进**：定时任务按节奏把"待发生"节点变成"已发生"——用户隔几小时看，轨迹真的在动；
4. **发货校验**：物流公司下拉（顺丰/中通/圆通/韵达/京东/邮政/EMS），单号按规则校验；
5. **诚实标注**：前端显示"测试环境模拟物流数据"——不冒充真实快递。

**不做**：接真实快递 API（个人申请不了，和微信商户号一样）、多包裹拆单、物流电子面单打印。

## 2. 数据表

### `logistics_record`（运单主表）
```sql
id            bigint PK AI
order_id      bigint NOT NULL UNIQUE          -- 一单一运单
company_code  varchar(16) NOT NULL            -- SF/ZTO/YTO/YD/JD/EMS/POST
company_name  varchar(32) NOT NULL            -- 顺丰速运/中通快递...
tracking_no   varchar(50) NOT NULL UNIQUE     -- 物流单号
status        int NOT NULL DEFAULT 0          -- 0在途 1已签收
est_delivery  datetime                        -- 预计送达（发货时间+3天）
created_at    datetime DEFAULT NOW()
updated_at    datetime DEFAULT NOW() ON UPDATE NOW()
```

### `logistics_trace`（轨迹明细）
```sql
id          bigint PK AI
record_id   bigint NOT NULL
seq         int NOT NULL                      -- 序号（0=揽收 … 4=派送）
node_time   datetime NOT NULL                 -- 节点发生时间（计划时预填）
location    varchar(100)                      -- 地点
description varchar(200) NOT NULL             -- 轨迹描述
status      int NOT NULL DEFAULT 0            -- 0待发生 1已发生
INDEX idx_record_seq(record_id, seq)
```

一单生成 5 个节点，按发货时间 + 节奏：
```
seq0 +0min     【发货地】XX快递已揽收
seq1 +6h       【发货地转运中心】快件已发出
seq2 +24h      【目的地转运中心】快件已到达
seq3 +42h      【目的地网点】快件正在派送，请保持电话畅通
seq4 +48h      【签收地】快件已签收
```
用户手动确认收货 → seq4 立即置 1（不等 48h），运单 status=1。

## 3. 单号校验规则

| 公司 | 规则 |
|---|---|
| 顺丰 SF | 12 位数字（新版可能 SF 开头，兼容） |
| 中通 ZTO / 圆通 YTO / 韵达 YD / 京东 JD | 12~15 位数字 |
| EMS | 2 位字母 + 9 位数字 + CN |
| 邮政 POST | 13 位数字 |

校验失败直接 400 提示"单号格式与所选物流公司不符"——防止商家乱填。

## 4. 后端改动

| 文件 | 改动 |
|---|---|
| `sql/pet_mall.sql` | 追加两张表 DDL（用 ALTER/CREATE，不动历史数据）；order 老字段保留兼容 |
| `entity/LogisticsRecord.java` / `LogisticsTrace.java` | 新实体 |
| `mapper/LogisticsMapper.java` + XML | insert/selectByOrderId/insertTrace/advanceTraces/sign |
| `service/LogisticsService.java` + Impl | 发货建单+生成5节点、查轨迹、确认收货联动、定时推进 |
| `OrderController.java` | `shipOrder` 改调 logisticsService.createRecord；`getOrderTrack` 改读 DB；`receiveOrder` 加签收联动 |
| 定时任务 | `@Scheduled(fixedDelay=30min)` 推进 status=0 且 node_time<=now 的轨迹节点 |

**兼容**：轨迹接口保留 `GET /order/track/{id}`，返回结构不变（`{time, description}` 列表），前端零改动也能用；只在 description 末尾加"【模拟数据】"标识。

## 5. 前端改动

| 文件 | 改动 |
|---|---|
| `admin/src/views/merchant/OrderList.vue` | 物流公司改 `el-select` 下拉；单号输入加即时格式校验提示；发货后弹窗显示运单号+预计送达 |
| `frontend/src/views/OrderList.vue` | 轨迹弹窗顶部加"测试环境模拟物流数据"说明；时间轴已发生节点绿色高亮、待发生灰色；显示预计送达时间 |

## 6. 验证清单

- [ ] 发货：选顺丰 + 12 位单号 → 创建运单 + 5 条待发生轨迹落库；
- [ ] 选 EMS + 纯数字单号 → 400 拒绝（格式不符）；
- [ ] 查轨迹 → 返回节点，第 0 条已发生、其余待发生；
- [ ] 把 seq1 的 node_time 改到过去 → 跑定时任务 → seq1 变已发生；
- [ ] 用户确认收货 → seq4 立即已发生 + 运单 status=1；
- [ ] 历史订单（无运单）查轨迹 → 返回空，不报错；
- [ ] 前端展示模拟标识 + 预计送达；
- [ ] 单测覆盖单号校验、轨迹生成、定时推进、签收联动；
- [ ] README + 设计文档状态更新。

## 7. 明确不做

- 接真实快递 API（个人申请不了）；
- 一单多包裹（拆单）；
- 电子面单/打印；
- 物流轨迹推送（短信/站内信通知）——用户主动查即可。
