# 待办清单（2026-12-03）

> 按确认顺序执行，每完成一项更新状态。

## 1. 前端商城秒杀页面 — ✅ 完成（2026-12-03）

- [x] 商品详情页展示秒杀信息（倒计时 / 名额 / 抢购按钮）
- [x] 抢购按钮：buy() → QUEUED → 轮询 result → 跳订单页
- [x] 修复 `/seckill/activities` 未登录 401（商品页要公开展示）
- [x] 本地编译 + 虚拟机容器部署，端到端验证通过

## 2. git 整理与提交 — 进行中

当前 100 个改动（57 修改 + 43 新增），含不该进仓库的构建产物。

- [ ] 补 `.gitignore`：`admin/dist/`、`frontend/dist/`、`jmeter.log`、`.vscode/`
- [ ] 检查敏感文件（`.env`、`application-local.yml`、`*.csv` token）是否被忽略
- [ ] 按逻辑分组提交（不混在一起）
- [ ] 提交后确认工作区只剩忽略文件

## 3. 2000 并发 P99 超红线 — 待优化

红线 ≤2s，实测 3.865s（2000 并发抢 100 件）。

- [ ] 隔离施压端开销：只看 100 个成功请求的 P99
- [ ] 如仍超标：优化消费者批量处理 / 调整 SSE 查单任务对 CPU 的占用
- [ ] 结论写进 `jmx/result-2000-summary.txt`

## 4. JMeter CSV 0 采样 — 待修复

JMX 已归档 `jmx/seckill-2000.jmx`，但 CLI 加 CSV Data Set 后 0 采样，数据实际用 Python httpx 跑的。

- [ ] GUI 打开 JMX 确认配置元件位置
- [ ] 或改用 JSR223 预处理器读 CSV 设置 header
- [ ] 修好后重跑一次，确认 JMX 可一键复现

---

## 已完成（不再列）

容器化部署六容器、路线 B 数据迁移、支付四问题修复、AI 限流与用量、评价审核、cpolar 域名自动跟随、JWT 安全修复、秒杀 P1/P2/P3、支付宝 return-url 修复。
报告见 `docs/perf/` 与 `docs/seckill-design-v1.md`。
