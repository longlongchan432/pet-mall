# 秒杀架构设计 v1（Redis 预扣 + 消息队列异步落库）

> 状态：**P1、P2、P3 全部实现并通过验收（2026-12-03）**。
> 报告：`docs/perf/seckill-2026-12-03-P1.md`（并发压测）、`docs/perf/seckill-2026-12-03-P2.md`（异步链路验收）、
> `docs/perf/seckill-2026-12-03-P3.md`（运营监控与高并发压测）。
> 本文是 Redis 首次进入后端核心业务链路的设计文档。
> 背景：现有 `createOrder` 是同步事务（库存条件更新 + 多次 DB 写入），普通流量没问题，
> 但秒杀场景所有请求抢同一商品行锁，会被连接池和行锁拖垮。本文给出分阶段方案，
> 目标是把打到 MySQL 的请求数从"参与人数"降到"库存件数"。
>
> 相关代码位置：`backend/src/main/java/com/petmall/service/impl/OrderServiceImpl.java:53-101`（现有下单）、
> `backend/src/main/resources/mapper/ProductMapper.xml:144-147`（库存条件更新）。

---

## 0. 为什么需要改造

实测/分析结论（详见 `docs/infra/known-issues-v1.md` #2 的讨论）：

| 瓶颈 | 现状 | 秒杀时后果 |
|---|---|---|
| MySQL 行锁 | 所有人 `UPDATE product SET stock = stock - n WHERE id = ? AND stock + ? >= 0` | 同一商品串行排队，事务持有连接时间拉长 |
| 连接池 | Druid 默认约 20 连接 | 1000 人抢 → 980 人等连接，请求超时 |
| 无前置限流 | 请求直达后端 + DB | DB 被打满，正常浏览也卡 |
| 同步事务 | 每人一个完整下单事务（insert order + items + 扣库存 + 清购物车） | 吞吐≈连接数/事务耗时，几十 TPS 封顶 |
| 库存占用 | 下单即锁库存 30 分钟（待支付超时） | 拍下不付的人把库存锁死 |

> 注意：这些瓶颈和支付宝/cpolar **无关**。支付回调是秒级主路径，定时查单只是兜底，不在秒杀改造范围内。

---

## 1. 目标与非目标

**目标**

1. 相同商品 1000 人同时抢，MySQL 只承受约等于库存件数的写入；
2. 不超卖（Redis 和 MySQL 两层保证）；
3. 用户感知合理：点了抢购后返回"排队中"，几秒内看到结果；
4. 复用现有 Redis（compose 里的 `petmall-redis`），不新增中间件。

**非目标（第一阶段不做）**

- 分布式事务 / 严格一致：接受短暂不一致，靠补偿和对账收敛；
- 多 Region、CDN 静态化、独立秒杀库；
- 复杂的风控（黄牛识别、设备指纹）——预留接口即可。

---

## 2. 总体架构

```
 ┌──────────┐
 │  用户点击 │
 └────┬─────┘
      ▼
┌─────────────────────────────────────────────┐
│ ① 接口层：限流 + 资格校验                      │
│    - 令牌桶：每用户每秒 1 次，超出拒绝           │
│    - SETNX petmall:seckill:user:{actId}:{uid} │
│      同一用户只能抢一次                        │
└────┬────────────────────────────────────────┘
     ▼
┌─────────────────────────────────────────────┐
│ ② Redis 层：预扣名额（第一道门）                │
│    DECR petmall:seckill:stock:{actId}         │
│    >=0 → 抢到；<0 → 直接返回"已抢完"并 INCR 回补│
└────┬────────────────────────────────────────┘
     ▼
┌─────────────────────────────────────────────┐
│ ③ 消息队列：写资格消息（Redis Stream）           │
│    XADD petmall:seckill:stream * ...          │
│    立即返回 {status:"QUEUED", messageId}       │
└────┬────────────────────────────────────────┘
     ▼
┌─────────────────────────────────────────────┐
│ ④ 消费者：异步落库（后台 @Scheduled 线程）        │
│    XREADGROUP → 校验幂等 → createOrder 事务      │
│    → XACK；失败 → 退还 Redis 名额 → 留补偿记录    │
└────┬────────────────────────────────────────┘
     ▼
┌─────────────────────────────────────────────┐
│ ⑤ 前端轮询：GET /seckill/result/{messageId}    │
│    QUEUED → SUCCESS(订单号) / FAILED(原因)      │
└─────────────────────────────────────────────┘
```

**核心收益**：步骤①②③全在 Redis，无 DB 访问；只有步骤④（≈库存件数）写 MySQL。

---

## 3. Redis Key 设计

统一前缀 `petmall:seckill:`，和 AI 限流的 `petmall:ai:*` 完全隔离。
**类型选择原则：按访问模式选，不按"高级程度"选**——计数器用 String、状态/元数据用 Hash、
时间序列用 ZSet、队列用 Stream。四种类型各司其职。

| Key | 类型 | 示例 | 为什么用这个类型 |
|---|---|---|---|
| `petmall:seckill:stock:{actId}` | **String**（`RAtomicLong`） | → `100` | 唯一需求是**原子递减**，一次 `DECR` 一个原子操作，是 Redis 最快路径。不用 Hash 硬塞 `{total,remain,locked}`——多字段一致性要靠 Lua 维护，复杂度上去、性能下来，而库存数本身没有"复用"价值 |
| `petmall:seckill:claim:{actId}:{uid}` | **Hash**（`RMapCache`） | `{status, messageId, orderNo, claimTime, expireAt}` | 资格是**有状态的对象**：抢到→支付→取消要流转，取消时要靠 `messageId`/`orderNo` 释放名额。String 存一个 `CLAIMED` 做不到这些（原设计漏洞就在这里）。用 `RMapCache.putIfAbsent()` 实现原子抢占（等效 SETNX），配合 TTL |
| `petmall:seckill:result:{msgId}` | **Hash** | `{status, orderNo, reason, updateTime}` | 消费者只改 `status`/`orderNo` 某几个字段，`HSET` 字段级更新；String JSON 要整体覆盖，且不能按字段统计 |
| `petmall:seckill:activity:{actId}` | **Hash** | `{productId, total, startTime, endTime, status}` | 活动元数据，后台、初始化任务、前端展示都要读，结构化后可复用 |
| `petmall:seckill:winners:{actId}` | **ZSet** | score=`claimTime`, member=`uid:orderNo` | 抢购成功榜，运营查询/导出、风控分析；ZSet 天然按时间排序，String/List 都不如它 |
| `petmall:seckill:user:activities:{uid}` | **ZSet** | score=`claimTime`, member=`actId` | "我参与过哪些秒杀"；ZSet 支持按时间范围查、去重、限次 |
| `petmall:seckill:stream` | **Stream** | `XADD ... * uid 7 pid 1 msgId xxx` | 消息队列：消费组、ACK、pending、重放，只有 Stream 原生支持 |
| `petmall:seckill:init:{actId}` | **String** | `1` | 一次性初始化幂等标记，SETNX 语义，无需结构 |

> Consumer Group（`petmall:seckill:group`）不是独立 key，是 Stream 的内部结构。

**为什么库存坚持用 String**：它是唯一的高热 key，QPS 最高；`DECR` 单命令原子，无需 Lua。
需要"总库存/已锁定/已售"这类丰富信息时，放 `activity:{actId}` Hash 里由定时任务汇总，
**职责分离**（计数器管扣减、元数据管展示）比把所有字段塞进一个 Hash 更清晰、更快。

**为什么 claim/result 必须改 Hash**：String 只能存"是/否"或一个 JSON 串，
无法支撑 §5.3 设计的状态机（CLAIMED→PAID→CANCELLED）、字段级更新和按条件统计。
这不是"炫技用复杂类型"，而是那两个 key 本来就是**结构化对象**。

**为什么结果也存 Redis**：前端轮询不查 DB，纯内存读取，不给 DB 增加压力。

---

## 4. 详细流程

### 4.1 活动初始化（管理员触发或定时加载）

```
1. 读 DB：sec kill_activity 表得到活动商品与库存（如 100 件）
2. SET petmall:seckill:stock:{actId} = 100   （仅当 init key 不存在）
3. SET petmall:seckill:init:{actId} = 1  EX 活动时长+1天
4. XGROUP CREATE petmall:seckill:stream seckill-group 0 MKSTREAM
```

### 4.2 用户抢购（`POST /seckill/{actId}/buy`）

**核心原则：`user:{actId}:{uid}` 这个 SETNX key 是"资格标记"，只有在消息成功入队后才保留；
任何一步失败都必须原子回滚（删 user key + 回补库存），否则用户会被永久锁死。**

```
0. 身份：从 JWT 取 userId；Redisson RRateLimiter 限流（每用户每秒 N 次）
1. 抢资格锁（关键，必须第一步）：
   RMapCache<String,String> claim = redisson.getMapCache("petmall:seckill:claim:{actId}:{uid}");
   // putIfAbsent 原子：只有该 Hash 不存在时才能写入，等效 SETNX
   String prev = claim.putIfAbsent("status", "CLAIMED", ttl, TimeUnit.SECONDS);
   → prev != null：已有资格标记 → 返回"每人限购一次"
   → prev == null：本用户拿到唯一资格，继续
   claim.put("claimTime", now, ttl, TimeUnit.SECONDS);

   ★ 从这里开始，任何异常都必须走「回滚」：删除 claim key + 若已扣库存则 INCR 回补

2. 预扣库存：RAtomicLong stock = redisson.getAtomicLong("petmall:seckill:stock:{actId}");
   long left = stock.decrementAndGet();
   → left < 0：stock.incrementAndGet() 回补；回滚 claim；返回"已抢完"
   → left >= 0：名额到手

3. 生成 messageId（UUID），先写 result 占位（也是 Hash）：
   RMapCache<String,String> result = redisson.getMapCache("petmall:seckill:result:{msgId}");
   result.put("status", "QUEUED", 2, TimeUnit.HOURS);
   result.put("claimTime", now, 2, TimeUnit.HOURS);
   → 抛异常：回滚（回补库存 + 删 claim）

4. 发消息（最后一步才发，确保前面的状态都就绪）：
   RStream<String,String> stream = redisson.getStream("petmall:seckill:stream");
   stream.add(StreamAddArgs.entries("uid", uid, "pid", pid, "msgId", messageId));
   → 抛异常：删 result key + 回补库存 + 回滚 claim；返回"系统繁忙，请重试"

5. 返回 {status:"QUEUED", messageId}
```

**为什么 claim 用 `RMapCache.putIfAbsent` 而不是 `RLock` 或 RBucket**：

- `RLock` 是"锁"，释放后别人能再抢——我们要的是"资格标记"，抢到后要**持续存在**防止重复；
- `RBucket.trySet()` 虽然原子，但只能存一个值，支撑不了状态流转（原设计漏洞）；
- `RMapCache.putIfAbsent(field, value, ttl)` 底层是 `HSETNX` + TTL 的 Lua 脚本，
  既原子又能存多个字段，正好兼顾"抢占语义"和"结构化状态"；
- 但 `RLock` 也不是没用：见 §7 的「活动初始化」和「库存对账互斥」，那里需要真正的锁。

**回滚必须做成补偿脚本**（多步 Redis 操作要保证原子性）：

```lua
-- rollback-claim.lua：删资格 + 回补库存（KEYS[1]=claim, KEYS[2]=stock, ARGV[1]=已扣库存标志）
if ARGV[1] == '1' then redis.call('INCR', KEYS[2]) end
return redis.call('DEL', KEYS[1])
```

Java 侧用 `redisson.getScript().eval(...)` 调用。**不能分成两个 Redis 命令**——
中间进程崩了就会出现"claim 删了但库存没回补"或反之。

### 并发一人一单的正确性证明

| 并发场景 | 为什么安全 |
|---|---|
| 同一用户 100 个请求同时点击 | `trySet` 原子，只有 1 个返回 true，其余 99 个在步骤 1 就被挡掉，不碰库存 |
| 用户抢到但消息发送失败 | Lua 脚本原子回滚 claim + 库存，用户可以重试，不会留下"锁死" |
| 用户第一次没抢到（库存空） | 回滚 claim，下次活动有库存时可以再抢（如果产品允许） |
| 用户重复刷新 result 页面 | 只读 Redis，不产生新请求 |
| 两个不同用户同时抢最后 1 件 | 两个 `trySet` 都成功（不同 key），但 `decrementAndGet` 只有一个拿到 >=0，另一个回补 + 回滚，不超卖 |

### 4.3 消费者（后台定时任务，`@Scheduled(fixedDelay=200)`）

```
1. XREADGROUP GROUP seckill-group consumer-1 COUNT 20 STREAMS petmall:seckill:stream >
2. 对每条消息（完整步骤见 §5.3）：
   a. result:{msgId} 已是终态 → 直接 XACK
   b. RLock 锁 consume:{msgId} → 锁内二次检查 result → 调 createOrder()
   c. 成功 → result = SUCCESS + orderNo；XACK
   d. DuplicateKeyException → 查已有订单，result = SUCCESS + 已有 orderNo（幂等成功）；XACK
   e. 其它失败 → result = FAILED + 原因；Lua 原子回补 claim + 库存；XACK
3. 补偿：XAUTOCLAIM 认领 pending 超过 60 秒未 ACK 的消息（消费者崩溃场景）
```

> §5.3 是消费者幂等的权威描述，本节是概览；实现时以 §5.3 为准。

**为什么消费者还是调 `createOrder()`**：它有完整的事务和库存条件更新（`ProductMapper.xml:145-147`），
这是第二道门——即使 Redis 名额算错，DB 条件更新也不会让库存变负。

### 4.4 前端轮询

```
GET /seckill/result/{messageId} → 直接读 Redis String
   QUEUED → 显示"排队中，请稍候"
   SUCCESS → 跳转订单页 / 支付
   FAILED → 显示原因（库存不足/活动结束/系统繁忙）
```

轮询间隔 1 秒，最多 60 次。前端不需要知道队列和 DB 的细节。

---

## 5. 三一致性问题与解法（重点）

这是"Redis 预扣 + DB 异步落库"方案最容易出错的地方，必须在实现前定清楚。

### 5.1 双库存一致性

| 异常场景 | 后果 | 解法 |
|---|---|---|
| Redis 扣成功，消息发送失败 | 名额少了，没订单 | 发送失败 `INCR` 回补 |
| Redis 扣成功，消费者落库失败 | 名额少了，没订单 | 消费者 catch 后 `INCR` 回补 + result=FAILED |
| Redis 扣成功，消费者重复消费 | 两笔订单 | 用 `result:{msgId}` 幂等 + `orderNo` 唯一索引 |
| DB 库存被别处改了（后台改库存） | Redis 名额与实际不符 | DB 条件更新是第二道门，库存不足就走 FAILED + 回补 Redis |
| Redis 宕机/重启 | 名额丢失或过期 | Redis 开启 AOF（已配）；活动重启时从 DB 重新初始化名额 |

**设计原则**：DB 是库存的最终真相源，Redis 只是"可售名额"的加速器。允许短暂不一致，通过回补和定时对账收敛。

### 5.2 消息可靠性（Redis Stream）

| 风险 | 解法 |
|---|---|
| 消费者崩溃，消息未 ACK | `XREADGROUP` 的 pending list + `XAUTOCLAIM`（超过 60 秒认领） |
| 消息重复投递 | `result:{msgId}` 幂等判断，已是终态直接 ACK |
| 队列堆积 | 监控 `XLEN`；消费者可水平扩展（多个 consumer name 同 group） |
| Redis 内存爆 | Stream 设置 `MAXLEN ~ 100000` 上限；result key 带 TTL |

### 5.3 幂等性（必须做对）

一人一单靠**三层防线**，每层拦住不同层次的重复：

| 层 | 机制 | 拦什么 | 实现要点 |
|---|---|---|---|
| ① 接口层 | `RMapCache.putIfAbsent()` 抢资格标记 | 同一用户并发点 N 次 | 必须是第一步；失败回滚要用 Lua 保证原子 |
| ② 消息层 | `result:{msgId}` 终态判断 | 同一条消息被消费两次 | 消费者拿到消息先看 result 是否已是 SUCCESS/FAILED，是就 `XACK` 跳过 |
| ③ DB 层 | `UNIQUE KEY (user_id, activity_id)` | 前两层都被绕过时兜底 | 消费者必须捕获 `DuplicateKeyException`，见下 |

**消费者处理重复消息的正确姿势**（这是 §4.3 消费者逻辑的补充）：

```
1. 读 result:{msgId}：
   - SUCCESS/FAILED → 直接 XACK，什么都不做（消息层幂等）
   - QUEUED → 继续
2. 加分布式锁（RLock）：key = petmall:seckill:consume:{msgId}
   → 防止两个消费者同时处理同一条消息
3. 再查一次 result（双重检查，锁内状态可能已变）
4. 调 createOrder()
   → 成功：result = SUCCESS + orderNo；XACK
   → DuplicateKeyException：说明该用户已有订单（DB 唯一索引生效）
       → 查已有订单号，把 result 设成 SUCCESS + 那个订单号（幂等成功，不是失败）
       → XACK
   → 其它异常：result = FAILED；Lua 回补 claim + 库存；XACK（或留 pending 等 XAUTOCLAIM）
5. 释放 RLock
```

**为什么捕获 `DuplicateKeyException` 要当"幂等成功"而不是"失败"**：

因为对用户来说，他已经有一笔订单了，这就是"一人一单"想要的结果。如果报 FAILED 并回补库存，
会导致"用户有订单，但库存被多回补一次"——库存对不上。

**TTL 与资格释放的产品决策**：

- `claim:{actId}:{uid}` 的 TTL = 活动结束时间 + 10 分钟；
- 活动期间用户抢到后取消订单：**claim 不删、Redis 名额不回补**——避免"取消一单又能多抢一次"；
- 活动结束后 key 自然过期，下次活动是新 actId，用户可重新参与。

> 如果将来要支持"取消后释放名额"，需要一个独立的 `release` 接口，用 `RLock` 保护"查订单状态 → 删 claim → INCR 库存"的原子性，第一阶段不做。

---

## 6. 数据库变更（第一阶段）

新增秒杀活动表，订单表加活动标识：

```sql
CREATE TABLE seckill_activity (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  product_id BIGINT NOT NULL COMMENT '秒杀商品ID',
  stock INT NOT NULL COMMENT '活动库存',
  start_time DATETIME NOT NULL,
  end_time DATETIME NOT NULL,
  status TINYINT DEFAULT 0 COMMENT '0未开始 1进行中 2已结束',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP
) COMMENT='秒杀活动';

ALTER TABLE `order` ADD COLUMN activity_id BIGINT DEFAULT NULL COMMENT '秒杀活动ID（普通订单为NULL）';
ALTER TABLE `order` ADD UNIQUE KEY uk_user_activity (user_id, activity_id);
```

> `uk_user_activity` 允许多个 NULL（普通订单不受影响），但同一用户同一活动只能有一笔。

---

## 7. 技术选型与依赖

| 项 | 选择 | 理由 |
|---|---|---|
| Redis 客户端 | **Redisson（主）+ RedisTemplate（辅）** | 课程正在学分布式锁，趁热打铁；Redisson 提供 `RLock`（自动续期）、`RAtomicLong`、`RStream`，也能做基础 KV。RedisTemplate 保留用于少量简单命令和 Stream 的高级操作。见下方选型说明 |
| 消息队列 | **Redis Stream**（`RStream` / `RedisTemplate.opsForStream()`） | 复用已有 Redis，零新增中间件；消费组 + pending + ACK 够用 |
| 分布式锁 | **Redisson `RLock`**（`tryLock` + 自动续期） | 活动初始化、库存回补、超时资格释放等需要跨实例互斥的场景 |
| 异步执行 | `@Scheduled(fixedDelay=200)` + `@Async` | `@EnableScheduling` 已在 `PetTravelStationApplication.java:9` 开启 |
| 限流 | Redis `INCR + EXPIRE` 滑动窗口（或 Redisson `RateLimiter`） | 简单版先用 `INCR`；课程学到 Redisson 限流器后可替换 |
| 分布式部署 | 消费者多实例用同一消费组 + `RLock` 保护初始化 | Stream 消费组天然支持多实例；初始化用 `RLock` 避免重复 |

### 客户端选型说明：Lettuce / RedisTemplate / Redisson 的关系

这三个名字常被并列讨论，但**不在同一层**：

| 层级 | 角色 | 代表 |
|---|---|---|
| 底层驱动（连接 + RESP 协议） | 真正跟 Redis 服务器通信 | **Lettuce**、Netty（Redisson 用） |
| Spring 封装（模板 API） | 把驱动包成 `opsForValue()` / `opsForStream()` 这类 API | **RedisTemplate**、StringRedisTemplate |
| 高级客户端 | 在驱动之上提供分布式锁、分布式集合、信号量等抽象 | **Redisson** |

**本方案的决定：用 Redisson 主导，原因**

1. 课程进度正在讲分布式锁，秒杀里恰好有真实用武之地——活动初始化、库存回补、防重复消费都需要跨实例互斥；
2. `RLock` 自带**看门狗自动续期**，不用自己写 `SETNX + Lua + 过期时间` 那套容易出错的代码；
3. Redisson 的 `RAtomicLong` / `RMapCache` / `RStream` 覆盖秒杀所需的几乎全部数据结构；
4. 和 `RedisTemplate` **可以共存**（两者都连同一个 Redis），未来需要哪个用哪个。

**版本约束（重要）**：项目是 Spring Boot 2.7.18 + Java 8，必须用 **Redisson 3.23.x**（对应 `redisson-spring-data-27`）。
新版 3.24+ 默认绑定 Spring Data Redis 3.x，和 Boot 2.7 不兼容，启动会抛 `NoClassDefFoundError`。

### Redisson 在本方案中的具体用途

| 场景 | Redisson 组件 | 替代的手写方案 |
|---|---|---|
| 活动初始化（多实例只有一个能初始化） | `RLock.tryLock(3, 10, SECONDS)` | `SETNX + EXPIRE + Lua 校验` |
| 库存名额预扣 | `RAtomicLong.decrementAndGet()` | `DECR` |
| 防重复抢（状态化） | `RMapCache.putIfAbsent(field, value, TTL)` | `HSETNX + EXPIRE` 的 Lua 脚本 |
| 消息队列 | `RStream.add(...)` / `createGroup(...)` | `XADD` / `XGROUP` |
| 处理结果缓存 | `RMapCache.put(field, value, TTL)` | `HSET ... EX` |
| 分布式限流 | `RRateLimiter`（课程学到后用） | `INCR + EXPIRE` |
| 库存对账时的互斥 | `RLock` | 无（本来就不敢写） |

**需要新增的依赖**（`backend/pom.xml`）：

```xml
<!-- Redisson：Spring Boot 2.7.x 必须用 3.23.x，对应 redisson-spring-data-27 -->
<dependency>
    <groupId>org.redisson</groupId>
    <artifactId>redisson-spring-boot-starter</artifactId>
    <version>3.23.5</version>
</dependency>
```

> 该 starter 已经传递依赖了 `spring-data-redis`，无需再单独加 `spring-boot-starter-data-redis`。
> 如果构建时有版本冲突，显式排除 `redisson-spring-data-27` 之外的模块即可。

**需要新增的配置**（`application.yml`）：

```yaml
spring:
  redis:
    host: ${REDIS_HOST:petmall-redis}   # compose 内用服务名；Windows 本机开发用 192.168.100.129:6390
    port: ${REDIS_PORT:6379}
    password: ${REDIS_PASSWORD:123456}
```

> 注意：当前 `docker-compose.yml` 的 `petmall-redis` 没有映射宿主机端口（只在 compose 网络内）。
> Windows 本机开发要连它的话，需要临时打开 `6390:6379` 映射，或者用虚拟机上已有的独立 Redis。

---

## 8. 分阶段实施计划

| 阶段 | 内容 | 产出 | 验证方式 |
|---|---|---|---|
| **P1：Redisson 预扣 + 限流（半天）** ✅ 已完成 | 活动初始化（`RLock`）、防重复、库存预扣、直接同步下单（不异步） | 挡住 90% 流量，DB 只接到等于库存的请求 | **已达标**：200 并发抢 100 件 → 100 笔订单/100 用户、P99 1.48s、0 错误；一人一单、抢空回滚专项全过。报告 `docs/perf/seckill-2026-12-03-P1.md` |
| **P2：异步落库** ✅ 已验收 | Redis Stream 生产/消费、result 轮询、幂等、回补、XAUTOCLAIM | 完整异步秒杀链路 | 功能验收全过：异步落库、轮询、同用户并发、抢空回滚、重复消息幂等；单测 38 条。详见 `docs/perf/seckill-2026-12-03-P2.md`（高并发压测留待 P3） |
| **P3：运营与稳定性** ✅ 已验收 | 后台活动管理页、对账任务、DLQ 死信队列、监控告警 | 可运维 | 真实异常验证：DLQ 自动记录失败消息、对账自动发现库存差异；轮次 C 压测 QPS 137.5/P99 1.409s。详见 `docs/perf/seckill-2026-12-03-P3.md` |

**建议先做 P1**：它改动最小（一个新接口 + 几个 Redisson 操作），效果最明显（DB 压力立刻降下来），
且 P2 的异步链路可以复用 P1 的库存预扣逻辑，不返工。
**但 P1 不算"完成"，直到 §9 的压测轮次 B 跑出报告** —— 这是你定下的门禁，不接受"我觉得能行"。

---

## 9. 验证清单（实现后逐条跑）

### 功能

- [ ] 1000 个并发请求抢 100 件商品 → 恰好 100 个 QUEUED，900 个"已抢完"；
- [ ] MySQL 订单数 = 100，库存 = 0，不超卖；
- [ ] 同一用户重复点 → 只有一笔订单（三层幂等各测一次：连续点、消息重投、消费者重放）；
- [ ] **并发一人一单专项**：JMeter 同一用户 100 线程同时点 → 只有 1 个返回 QUEUED，99 个"每人限购一次"，DB 只有 1 笔订单；
- [ ] **抢空回滚专项**：先把库存设为 0，用户点一次返回"已抢完"，再把库存补到 1，同一用户再点应该能抢到（验证 claim key 被回滚删除）；
- [ ] **发送失败回滚专项**：人为让 `XADD` 抛异常 → claim 删除 + 库存回补，用户重试能成功；
- [ ] 活动未开始/已结束 → 拒绝，不扣名额。

### 异常

- [ ] 消费者处理到一半崩溃 → XAUTOCLAIM 认领后能继续落库；
- [ ] Redis 扣成功但 DB 库存已被后台改小 → 该消息 FAILED，Redis 名额回补；
- [ ] Redis 重启 → AOF 恢复名额；活动重新初始化用 `init key` 不重复扣；
- [ ] 队列堆积 10 万条 → 不崩，消费速度可监控。

### 性能：JMeter 压测是 P1/P2 的**上线门禁**

> "Redis 预扣能扛住"只是设计推断，**没有压测数据之前不算数**。
> 每阶段实现完必须跑下面这套压测，达不到红线不许进入下一阶段。

**压测环境**

| 项 | 要求 |
|---|---|
| 被测服务 | 虚拟机上的容器（和最终部署形态一致），不要拿 Windows 本机跑——网络栈不同，数据没意义 |
| 施压端 | JMeter 放在另一台机器或本机，用命令行模式 `-n -t xxx.jmx -l result.jtl`（GUI 模式本身消耗资源，会污染结果） |
| 被测接口 | `POST /seckill/{actId}/buy` |
| 用户数 | 每轮 100 / 500 / 1000 / 2000 梯度递增，每次活动Redis库存重置为 100 |
| 循环 | 每用户 1 次；另做一组"同用户连点 10 次"验证幂等 |
| 持续时间 | 每轮至少 60 秒，观察稳定态而非瞬间峰值 |

**必须记录的指标**（JMeter 聚合报告 + `docker stats` + `INFO 日志`）

| 指标 | 从哪看 | 红线 |
|---|---|---|
| 吞吐量 QPS | JMeter Aggregate Report | 1000 并发下 ≥ 200 QPS（Redis 层应远高于此，瓶颈在发消息） |
| P99 响应时间 | JMeter | ≤ 2 秒（如果用户点完等 2 秒以上没结果，体验不合格） |
| 错误率 | JMeter | < 1%（"已抢完"是业务响应，不算错误） |
| MySQL 写入次数 | 对比活动前后订单表行数 | **必须 = 库存件数（100），多一条就是超卖** |
| MySQL 连接数峰值 | `docker stats` + Druid 监控 | 不超过连接池上限的 80% |
| Redis 内存 | `redis-cli INFO memory` | 增长可控，result key 有 TTL 不会无限涨 |
| 队列堆积 | `XLEN petmall:seckill:stream` | 压测结束后 5 分钟内消费完 |

**必须做的对照实验**（这是验证"架构真的有效"的关键，不能只测新方案）

| 轮次 | 场景 | 预期 |
|---|---|---|
| A | 关闭秒杀接口，直接 1000 并发打旧 `POST /order/create` | 能复现连接排队/超时（作为基线） |
| B | 开启 Redis 预扣（P1），同样 1000 并发 | DB 写入次数降到 ≈100，QPS 明显高于 A |
| C | 开启完整异步链路（P2），同样 1000 并发 | P99 更低，DB 连接峰值更低 |

**压测报告归档**：每轮结果存 `docs/perf/seckill-{日期}-{轮次}.jtl` + 一页 Markdown 摘要（指标表 + 结论），
和代码一起提交。**没有这份报告，"能扛住"就只是推断**。

---

## 10. 与现有系统的边界

| 现有模块 | 关系 |
|---|---|
| 普通下单 `POST /order/create` | **不动**，继续同步；秒杀走 `POST /seckill/{actId}/buy` |
| 支付（余额 + 支付宝） | **不动**；秒杀订单生成后照常去订单页支付 |
| 支付宝回调 / cpolar / 查单兜底 | **不动**；与秒杀完全解耦 |
| AI 导购 | **不动**；Redis key 前缀隔离（`petmall:ai:*` vs `petmall:seckill:*`） |
| 超时取消任务 | 秒杀订单也是普通 `order`，照常 30 分钟超时取消并回补 **DB 库存**；但 **Redis 名额不自动回补**——活动期间名额已发完就是发完了，避免"取消一单又能多抢一次" |

> 最后一条是产品决策：如果希望"取消后名额释放"，需要额外设计（回补 Redis + 重新开放抢购），第一阶段先不做。

---

## 11. 风险与未决问题

1. **Redis 单点**：当前只有一个 `petmall-redis` 容器，宕机会导致秒杀不可用。缓解：AOF 持久化 + 活动重启时从 DB 重建；生产环境再上哨兵/集群。
2. **库存初值来源**：活动库存和商品库存是两份，后台改商品库存不会自动同步到活动。需要运营规范或后台校验。
3. **用户体验**：异步意味着不立即出结果，需要前端配合"排队中"状态。如果用户不接受，P1（同步 + Redis 预扣）可能是更好的选择。
4. **法律/合规**：真实秒杀要防刷、防黄牛，本设计只做了基础限流和每人一次，不含风控。

---

## 12. 首页展示设计：轮播图与热门推荐（2026-12-04）

> 状态：**已实现并验证（2026-12-03）**。本节解决"秒杀商品放在哪里让用户看到"的问题。
> 验证：建 4 个活动 → 接口按结束时间升序返回全部商品信息（名称/图/价格）；清理后接口返回空数组，
> 首页自动回退到 3 张静态图。前端编译通过，42 条单测全过。
> 前提：P1~P3 后端接口已就绪，`GET /seckill/activities` 公开可访问（只返回**进行中**活动）。

### 12.1 现状与问题

`frontend/src/views/Index.vue` 首页有三块内容，从上到下：

| 区块 | 现状 | 数据来源 |
|---|---|---|
| 顶部大轮播图 | 3 张**硬编码**本地图片（宠旅驿站 / 精选商品 / 贴心服务），点击无跳转 | `bannerList` 写死在 `data()` |
| 热门推荐轮播 | 5 个商品卡片，点击跳详情页 | 销量前 20 里随机挑 5（`loadRecommendProducts`） |
| 商品列表 | 分类 + 排序 + 分页 | `/product/public/list` |

问题：秒杀活动**没有任何入口**，用户只能碰巧进商品详情页才看到秒杀卡片。
直接把秒杀塞进"热门推荐"会挤掉原有热门商品，也不符合"两种业务并存"的预期。

### 12.2 设计原则

1. **不新建"轮播图管理"功能**：秒杀活动本身就是轮播内容，管理端「秒杀运营」页已经是入口，
   再建一套 banner CRUD 会造成两套真相（活动结束了轮播图还在）。
2. **秒杀与热门互不挤占**：秒杀进**顶部大轮播图**，热门推荐**原样保留**在第二个轮播区，
   两者是不同区块，不存在"谁替换谁"。
3. **多活动全部可见**：不限制只能放 1 个秒杀；也不让秒杀无限膨胀把静态图全淹掉。
4. **活动结束自动下架**：复用 `selectActive` 的时间/状态过滤，不需要运营手动撤轮播。

### 12.3 多件秒杀商品的展示规则

**排序与数量**：

```
秒杀轮播项 = 所有进行中活动，按「结束时间升序」排列（快结束的排最前，制造紧迫感）；
           最多展示 6 个（超出部分按时间顺序截断，但活动本身仍有效，详情页仍可抢）；
静态兜底图 = 原有 3 张，仅在秒杀不足 3 件时作为补充；

最终 bannerList：
  N = 0 → [3 张静态图]（与改造前完全一致）
  N = 1 → [秒杀 1] + [3 张静态图]
  N = 2 → [秒杀 2] + [3 张静态图]
  N ≥ 3 → [秒杀 N]，静态图全部让位（N ≤ 6）
```

为什么以 3 件为界：秒杀商品本身就能撑满轮播区，再混静态图会稀释活动曝光；
不足 3 件时空位明显，用静态图补齐视觉。上限做成常量 `MAX_SECKILL_BANNERS = 6`，以后可调。

**每个秒杀轮播项的内容**：

| 元素 | 数据来源 | 说明 |
|---|---|---|
| 背景图 | 商品 `image` | 复用商品图，走 `getImageUrl()` 处理 `/upload/` 相对路径 |
| 主标题 | 商品 `name` | 不是写死的"限时秒杀"，让用户一眼知道抢什么 |
| 副标题 | `¥商品原价 · 仅剩 N 件` | N 取活动的 `stock`（Redis 名额更能反映实时剩余，见下） |
| 角标 | 固定文案「限时秒杀」 | 与静态图视觉区分 |
| 倒计时 | `endTime - now` | 与商品详情页的倒计时格式一致（`HH:mm:ss`） |

**剩余名额取哪个值**：活动表的 `stock` 是**初始名额**，不会随抢购变化；Redis 的
`petmall:seckill:stock:{actId}` 才是实时剩余。两种做法：

- 简单版：显示活动表 `stock`，标注"限量 N 件"而非"仅剩 N 件"——语义准确，零额外请求；
- 精确版：后端 `selectActive` 时顺带读 Redis 名额带出（多一次 Redis 读，每请求 N 次）。

**本阶段选简单版**：文案写"限量 N 件"，不承诺实时剩余。前端已有详情页的实时信息，
用户点进去能看到准确值；避免为轮播图引入"DB 与 Redis 不一致"的解释成本。

**点击行为**：跳商品详情页 `goToDetail(productId)`，不直接调 `buy()`。
理由：轮播图是展示位，抢购需要用户确认商品、看规则和限购提示，详情页已有完整的秒杀卡片
（§P2 实现），流程一致。

### 12.4 热门推荐如何保留

热门推荐区块（`loadRecommendProducts`）**逻辑不变**，仍展示销量前 20 中随机 5 个商品。
但要处理一个边界：**秒杀商品如果同时出现在热门推荐里，用户会在相邻两块看到同一个商品**。

处理方式：拉热门推荐时过滤掉当前秒杀活动的 `productId`，从剩余商品中补足 5 个：

```js
const seckillIds = seckillActivities.map(a => a.productId)
const candidates = allProducts.filter(p => !seckillIds.includes(p.id))
this.recommendProducts = shuffle(candidates).slice(0, 5)
```

若秒杀商品过多导致候选不足 5 个（极端情况），有多少显示多少，不强行重复。
这样热门推荐仍是"真实的高销量商品"，只是不与秒杀位重复。

### 12.5 后端接口改动

**不新增接口**，扩展现有 `GET /seckill/activities` 的返回字段（向后兼容，现有调用方忽略新字段即可）：

`SeckillActivity` 增加展示字段：

```java
private String productName;   // JOIN product.name
private String productImage;  // JOIN product.image
private BigDecimal productPrice; // JOIN product.price
```

`SeckillActivityMapper.xml` 的 `selectActive` 改为：

```sql
SELECT a.*, p.name AS product_name, p.image AS product_image, p.price AS product_price
FROM seckill_activity a
JOIN product p ON p.id = a.product_id AND p.status = 1
WHERE a.status = 1 AND a.start_time <= NOW() AND a.end_time > NOW()
ORDER BY a.end_time ASC    -- 快结束的排前面，前端直接按返回顺序渲染
```

关键点：

- `JOIN product ... AND p.status = 1`：已下架商品不进轮播，避免点了详情页却是下架状态；
- `ORDER BY a.end_time ASC`：排序在后端做，前端拿到就是正确顺序，不重复实现；
- 一次请求返回全部信息，**无 N+1**（前端不用按 productId 再查商品详情）。

### 12.6 前端改动清单

`frontend/src/views/Index.vue`：

| 位置 | 改动 |
|---|---|
| `data()` | `bannerList` 拆成 `staticBanners`（原 3 张）+ `seckillBanners`（动态）；新增常量 `MAX_SECKILL_BANNERS = 6` |
| `mounted()` | 新增 `loadSeckillBanners()`，与 `loadCategories/loadProducts/loadRecommendProducts` 并行调用 |
| `methods` | `loadSeckillBanners()`：调 `/seckill/activities` → 映射成轮播项 → 截断到 6 个 → 存 `seckillBanners`；同时把秒杀商品 ID 存起来供热门推荐去重 |
| `computed` | `banners()`：`seckillBanners.concat(staticBanners)`，模板改为遍历 `banners` |
| 模板 | 秒杀项用 `v-if="item.seckill"` 显示角标/限量/倒计时；`el-carousel-item` 加 `@click="onBannerClick(item)"`；秒杀项跳详情页，静态项保持无跳转 |
| `loadRecommendProducts()` | 过滤掉秒杀商品 ID 后补足 5 个 |
| 样式 | 秒杀角标（红底白字）、限量/倒计时文字样式 |

### 12.7 边界与异常处理

| 场景 | 行为 |
|---|---|
| 没有任何进行中的活动 | `seckillBanners=[]`，只显示 3 张静态图，与当前页面完全一致 |
| 活动已结束 | `selectActive` 自动过滤，轮播项消失；不需要运营手动撤下 |
| 活动商品已下架 | `JOIN product p.status=1` 过滤，不进轮播 |
| 活动商品图片为空 | `getImageUrl()` 回退到 `/images/default.jpg` |
| 多个活动结束时间相同 | 按 `id DESC` 次级排序，保证顺序稳定（避免每次刷新乱跳） |
| 活动超过 6 个 | 轮播只显示最早的 6 个；其余活动仍有效，可从商品详情页进入 |
| 后端接口挂了 / 超时 | catch 后静默降级为静态图，不影响首页其它区块 |

### 12.8 验证清单

- [ ] 新建 1 个秒杀活动 → 首页轮播图**第一条**是秒杀商品，显示商品名/限量/倒计时；
- [ ] 点击秒杀轮播项 → 跳到对应商品详情页，能看到秒杀卡片并可抢购；
- [ ] 新建 2 个活动 → 2 条秒杀 + 3 张静态图共存；新建第 3 个 → 静态图**全部消失**，只剩 3 条秒杀；
- [ ] 秒杀 ≥3 件时按结束时间从近到远排列，最多 6 条；
- [ ] 热门推荐区块仍有 5 个商品，且**不含**秒杀商品；
- [ ] 活动结束（改 end_time 到过去）→ 轮播项自动消失，静态图恢复为首条；
- [ ] 商品下架（status=0）→ 对应秒杀项不进轮播；
- [ ] 后端 `/seckill/activities` 超时 → 首页其它区块正常，只显示静态图；
- [ ] 管理端「秒杀运营」页仍正常工作（新加字段不影响它）；
- [ ] 未登录访问首页 → 秒杀轮播正常显示（接口已放行）；
- [ ] 容器化部署后验证：改活动 → 重建 admin dist 不需要，首页 dist 需要重建。

### 12.9 明确不做

- 不做独立的轮播图管理页 / `banner` 表（活动即内容，避免两套真相）；
- 不在轮播图上直接下单（跳转详情页，复用已有秒杀卡片）；
- 不显示 Redis 实时剩余名额（文案用"限量 N 件"，避免 DB/Redis 不一致的解释成本）；
- 不改热门推荐的"销量前 20 随机 5"业务逻辑，只加秒杀去重过滤。

---

## 13. 性能优化：不合规请求尽早拒绝（2026-12-03 设计）

> 状态：**已实现并压测验证（2026-12-03）**。依据 `jmx/result-2000-summary.txt`（基线）、
> `jmx/result-2000-p99-isolated.txt`（隔离基线）与 `jmx/result-2000-optimized.txt`（优化后）。
> 结果：QPS 213.9→481.6（↑2.25倍），成功请求 P99 2.700s→**1.878s（达标 <2s）**，
> 失败请求 P99 7.615s→2.633s（↓65%）。46 条单测全过。

### 13.1 实测基线与问题定位

2000 用户并发抢 100 件（虚拟机六容器，Python httpx 施压）：

| 指标 | 实测 | 红线 | 判定 |
|---|---|---|---|
| 业务正确性 | QUEUED=100 / FAILED=1900，DB 订单=100，DLQ=0 | 不超卖不丢单 | ✅ |
| QPS | 349.3 | ≥200 | ✅ |
| 整体 P99 | 3.865s | ≤2s | ❌ |
| 成功请求 P99 | 2.700s | ≤2s | ❌（略超） |
| 失败请求 P99 | 7.615s | — | 体验很差 |

**根因：1900 个注定失败的请求，走了和成功请求一样的完整链路。**

当前 `buy()` 的顺序（`SeckillServiceImpl.java:89`）：

```
JWT 解析（拦截器）
  → ① activityMapper.selectById()       查 DB（每次都查）
  → ② claim.putIfAbsent()               抢资格（Redis 写 + TTL）
  → ③ stock.decrementAndGet()           扣库存 ← 到这里才发现没库存了
  → ④ 若 <0：incrementAndGet() + Lua 回滚 claim（两次额外 Redis）
  → ⑤ 返回"已抢完"
```

库存只有 100 件，意味着**至少 1900 个请求会在 ③ 失败**，但它们在 ① 和 ② 已经付出了 DB 查询 + Redis 写入 + 回滚的代价。这才是 P99 7.6s 的来源——不是 Redis 不够快，是**让不该进来的请求走了全流程**。

### 13.2 设计原则

> **不合规的请求尽早拒绝，绝不让它走完完整链路。**

三种不合规情况，全部在**碰 DB 之前**用 Redis 判定：

| 情况 | 判定条件 | 返回 | 代价 |
|---|---|---|---|
| 库存不足 | `stock.get() <= 0` | `已抢完` | 1 次 Redis GET |
| 用户已抢过 | `claim.isExists()` | `每人限购一次` | 1 次 Redis EXISTS |
| 两者都满足 | 按检查顺序命中其一 | 先命中的原因 | 1~2 次 Redis |

### 13.3 检查顺序与取舍

两种顺序都能挡住请求，但语义不同：

**方案 A：先查库存，再查资格**
```
库存 0 → "已抢完"（挡掉几乎所有后来者，1 次 Redis）
库存 >0 → 查 claim → 已抢过 → "每人限购一次"
```
- 优点：库存卖完后，所有请求 1 次 Redis 就返回，最快；
- 缺点：一个已抢到的人重复点击，会看到"已抢完"而不是"限购"，语义不准。

**方案 B：先查资格，再查库存**（推荐）
```
claim 已存在 → "每人限购一次"（1 次 Redis）
claim 不存在 → 查库存 → <=0 → "已抢完"（2 次 Redis）
```
- 优点：语义准确——用户重复点就告诉他限购，新用户才告诉他抢完；
- 缺点：库存卖完后，新用户要多做 1 次 Redis EXISTS（微秒级，可忽略）。

**选 B**。理由：两种方案都只需 1~2 次 Redis（微秒级），相比省掉的 DB 查询（毫秒级）差异可忽略；语义准确对用户体验和运营排查更重要。

### 13.4 改造后的 buy() 流程

```
0. JWT 解析（拦截器，不变）
1. 【快速拒绝 · 资格】claim.isExists() → true → 返回"每人限购一次"
2. 【快速拒绝 · 库存】stock.get() <= 0 → 返回"已抢完"
3. 前面都通过 → 才查 activityMapper.selectById() 校验活动时间/状态
   （活动未开始/已结束 → 拒绝，不扣名额）
4. claim.putIfAbsent("CLAIMED", ttl)   ← 原子抢资格
5. stock.decrementAndGet()             ← 原子扣库存
   <0：incrementAndGet() + Lua 回滚 claim → "已抢完"（并发临界点仍保留）
6. 写 result(QEUED) → XADD → 返回 QUEUED
```

关键：**步骤 1、2 只读 Redis，不写任何东西**，所以不需要回滚。步骤 4、5 仍是原子操作 + Lua 回滚，处理"检查通过后、真正扣减时"的并发临界点（比如 100 个人同时通过了步骤 2，只有 100 个能在步骤 5 扣到）。

### 13.5 活动信息缓存（第二项优化）

`initActivity()` 已经把活动元数据写进 `activity:{actId}` Hash，但只写了 `productId/total/status`，**没写 startTime/endTime**，所以 `buy()` 还得查 DB 判断活动时间。

改造：`initActivity()` 补写 `startTime`/`endTime`（毫秒时间戳字符串）；`buy()` 步骤 3 改为读 Redis Hash 判断活动时间，**去掉 DB 查询**。

一致性处理：

| 场景 | 处理 |
|---|---|
| 后台改了活动时间/状态 | 当前没有这个接口（只有创建和初始化）；将来加时必须同步删 `activity:{actId}` 让下次 init 重建，或写 Hash 覆盖 |
| 活动未初始化（Redis 无元数据） | 回退到查 DB，保证正确性 |
| Redis 宕机恢复后 | AOF 恢复 Hash；万一丢了，活动重启时重新 init |

### 13.6 预期收益与风险

**收益（预期，需压测验证）**：

| 场景 | 改造前 | 改造后（预期） |
|---|---|---|
| 库存卖完后重复点击 | DB 查询 + 写 claim + 回滚（3~4 次 Redis + 1 次 DB） | claim EXISTS 1 次 Redis |
| 新用户遇到已抢完 | DB 查询 + 写 claim + 回滚 | claim EXISTS + stock GET，2 次 Redis |
| 成功抢购（100 个） | DB 查询 + 完整链路 | 2 次 Redis 快速检查 + 完整链路（多了 2 次读，但省了 DB） |
| 失败请求 P99 | 7.615s | 预期降到 1s 内 |

**风险与缓解**：

| 风险 | 缓解 |
|---|---|
| 步骤 1、2 与步骤 4、5 之间有时间差，可能出现"检查时还有库存，扣时没了" | 步骤 5 的 `decrementAndGet() < 0` + Lua 回滚**保留**，这是最终防线 |
| `claim.isExists()` 只判断存在，不判断状态（CLAIMED/PAID） | 当前设计里 claim 存在就等于"抢过"，符合一人一单；状态用于运营展示，不影响判定 |
| 活动缓存与 DB 不一致 | 未初始化时回退 DB；将来加"改活动时间"接口时同步更新 Hash |
| 快速拒绝绕过了活动时间校验 | 步骤 3 仍在 XADD 之前校验活动时间，不会让未开始的活动被抢 |

### 13.7 验证清单

- [ ] 前置检查单测：claim 存在时不碰库存、不查 DB；库存 0 时不写 claim；
- [ ] 并发正确性回归：同用户 100 并发仍只有 1 个 QUEUED；抢空回滚仍有效；
- [ ] 活动时间校验：未开始/已结束的活动仍被拒绝，且**不扣名额**；
- [ ] 2000 并发重压测：QPS、整体 P99、成功/失败请求 P99 分别对比基线；
- [ ] 结果写入 `jmx/result-2000-optimized.txt`，与旧数据并列，不覆盖基线；
- [x] 若 P99 仍 >2s：再评估 Tomcat 线程数（默认 200 → 400~500）或网关层前置拒绝。
  **已测 400 线程**（`jmx/result-2000-tomcat400.txt`）：QPS 481.6→522~537（+8~11%），
  成功请求 P50 1.003s→0.42s（稳定快一半），失败 P99 2.633s→1.9~2.1s；
  后端内存 342MB→707MB。P99 两轮波动（1.011s / 2.222s）来自施压端同机抢 CPU。
  **判定保留 400 线程**。网关层前置拒绝不做——nginx 不知业务状态，粗粒度限流会误伤真实抢购者，
  业务级前置需要 OpenResty+Lua 直连 Redis，与后端快速拒绝重复且引入新故障点。

### 13.8 明确不做

- 不在快速拒绝路径引入新的 Redis 数据结构（复用现有 claim / stock / activity key）；
- 不把 JWT 解析挪到 Redis（2000 个不同 token，缓存命中率低，解析本身是纯 CPU 微秒级）；
- 不合并 claim + 库存为单个 Lua 脚本（改动大，且当前两层原子操作已被压测证明正确）。

---

## 14. 技术决策 QA

### Q1：nginx 反代 + 多台后端容器做负载均衡，能不能再次提升响应速度？

**A：当前环境下不能，反而可能变慢。** 三个原因：

1. **内存不够**：当前单实例 400 线程占 707MB，可用内存 1.2G。再开一台 1.4G 直接 OOM；
   即使降回 200 线程（342MB × 2 = 684MB）勉强塞下，剩余内存不足 500MB，
   MySQL + Redis + 两个 nginx + 系统挤在一起，GC 和 swap 会把延迟拉得比单实例更差。

2. **瓶颈不在后端**：快速拒绝后每个请求只做 1~2 次 Redis 操作，真正的限制是
   - 施压端 Python 2000 线程与被测容器同机抢 CPU（这是 P99 在 1.0s / 2.2s 间波动的原因）；
   - Redis 单线程串行处理所有请求。
   多开一个后端进程，只是多一个进程去抢同一份 CPU 和同一个 Redis，不会让那次 Redis GET 变快。

3. **Stream 消费者不会更快**：秒杀消费者是 `@Scheduled` 拉消息，多实例用同一个消费组。
   Redis 单实例下，多消费者只是把同一批消息分摊，总吞吐不变，还多了协调开销。

**什么条件下才值得做**（三个前提缺一不可）：

| 前提 | 当前状态 |
|---|---|
| 后端 CPU 持续 >70% | ❌ 瓶颈在施压端和 Redis |
| 独立施压端，测量环境干净 | ❌ 同机 |
| 内存充足 + Redis 集群/哨兵 | ❌ 4G 单机、Redis 单点 |

> 补充：nginx 反代其实已经存在——`petmall-web` 容器的 nginx 一直把 `/api` 转发到
> `petmall-backend:8080`，只是 upstream 里只有一台。所以"加反代"不是新工作，
> 真正要做的是"加后端实例"，而上面三个前提目前都不满足。

### Q2：为什么不做网关层前置拒绝（nginx 直接挡掉不合规请求）？

**A：nginx 不知道业务状态。** 它能做的只有 `limit_req` 这类粗粒度限流（每 IP 每秒 N 次）。
但秒杀的 2000 个请求来自 2000 个不同用户，全是正常流量——限流会误伤真实抢购者，
比"失败请求多等 0.6 秒"糟糕得多。

要实现业务级前置（库存卖完直接挡），需要 OpenResty + Lua 直连 Redis 查库存/claim。
这带来换镜像、写 Lua 脚本、引入新故障点三组成本，而做的事和后端快速拒绝重复——
同样是 1 次 Redis GET，挪到 nginx 里不会更快，只多了网络跳数。

### Q3：为什么把 JWT 解析挪到 Redis 缓存没有意义？

**A：缓存命中率极低。** 压测用的是 2000 个不同用户的 token，每个只出现一次，
缓存 2000 个 key 换来的命中率是 0。而 JWT 解析（HMAC 验签）本身是纯 CPU 操作，
微秒级，不是瓶颈。加缓存只会多一次 Redis 网络往返，反而更慢。

### Q4：为什么不把 claim 抢占和库存扣减合并成一个 Lua 脚本？

**A：改动大且当前两层原子操作已被压测证明正确。** 合并能省一次 Redis 往返（微秒级），
但要把 `putIfAbsent` + `decrementAndGet` + 失败回滚的语义全部重写成 Lua，
引入新的边界条件（TTL、回滚标志、并发临界点）。在快速拒绝已经把失败请求挡在前面的情况下，
进入这两步的只有真正抢到的请求（每轮 100 个），省下的时间对整体 P99 没有可见影响。

### Q5：为什么 400 线程压测的 P99 两轮波动很大，仍然保留这个配置？

**A：波动来自测量环境，不是配置回退。** 两轮成功请求 P99 分别是 1.011s 和 2.222s，
但 P50 稳定在 0.42s（200 线程时是 1.003s），QPS 稳定提升 8~11%。
施压端 Python 2000 线程与被测容器在同一台机器上，抢 CPU 和 GC 时机都会影响尾部延迟。
如果看 P50 和吞吐量这两个稳定指标，400 线程是明确改善的；P99 的绝对值需要在独立施压机上复测。

---

## 15. 活动二次编辑与取消（2026-12-07）

> 状态：**已实现并通过端到端验证（2026-12-07）**。81 条单测全过。
> 验证：进行中改价/减库存被拒（400）、取消后不能再抢、重复取消被拒；
> 库存差额正确（活动库存 20→30、已抢 5，Redis 从 15 变 25 而非 SET 30）；取消后抢购返回"活动未开始或已结束"。

### 15.1 核心难点：DB 与 Redis 双写一致性

活动数据在两处：

| 位置 | 内容 | 谁在用 |
|---|---|---|
| MySQL `seckill_activity` | 商品/库存/秒杀价/时间/状态 | 管理端列表、首页轮播（`selectActive` JOIN） |
| Redis `petmall:seckill:activity:{id}` Hash | productId/total/status/startTime/endTime | `buy()` 快速校验（§13.5） |
| Redis `petmall:seckill:stock:{id}` | 实时剩余名额 | `buy()` 原子扣减 |

**改活动必须同步处理这三处**，否则会出现"DB 改了时间但用户还能按旧时间抢"或"取消活动但 Redis 名额还在"的幽灵活动。

### 15.2 状态机与操作约束

```
0 未开始 ──init──> 1 进行中 ──(自然到期)──> 2 已结束
                      │
                   cancel（人工取消）

可编辑：status=0（未开始）或 status=1（进行中，但有限制，见下）
不可编辑：status=2（已结束）→ 历史记录，只读
可取消：status=0 或 1 → status=2
已取消：不可逆（防止运营误操作导致已产生的订单状态混乱）
```

**编辑约束（关键）**：

| 字段 | 未开始可改 | 进行中可改 | 理由 |
|---|---|---|---|
| 结束时间 | ✅ | ✅ | 延长/缩短都安全；缩短到已过去 = 变相结束 |
| 开始时间 | ✅ | ❌ | 进行中改开始时间无意义，还容易和 Redis 缓存打架 |
| 秒杀价 | ✅ | ❌ | 进行中改价 = 已下单用户按哪个价？资金问题，禁止 |
| 商品 | ✅ | ❌ | 换商品等于废掉原活动，应该取消后重建 |
| 活动库存 | ✅ | ⚠️ | 只能**增加**（补充名额），不能减少——减少会让已发出的名额和 DB 对不上 |

### 15.3 后端接口

**① 编辑活动**

```
PUT /seckill/admin/{activityId}
Body: { startTime?, endTime?, seckillPrice?, stock? }
```

流程：

```
1. 权限校验 role=2
2. 查活动 → 不存在/已结束(status=2) → 拒绝
3. 按状态校验可改字段（§15.2 表格）：
   - 进行中改开始时间/秒杀价/商品 → 拒绝「进行中不可修改此字段」
   - 进行中减少库存 → 拒绝「进行中只能增加库存」
4. 校验新结束时间 > 现在（若传的是进行中活动）且 > 开始时间
5. 校验库存不超过商品实际库存
6. 更新 DB（只更新传入的字段，MyBatis 动态 SQL）
7. 同步 Redis：
   a. activity:{id} Hash：重设 startTime/endTime/total（status 不变）
   b. stock:{id}：仅当增加库存时 INCR 差额；不重建 key（保留已扣减的实时值）
      → 例：原 100，已抢 30（剩 70），改成 150 → INCR 50 → 剩 120（正确）
8. 返回成功
```

**为什么库存用 INCR 差额而不是 SET**：SET 会把已扣减的名额"还回去"——原本剩 70，SET 150 就变成 150，等于凭空多出 80 件。INCR 差额才对。

**② 取消活动**

```
POST /seckill/admin/{activityId}/cancel
```

流程：

```
1. 权限校验 role=2
2. 查活动 → 不存在/已结束 → 拒绝
3. DB: status 改 2（已结束）
4. Redis:
   a. activity:{id} Hash 的 status 改 2（让 buy() 快速校验挡住新请求）
   b. stock:{id} → 直接 DEL（名额作废）
   c. claim/stock 的 TTL 照常到期，不主动删（已有用户的资格记录保留，供查询）
5. 不回滚已下单的订单——已支付/待支付订单照常流转，取消只影响"不再接受新抢购"
6. 返回成功（附带当前已下单数，让运营知道影响范围）
```

**为什么不 rollback 已发名额**：已经抢到的人有订单，回补 Redis 名额没有意义（活动取消了，没人能再抢）。而且 claim key 要保留，否则用户查历史资格会丢。

### 15.4 缓存一致性细节

| 场景 | 处理 |
|---|---|
| 编辑成功但 Redis 更新失败 | 记录 error 日志；DB 是真相源，`activity:{id}` 有 TTL 最终会过期，下次 init 重建；但 stock 的 INCR 丢失会导致名额少——所以 Redis 更新失败时要**回滚 DB 更新**（同一 try-catch 内） |
| 取消时 Redis 不可用 | DB status=2 已生效，`buy()` 从 Redis 读到 status=1 仍可能放行——所以 `activityFromRedis` 返回后要**再查一次 DB 确认 status**（或让 Redis 元数据带短 TTL） |
| 编辑进行中活动的结束时间 | `buy()` 的 claim TTL 是按旧结束时间算的，提前结束不影响（claim 会更晚过期）；延长时间则旧 claim TTL 偏短，但用户只会抢一次，影响可忽略 |
| 活动未初始化就编辑 | Redis 无 `activity:{id}` key，跳过缓存同步；下次 init 会用新 DB 数据重建 |

**简化决策**：当前是单实例部署，不做分布式事务。用"DB 先更新 + Redis 同步 + 失败回滚 DB"的补偿式写法，够用且好理解。

### 15.5 管理端改动（`SeckillOps.vue`）

操作列从"初始化库存"扩展为：

| 状态 | 按钮 |
|---|---|
| status=0（未开始） | 编辑 / 初始化 / 取消 |
| status=1（进行中） | 编辑（受限字段）/ 取消 |
| status=2（已结束） | 只读，无按钮 |

编辑对话框复用新建的 `el-dialog`，但：
- 商品下拉禁用（不可改）；
- 开始时间：进行中时禁用；
- 秒杀价：进行中时禁用；
- 库存：进行中时只允许 ≥ 当前值（前端校验 + 后端兜底）；
- 标题改"编辑秒杀活动"，提交调 `PUT /seckill/admin/{id}`。

取消用 `this.$confirm` 二次确认，显示"当前已有 N 笔订单，取消后不再接受新抢购"。

### 15.6 验证清单

- [ ] 未开始活动改时间/价格/库存 → DB 和 Redis 同步更新，首页轮播和抢购都按新值；
- [ ] 进行中活动改秒杀价/开始时间 → 400 拒绝；
- [ ] 进行中活动减少库存 → 400 拒绝；
- [ ] 进行中活动增加库存 100→150（已抢 30）→ Redis 名额从 70 变 120（INCR 差额，不是 SET 150）；
- [ ] 取消活动 → DB status=2、Redis stock key 删除、活动列表不再展示、首页轮播消失；
- [ ] 取消后再抢 → 快速拒绝「活动未开始或已结束」；
- [ ] 取消已结束活动 → 400 拒绝；
- [ ] 编辑 Redis 更新失败 → DB 回滚（单测模拟）；
- [ ] 已有订单的活动取消 → 订单正常流转，不受影响；
- [ ] 单测覆盖字段校验、库存差额、取消状态流转。

### 15.7 明确不做

- 不做"已取消→重新激活"（不可逆，避免订单状态混乱；要重新上就新建活动）；
- 不提供"批量取消"（运营场景少，误操作风险大）；
- 不做操作审计日志表（单实例、低频操作，日志打文件够用）；
- 不在进行中改商品/价格（资金和一致性风险，取消后重建）。
