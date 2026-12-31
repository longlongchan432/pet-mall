# 登录注册 Redis 优化设计 v1（2026-12-06）

> 状态：**已实现并通过端到端验证（2026-12-07）**。53 条单测全过（新增 7 条认证测试）。
> 验证结果：爆破锁定（5 次错误后 429，换 IP 不受影响）、登出/封禁后旧 token 立即 401、新 token 正常。
> 目标是用 Redis 解决登录注册链路的三个真实缺陷，而不是单纯追求"更快"。

## 0. 为什么要做

当前实现（`UserServiceImpl.java:32-61`、`AuthInterceptor.java:19-51`）：

| 现状 | 缺陷 |
|---|---|
| JWT 无状态，签发 2 小时内无法作废 | 无法主动登出；改密码 / 封禁后旧 token 仍可用到过期 |
| `/login` 是公开接口，密码 MD5 无盐 | 同一 IP 可无限次试密码，没有爆破防护 |
| 拦截器只验签，不查用户状态 | 管理员封禁用户（`status=0`）后，旧 token 照样能访问所有接口 |

性能不是主要矛盾：拦截器每个请求本来就只验签、不查库，登录也不是高频操作。
所以优化重点在**安全性与可控性**，用 Redis 的分布式计数 + 自动过期 + 版本号实现。

## 1. Redis Key 设计

统一前缀 `petmall:auth:*`，与 `petmall:ai:*` / `petmall:seckill:*` 隔离。

| Key | 类型 | 示例 | TTL | 用途 |
|---|---|---|---|---|
| `petmall:auth:fail:{ip}:{username}` | String（整数） | `petmall:auth:fail:192.168.1.5:admin` → `3` | 15 min（每次失败刷新） | 登录失败计数 |
| `petmall:auth:lock:{ip}:{username}` | String | `...:lock:192.168.1.5:admin` → `1` | 30 min | 爆破锁定标记 |
| `petmall:auth:ver:{userId}` | String（整数） | `petmall:auth:ver:1` → `2` | 永久（或 30 天） | token 版本号；登出/改密/封禁时 INCR |

**为什么按 IP + 用户名双维度**：只按 IP 会误伤同一 NAT 下的正常用户；只按用户名会让攻击者换 IP 分散爆破。两者结合最稳。

**为什么版本号用 String 整数而不是黑名单**：

| 方案 | 内存 | 操作 |
|---|---|---|
| 黑名单：存每个被作废的 token 字符串到过期 | 每用户可能几万个 token 字符串 | 登录要查黑名单 |
| **版本号：每用户一个整数** | 每用户 1 个 key | 签发时读、校验时读，都是 O(1) |

版本号天然支持"改密码后其它设备全部下线"——`INCR` 一次即可。

## 2. 登录爆破防护（优化 A）

### 2.1 流程

```
POST /user/login {username, password}
  │
  ├─ 1. 查 lock key：存在 → 返回 429「尝试次数过多，请 30 分钟后再试」
  │
  ├─ 2. 查 DB 用户 + 校验密码（现有逻辑不变）
  │     ├─ 成功 → DEL fail key + DEL lock key → 签发 JWT（带当前 ver）→ 返回
  │     └─ 失败 → INCR fail key
  │               ├─ 若 >= 5 → SET lock key EX 1800，DEL fail key
  │               └─ 返回「用户名或密码错误」（不提示还剩几次，防信息泄露）
```

### 2.2 边界

| 场景 | 处理 |
|---|---|
| Redis 不可用 | 降级为不限流（记录 warn 日志），登录功能不受影响——安全增强不能变成可用性故障 |
| 成功登录 | 立即清空该维度的失败计数，避免"之前失败 4 次 + 这次成功 + 下次失败 1 次就锁" |
| IP 获取 | `X-Forwarded-For` 优先（容器经 nginx 反代），取第一段；无则 `X-Real-IP`；再无则 `getRemoteAddr()` |
| 计数 key 的 TTL | 每次 INCR 后刷新为 15min（滑动窗口），避免"慢慢试"绕过 |

### 2.3 为什么不用 Redisson `RRateLimiter`

`RRateLimiter` 适合"每秒 N 次"的均匀限流；登录场景要的是"15 分钟内错 5 次才锁"——`INCR + EXPIRE` 更直观，
而且失败计数本身要展示/清零，用普通 String 更灵活。课程里学的 `RRateLimiter` 留给未来的接口级限流。

## 3. Token 版本号（优化 B）

### 3.1 JWT claims 变更

`JwtUtil.generateToken(userId, username, role)` → 增加 `ver` 字段：

```java
claims.put("userId", userId);
claims.put("username", username);
claims.put("role", role);
claims.put("ver", getOrCreateVersion(userId));  // 从 Redis 读，不存在则初始化为 1
```

新增 `JwtUtil.getVersionFromToken(token)`。

### 3.2 拦截器校验

`AuthInterceptor.preHandle()` 在验签通过后增加：

```java
int tokenVer = jwtUtil.getVersionFromToken(token);
int currentVer = authService.getVersion(userId);   // 读 Redis，默认 1
if (tokenVer != currentVer) → 401「登录状态已失效，请重新登录」
```

此时 `userId` 已从 claims 取出，用同一个 key 查 Redis。

### 3.3 版本号 INCR 的触发点

| 操作 | 处理 | 效果 |
|---|---|---|
| **退出登录** `POST /user/logout` | `INCR petmall:auth:ver:{userId}` | 当前 token 立即失效，需重新登录 |
| **修改密码** `updatePassword()` | INCR | 所有设备下线 |
| **重置密码** `resetPassword()` / `resetUserPassword()` | INCR | 所有设备下线 |
| **管理员封禁** `updateUserStatus(id, 0)` | INCR | 被封禁用户所有 token 失效 |
| 登录 | 不 INCR，只读当前版本写进 token | — |

### 3.4 边界与降级

| 场景 | 处理 |
|---|---|
| Redis 不可用，`getVersion` 失败 | 降级：返回默认版本 1；若 token 里的 ver 也是 1 则放行——不因缓存故障把用户全部踢下线 |
| 老 token 没有 `ver` 字段 | 视为 ver=1，与默认当前版本一致，平滑过渡（已签发的 token 不会被突然作废） |
| 版本号无限增长 | long 类型，实际不溢出；key 设 30 天 TTL，长期不登录的用户 key 自然消失，首次登录重新初始化为 1 |
| 封禁时 Redis 写失败 | 用户状态已改为 0，但旧 token 可能还能用——记录 error 日志，运营可手动 INCR；生产环境建议把 INCR 与状态更新放同一事务边界（当前项目不引入分布式事务，接受最终一致） |

### 3.5 关于"退出登录"接口

当前项目**没有 logout 接口**——前端只能删本地 token。本次新增：

```
POST /user/logout    （需要登录）
  → INCR petmall:auth:ver:{userId}
  → Result.success("已退出登录")
```

前端在用户点"退出"时调用它；即使调用失败也删本地 token（不阻塞用户操作）。

## 4. 用户状态实时校验（并入 B，不单独做）

版本号机制已经覆盖封禁场景（封禁时 INCR），所以不需要在拦截器里额外查 `user.status`。
如果将来有"不改密码但需要立即踢某用户下线"的需求，直接调 INCR 即可，不必查库。

## 5. Redis Key 与现有模块的隔离

```
petmall:ai:*         → AI 限流与用量
petmall:seckill:*    → 秒杀
petmall:auth:*       → 认证（本次新增）
```

三个前缀完全隔离，互不干扰；共用一个 `petmall-redis` 容器。

## 6. 实现清单

| 文件 | 改动 |
|---|---|
| `pom.xml` | 无需新增依赖（Redisson 已在 P1 引入） |
| `application.yml` | 可选：`auth.login.max-fail=5`、`auth.login.lock-minutes=30`、`auth.login.fail-window-minutes=15` |
| `JwtUtil.java` | `generateToken` 加 `ver`；新增 `getVersionFromToken` |
| `AuthInterceptor.java` | 验签后校验版本号；放行 `/user/login`、`/user/register`、`/user/logout` 的预处理 |
| `UserServiceImpl.java` | `login` 加爆破检查；`updatePassword` / `resetPassword` / `resetUserPassword` / `updateUserStatus(封禁)` 加 INCR |
| `UserController.java` | 新增 `POST /user/logout` |
| 新增 `AuthService.java` / `AuthServiceImpl.java` | 封装 Redis 操作（fail/lock/version），供各处复用，避免逻辑散落 |
| 新增 `AuthServiceImplTest.java` | Mockito 测试：失败计数、锁定、成功清零、版本号读写、Redis 降级 |

## 7. 验证清单

- [ ] 同一 IP 连续 5 次错误密码 → 第 6 次返回"尝试过多"，15 分钟内即使密码正确也登不上；
- [ ] 锁定期间换用户名仍可按自己的维度尝试（双维度隔离）；
- [ ] 登录成功后失败计数归零（再错 4 次不会因历史累计被锁）；
- [ ] 退出登录后旧 token 访问 `/user/info` → 401；
- [ ] 修改密码后旧 token → 401；
- [ ] 管理员封禁用户后，该用户旧 token → 401；
- [ ] 老 token（无 ver 字段）在新代码部署后仍可用（平滑过渡）；
- [ ] Redis 停掉时：登录仍能成功（降级不限流）、已登录用户不被踢下线；
- [ ] 单测全过，且现有 46 条单测不回归。

## 8. 明确不做

- 不做图形验证码 / 短信验证码（超出本次范围，且需要新增依赖和外部服务）；
- 不改 MD5 为 BCrypt（这是更大的改动，涉及所有历史密码迁移，单独排期）；
- 不在每次请求查 DB 校验用户状态（版本号已覆盖，避免给 DB 加压）；
- 不做 token 刷新/续期机制（当前 2 小时过期够用，加 refresh token 是另一套设计）。

---

## 9. Redis 宕机兜底（2026-12-07 补充）

### 9.1 发现并修复的降级 bug

原设计：`getVersion()` 在 Redis 不可用时返回默认值 1。但用户登出后 ver 已 INCR 到 2，
重新登录的 token 里 `ver=2`；Redis 宕机时读到假值 1 → `2 != 1` → 401，**正常用户被误踢**。

修复：Redis 读不到时返回 **-1 哨兵值**，拦截器见到 -1 跳过版本号校验直接放行。
代价是宕机期间"登出/封禁即时失效"不生效，但可用性优先——不能把全体在线用户踢下线。

### 9.2 快速失败：Redisson 超时配置

单测里 mock 抛异常是瞬时的，但真实 Redis 宕机时 Redisson 默认 3 次重试 + 1.5s 间隔，
接口会卡 10 秒以上。新增 `RedissonConfig` @Bean 显式配置：

| 参数 | 默认 | 新值 |
|---|---|---|
| `timeout` | 3000ms | 2000ms |
| `retryAttempts` | 3 | 1 |
| `retryInterval` | 1500ms | 500ms |

不用 `redisson.yaml`：Redisson 的 YAML 不走 Spring 占位符解析，容器（`petmall-redis`）和
本机（`127.0.0.1:6390`）地址不同，必须用 `@Bean` + `@Value` 注入环境变量。

秒杀 Controller 也加了 `RedisException` catch → 503「秒杀服务暂不可用」，
不假装成功、不降级到 DB 同步下单（那会把流量打回数据库行锁）。

### 9.3 真实故障演练结果（停掉 petmall-redis 容器）

| 场景 | 耗时 | 结果 |
|---|---|---|
| 登录 | 1.81s | 200，降级放行 |
| `/user/info`（ver=2 的 token） | 0.61s | 200，未被误踢 |
| 秒杀抢购 | 1.19s | code=503，明确提示暂不可用 |
| 秒杀轮询 | 0.12s | 401（未带 token，正常） |

恢复 Redis 后一切正常。单测新增 `AuthInterceptorTest` 4 条（含"Redis 宕机时高版本 token 不被踢"），
共 57 条全过。

### 9.4 明确不做的兜底

- 秒杀不降级到 DB 同步下单：那会绕过 Redis 预扣、打满数据库连接池，比"不可用"更糟；
- 整机宕机靠数据卷（MySQL/Redis AOF/图片）+ compose `restart: unless-stopped` + cpolar 开机自启恢复，
  项目内部不做双机热备（超出范围）。
