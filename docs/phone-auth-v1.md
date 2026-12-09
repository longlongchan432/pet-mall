# 手机号登录/注册设计 v1（2026-12-07）

> 状态：**已实现并通过端到端验证（2026-12-07）**。65 条单测全过（新增 8 条）。
> 验证：发码（Log 降级）→ 自动注册 → JWT 访问 → 重放拦截 → 60s 限流 → 5 次错误锁定，全部通过。
> 已验证依赖：阿里云 SDK core 4.6.4 + dysmsapi 2.2.1 可从阿里云镜像拉取，离线也能编译。
> 参考 `D:\Dev\Projects\myproject\hm-dianping`（黑马点评）的短信登录实现。
>
> 端到端踩坑记录：自动注册时 `user.password` 为 null 导致 DB 报 NOT NULL——
> 单测 mock 了 mapper 没暴露，真实 DB 抓到。已修：自动注册生成随机初始密码并补单测断言。

## 0. 为什么要做

当前登录是"用户名 + MD5 无盐密码"，是教学项目常见做法但对求职项目不够真实。
手机号验证码登录是真实互联网项目的主流方式，能带出验证码存储、限流、防重放、自动注册等真实工程问题。

**现实约束**：个人实名账号无法申请短信签名（平台合规限制，非"可能被拒"），所以真实发短信这条路走不通。
但**真实的是链路，不是那 0.04 元的短信**——所有核心逻辑（生成/存储/限流/校验/防重放/自动注册）和真实短信完全一样，
只有最后一公里用 Log 降级。

## 1. 与黑马点评的对比：复用什么、不复用什么

参考实现：`hm-dianping/src/main/java/com/hmdp/service/impl/UserServiceImpl.java:49-121`。

### 1.1 直接复用

| 点 | 黑马做法 | 我们复用 |
|---|---|---|
| 手机号格式校验 | `RegexUtils.isPhoneInvalid(phone)`（正则 `^1[3-9]\d{9}$`） | 复用同样的正则，写进 `PhoneUtil` |
| 验证码生成 | `RandomUtil.randomNumbers(6)` | 用 JDK `SecureRandom` 生成 6 位（更安全，不引入 Hutool 依赖） |
| 验证码存储 | `Redis: login:code:{phone} = code, TTL 2min` | 复用思路，key 改成 `petmall:auth:sms:code:{phone}:{scene}` |
| 验证码打印 | `log.debug("发送验证码成功，验证码：{}", code)` | 复用降级思路，改成 `log.info` + 明显格式 |
| 自动注册 | 登录时手机号不存在 → `createUserWithPhone()` | 复用：手机号登录即自动注册 |

### 1.2 明确不复用（关键）

| 黑马做法 | 为什么不复用 |
|---|---|
| 登录成功后生成 UUID 随机 token，用户信息存 Redis Hash `login:token:{token}` | 我们已有 **JWT + 版本号**体系（`petmall:auth:ver:{userId}`），支撑登出/改密/封禁即时失效。照搬等于推翻刚做的安全体系 |
| `LoginInterceptor` 用 ThreadLocal (UserHolder) 存用户 | 我们用 `request.setAttribute`，拦截器已和 JWT 深度集成 |
| 无发送频率限制 | 加 60 秒间隔，防短信轰炸（Log 实现也要限流，链路完整） |
| 验证码验证后不删 key | 验证成功/失败达到上限都删，防重放和暴力猜码 |
| 不区分验证码场景 | 加 `scene=login/register/reset`（Log 实现也要有完整语义） |

**核心原则**：复用"验证码流程"，不复用"会话管理"——会话管理我们已经有更好的方案。

## 2. Redis Key 设计

前缀 `petmall:auth:*` 与现有认证模块共用（爆破防护、token 版本号），隔离于 `petmall:ai:*` / `petmall:seckill:*`。

| Key | 类型 | 示例 | TTL | 用途 |
|---|---|---|---|---|
| `petmall:auth:sms:code:{phone}:{scene}` | String | `...:13800138000:login` → `482913` | 5 min | 验证码本体 |
| `petmall:auth:sms:sent:{phone}` | String | `...:sent:13800138000` → `1` | 60 s | 发送间隔（防轰炸，scene 无关） |
| `petmall:auth:sms:fails:{phone}:{scene}` | String（整数） | `...:fails:138...:login` → `3` | 5 min | 验证码错误次数，达 5 次删 code key |
| `petmall:auth:ver:{userId}` | String（整数） | `petmall:auth:ver:1` → `2` | 30 天 | 已有：JWT 版本号，登录成功时读它签发 token |

## 3. 短信发送抽象（SmsService）

```java
public interface SmsService {
    /** 发送验证码；phone 已校验、code 是 6 位数字。 */
    void sendCode(String phone, String code, String scene);
}
```

两个实现，按配置自动切换：

| 实现 | 触发条件 | 行为 |
|---|---|---|
| `AliyunSmsServiceImpl` | `aliyun.sms.access-key-id` 非空 | 调用阿里云 SMS SDK（`SendSmsRequest`，签名/模板从配置读）。代码完整，将来有资质直接用 |
| `LogSmsServiceImpl` | 无 AccessKey（当前状态） | `log.info("【短信验证码】{} {}验证码={}，5分钟内有效", phone, scene, code)` |

用 Spring `@ConditionalOnProperty(name = "aliyun.sms.access-key-id", matchIfMissing = false)` 控制哪个 Bean 生效，
或直接在一个 Service 里 `if (StringUtils.hasText(accessKeyId))` 分支——后者更简单，选后者。

> 阿里云 SDK 依赖：`aliyun-java-sdk-core:4.6.4` + `aliyun-java-sdk-dysmsapi:2.2.1`，
> 2026-12-07 已验证：在线模式从阿里云镜像拉取成功，离线也能编译。**真实 SDK 调用代码完整写入**，
> 运行时按配置决定走真实发送还是 Log 降级。

## 4. 接口设计

### 4.1 发送验证码

```
POST /user/sms/send
Body: { "phone": "13800138000", "scene": "login" }   // scene: login/register/reset
```

流程：

```
1. PhoneUtil.isValid(phone) → 否：返回"手机号格式错误"
2. scene 白名单校验（login/register/reset）→ 否：返回"场景不支持"
3. 查 sent key → 存在：返回"发送太频繁，请 60 秒后再试"
4. SecureRandom 生成 6 位验证码
5. SET code key EX 300s；SET sent key EX 60s；DEL fails key
6. smsService.sendCode(phone, code, scene)  → Log 实现打印到日志
7. 返回成功（不返回验证码本身！演示时从日志看）
```

### 4.2 手机号登录（自动注册）

```
POST /user/phone/login
Body: { "phone": "13800138000", "code": "482913" }
```

流程：

```
1. 校验手机号格式
2. 查 code key → 不存在：返回"验证码已过期，请重新获取"
3. 比对 code → 不一致：INCR fails key；达 5 次删 code key + fails key，返回"验证码错误次数过多"；否则返回"验证码错误"
4. 一致：删 code key + fails key（防重放）
5. userMapper.selectByPhone(phone)
   → 不存在：自动创建用户（phone + 随机用户名 + 默认角色 0 + 状态 1），INSERT
   → 存在：检查 status=0 则拒绝"账号已被禁用"
6. 签发 JWT：jwtUtil.generateToken(userId, username, role)  ← 带版本号，与现有体系一致
7. 返回 {token, user}（和用户名登录的返回结构一致）
```

**为什么登录时自动注册**：真实 App 的常见做法（手机号即身份），黑马点评也是这么做的。用户不需要先注册再登录。

### 4.3 手机号注册（显式，可选）

```
POST /user/phone/register
Body: { "phone": "...", "code": "...", "password": "..." }
```

和 4.2 类似，但**不自动创建已存在的用户**——已存在返回"手机号已注册"。用于"注册"入口明确绑定密码的场景。

### 4.4 重置密码

```
POST /user/phone/reset-password
Body: { "phone": "...", "code": "...", "newPassword": "..." }
```

验证 code 后调现有 `UserServiceImpl.resetPassword` 逻辑（按 phone 查用户 → 更新密码 → INCR 版本号）。

## 5. 数据库变更

`user.phone` 字段已存在，但**没有唯一索引**。加：

```sql
ALTER TABLE user ADD UNIQUE KEY uk_phone (phone);
```

注意：历史数据里可能有重复/空 phone，先查再建索引：

```sql
SELECT phone, COUNT(*) FROM user WHERE phone IS NOT NULL AND phone <> '' GROUP BY phone HAVING COUNT(*) > 1;
```

如果有重复，先清理再加索引。本地和虚拟机两边都要执行；种子 SQL `sql/pet_mall.sql` 同步加索引。

## 6. 前端改动

登录页 `frontend/src/views/Login.vue` 和注册页（如果有）：

| 改动 | 说明 |
|---|---|
| Tab 切换 | 「账号登录」/「手机号登录」两个 Tab |
| 手机号登录表单 | 手机号输入 + 验证码输入 + 「获取验证码」按钮 |
| 60 秒倒计时 | 点击获取后按钮禁用并显示 `60s 后重发`，用 `setInterval` |
| 提交 | 调 `/user/phone/login`，拿到 token 后和账号登录走同一套 store 逻辑 |
| 错误提示 | 后端返回的 message 直接 `$message.error` |

验证码从哪看：本地开发从后端控制台日志 `【短信验证码】...`，演示时打开后端终端即可。

## 7. 安全设计

| 威胁 | 防护 |
|---|---|
| 短信轰炸 | `sms:sent:{phone}` 60 秒间隔 |
| 暴力猜验证码 | `sms:fails:{phone}:{scene}` 5 次上限，达上限删 code |
| 验证码重放 | 验证成功后立即删 code key |
| 验证码跨场景复用 | key 含 scene，login 的码不能用于 reset |
| 手机号被抢注 | `uk_phone` 唯一索引 |
| 封禁用户手机号登录 | 自动注册路径也要检查 status=0（同 4.2 步骤 5） |

## 8. 实现清单

| 文件 | 改动 |
|---|---|
| `backend/pom.xml` | 加阿里云 SMS SDK 依赖（若离线拉不到，先跳过，只保留接口） |
| `application.yml` | 加 `aliyun.sms.*` 配置占位（access-key-id / secret / sign-name / template-code） |
| `PhoneUtil.java` | 手机号正则校验 |
| `SmsService.java` + `SmsServiceImpl.java` | 发送抽象 + 双实现（阿里云/Log） |
| `PhoneAuthService.java` + Impl | 验证码生成/存储/校验/自动注册，复用 `AuthService` 的 Redis 习惯 |
| `UserController.java` | 4 个新接口（send / phone-login / phone-register / phone-reset） |
| `UserMapper.xml` | 确认 `selectByPhone` 已有（已确认，无需改） |
| `sql/pet_mall.sql` | user 表加 `uk_phone` |
| `frontend/src/views/Login.vue` | Tab + 手机号表单 + 60s 倒计时 |
| 单测 | `PhoneAuthServiceImplTest`：格式校验、发送限流、验证码比对、失败锁定、自动注册、重放防护 |

## 9. 验证清单

- [ ] 发送验证码：日志出现 `【短信验证码】138... login验证码=xxxxxx`，Redis 有 code key（TTL 300s）和 sent key（TTL 60s）；
- [ ] 60 秒内重复发送 → 返回"发送太频繁"；
- [ ] 错误验证码 5 次 → 第 6 次返回"次数过多"，code key 被删；
- [ ] 正确验证码登录未注册手机号 → 自动创建用户 + 返回 JWT；
- [ ] JWT 能访问 `/user/info`，且 `ver` 与 Redis 版本号一致；
- [ ] 手机号已存在且 status=0 → 拒绝登录；
- [ ] 验证码用过后再次提交 → "验证码已过期"（防重放）；
- [ ] login 场景的验证码用于 reset → 失败（场景隔离）；
- [ ] 手机号注册：已注册手机号 → 拒绝；
- [ ] 唯一索引：DB 不允许两个用户同手机号；
- [ ] 前端 60 秒倒计时正常，登录后 store 里 token 与账号登录一致。

## 10. 明确不做

- 不做真实短信发送（个人无法申请签名）——但代码里保留阿里云 SDK 接法，有资质时配置即启用；
- 不做语音验证码 / 邮件验证码；
- 不做图形验证码滑块（超出范围）；
- 不改现有用户名密码登录（两套并存）；
- 不做手机号变更/绑定接口（后续需求）。
