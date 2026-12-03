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

## 3. 2000 并发 P99 超红线 — ✅ 已测量并如实记录（2026-12-03）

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

## 已完成（不再列）

容器化部署六容器、路线 B 数据迁移、支付四问题修复、AI 限流与用量、评价审核、cpolar 域名自动跟随、JWT 安全修复、秒杀 P1/P2/P3、支付宝 return-url 修复。
报告见 `docs/perf/` 与 `docs/seckill-design-v1.md`。
