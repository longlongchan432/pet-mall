# 列表分页 + Redis 缓存 + 锁防击穿（生产标准）（2026-12-09）

> 状态：**已实现并验证（2026-12-09）**。104 条单测全过（新增 4 条缓存测试）。
> 管理端 6 列表 + 用户端商品列表/搜索/评价分页/我的订单均已接入 SQL 分页 + Redis 缓存 + Redisson 锁防击穿。
> 实测：商品 total=166、评价 total=19、订单总览 total=1，三类缓存 key 正确建立；
> 用户端订单 status 过滤下推到 SQL（不在内存过滤，保证分页正确）。
> 缓存失效覆盖：商品增删改上下架 / 用户封禁 / 订单支付取消收货发货退款 / 评价新增审核通过拒绝。
> 触发原因：7 个管理端/商家端列表页全部一次性全量拉取（用户/商家/商品/订单/AI用量 + 商家端商品/订单），
> 每次都打到 DB。按生产标准做 SQL 分页 + Redis 缓存，并用 Redisson 锁防缓存击穿。

## 0. 现状调研

| 列表页 | 前端 API | 后端接口 | SQL 分页 | 缓存 |
|---|---|---|---|---|
| 管理端 用户管理 | `/user/list` | `UserController.getUserList` | ✗ 全量 | ✗ |
| 管理端 商家管理 | `/user/list?role=1` | 同上 | ✗ | ✗ |
| 管理端 商品管理 | `/product/admin/list` | `ProductController.getAllProducts` | ✗（Service 层有但 Controller 没传分页） | ✗ |
| 管理端 订单管理 | `/order/admin/list` | `OrderController.getAllOrders` | ✗ | ✗ |
| 管理端 AI 用量 | AI 服务 `/api/usage?days=N` | 按天聚合最多 7 条 | **天然只有7条，不需要分页** | — |
| 商家端 商品列表 | `/product/merchant/list` | `ProductController.getMerchantProducts` | ✗ | ✗ |
| 商家端 订单管理 | `/order/merchant/list` | `OrderController.getMerchantOrders` | ✗（内存 stream 过滤 status） | ✗ |

**已有基础设施**：Redisson（`RLock` + `RMapCache`），秒杀模块已用锁，可直接复用。

## 1. 设计目标

1. **SQL 分页**：所有列表真正 `LIMIT offset,size` + `COUNT(*)`，不内存分页（面试要点）；
2. **Redis 缓存**：首次查 DB → 写缓存 → 后续查缓存，TTL 5 分钟；
3. **锁防击穿**：缓存过期瞬间只放一个请求查 DB，其余等待后读缓存；
4. **缓存一致性**：写操作（上下架/发货/改状态/封禁）后主动失效相关列表缓存；
5. **降级**：Redis 挂了直接查 DB（宁可慢不可错），锁失败也降级 DB。

## 2. 缓存 Key 设计

```
petmall:cache:list:{scope}:{filterHash}
  scope = user / merchant / product / order
  filterHash = 所有筛选参数（role/status/categoryId/merchantId/keyword/sort/page/size）的规范化拼接后 MD5
  示例：petmall:cache:list:order:a3f2c1d9
```

**为什么把 page/size 放进 key**：不同页不同缓存项，避免"查第2页把第1页缓存冲掉"。
代价是同维度多页多 key，但 TTL 5 分钟自动清，且写操作时按前缀批量失效。

**value**：JSON 序列化的 `{list, total}`（用 Jackson，项目已有）。

**TTL**：5 分钟 + 随机抖动（±30 秒），防同一时刻大量 key 同时过期造成雪崩。

## 3. 缓存 + 锁的查询流程（防击穿核心）

```
getList(params):
  key = cacheKey(params)
  ① 读缓存 → 命中直接返回
  ② 未命中 → 取 Redisson 锁 lock:{key}（tryLock 3s）
     ②-a 拿到锁 → 双重检查缓存（等锁期间别人可能已填）
                 → 仍没有 → 查 DB（SQL LIMIT + COUNT）
                 → 写缓存（TTL 5min+抖动）→ 返回
     ②-b 没拿到锁 → sleep 50ms → 重试读缓存（最多 3 次）
                 → 还不命中 → 降级直接查 DB，不写缓存
  ③ Redis 异常 → 整个缓存层跳过，直接查 DB（降级）
```

**为什么不是简单 `lock.lock()`**：用 `tryLock(3s)` 避免一个请求卡住时所有请求排队雪崩；
降级路径保证缓存层永远不会让接口不可用。

## 4. 缓存失效（最关键的工程点）

写操作后必须清理相关列表缓存，否则用户看到旧数据：

| 写操作 | 失效的缓存前缀 |
|---|---|
| 用户封禁/解封、创建商家、改角色 | `petmall:cache:list:user:*` |
| 商品上架/下架/新增/编辑 | `petmall:cache:list:product:*` |
| 订单发货/取消/退款/支付成功 | `petmall:cache:list:order:*` |
| 评价审核通过/拒绝 | 评价数变了 → `petmall:cache:list:product:*` |

**失效实现**：Redisson `RKeys.getKeysByPattern(prefix + "*")` + 批量 delete。
放在各 Service 的写方法末尾（不是 Controller），保证所有调用路径都覆盖。

**最终一致性**：缓存 5 分钟 TTL 是最后兜底——即使某处忘了失效，最多脏 5 分钟。

## 5. 抽象设计

| 层 | 新增/改动 |
|---|---|
| **新类** `common/CacheListHelper.java` | 泛型方法 `get(key, Supplier<T> loader, Class<T> type)`：封装读缓存→锁→双重检查→查DB→写缓存→降级全流程；`invalidate(prefix)`：批量删 key |
| **Mapper** | 4 个 Mapper 加 `selectPage(@Param(...offset,size))` + `countXxx()`；ProductMapper 复用现有 `listOrderAndPage` |
| **Service** | 各 `getXxxList(params, page, size)` 改调 Mapper 的 SQL 分页，经 CacheListHelper 包装 |
| **Controller** | 7 个接口加 `page/size` 参数（默认值 1/10，上限 50），返回 `{list,total,pageNum,pageSize}` |
| **前端** | 7 个页面加分页组件（机械改动）；注意返回结构从数组变成对象，load 方法要取 `.list` |
| **单测** | CacheListHelper 用 mock Redis 测：命中/未命中/锁等待/Redis故障降级/失效批量删 |

## 6. 验证清单

- [ ] SQL 分页：DB 日志确认 `LIMIT ?,?` 而不是全量 SELECT；
- [ ] 缓存命中：第一次查后 Redis 有 key，第二次查 DB 日志无 SELECT；
- [ ] 防击穿：并发 20 个请求同时查冷 key，DB 只查 1 次（看日志计数）；
- [ ] 缓存失效：商品下架后立刻刷新列表，缓存已清、DB 重查、状态最新；
- [ ] 降级：停 Redis，所有列表照常返回（走 DB），不报错；
- [ ] 前端 7 个页面翻页正常、总数正确、筛选后重新从第1页开始；
- [ ] 单测 + 回归全过。

## 7. 明确不做

- 不做"缓存预热"（列表维度太多，预热收益低）；
- 不做多级缓存（本地 Caffeine + Redis）——单体服务，一层 Redis 够；
- 不做游标分页（cursor）——管理端要跳页，offset 分页更直观；
- 不改 AI 用量页（天然最多 7 条）；
- 不改已有的评价分页（已上线验证，结构统一为 `{list,total}` 即可）。

## 8. 风险与取舍

| 风险 | 处理 |
|---|---|
| filterHash 参数顺序不一致导致缓存穿透 | 所有参数按 key 排序后拼接再 MD5 |
| 缓存 value 里实体类字段变更 | 用 Jackson JSON，加字段后旧缓存反序列化兼容（缺失字段为 null） |
| Redisson 锁等待期间缓存没填 | 双重检查 + 降级 DB，不会阻塞用户 |
| 批量删 key 用 KEYS 命令阻塞 Redis | 用 `RKeys.getKeysByPattern()` 底层 SCAN，不用 KEYS |
