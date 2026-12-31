# 商家手机号验证码登录/注册（2026-12-09）

> 状态：**已实现并验证（2026-12-09）**。后端单测全过、前后端编译通过。
> 真实验证：新手机号 → 发 merchant-register 验证码 → 商家注册成功（role=1，JWT 签发正常）；
> 普通手机号走商家登录被拒（"手机号未注册"）。验证码读取用 docker logs（Log 降级）或
> redis-cli 时注意输出可能带控制字符，需正则提取 6 位数字。
> 触发原因：用户端早已支持手机号登录/注册/重置密码（`docs/account/phone-auth-v1.md`），
> 商家端只能用户名密码，且账号只能管理员创建——演示"完整认证链路"时明显不对称。

## 0. 现状

| 端 | 登录 | 注册 |
|---|---|---|
| 用户 role=0 | 用户名/密码 + 手机号验证码（login/register/reset） | 自助（用户名或手机号） |
| 商家 role=1 | 仅用户名/密码（共用 `/user/login`） | 仅管理员 `/admin/create-merchant` |
| 管理员 role=2 | 仅用户名/密码 | 管理员创建 |

`PhoneAuthServiceImpl` 已具备完整能力：验证码生成/60s节流/5次失败熔断/防重放/JWT签发，
但 `createUser()` 写死 `setRole(0)`；`SCENES` 只有 login/register/reset。

## 1. 核心约束（面试会被追问）

### 1.1 一个手机号 = 一个账号，role 固定

不允许同一手机号既是用户又是商家。理由：
- 真实电商里商家身份需要资质审核，与消费者身份是两条链路；
- JWT 里 role 必须唯一确定，不能"看从哪个入口登录决定角色"——那会产生权限混乱（同一手机号从用户入口进就是用户、商家入口进就是商家，等于任何人都能提权）。

实现约束：`merchantRegisterWithCode` 注册时 `selectByPhone(phone)` 非空就拒绝（不管对方是什么 role）。

### 1.2 验证码场景隔离

新增场景 `merchant-register`（登录不需要新场景，见下）。
**为什么注册要新场景**：用户端 `register` 和商家端注册共用同一个验证码 key
（`code:{phone}:register`）会导致跨端重放——用户注册拿的码能用来注册商家。
用 `merchant-register` 隔离后各管各的。

**登录为什么不用新场景**：登录是"验证已存在账号"，不是创建新身份——
任意手机号 + 登录验证码都能登，但**查到的用户 role 必须是 1 才放行**，
不是商家就拒绝（"该手机号不是商家账号"）。这里不存在提权，因为 role 来自 DB。

### 1.3 保留管理员创建商家入口

`/admin/create-merchant` 不删——管理员仍可批量创建/指定初始状态，和自助注册并存。
README 里说清楚两个入口的用途。

## 2. 后端设计

### 2.1 `PhoneAuthService` 新增两个方法

```java
/** 商家手机号登录：验证码通过后查 DB，role 必须是 1 才签发 JWT。 */
Map<String, Object> merchantLoginWithCode(String phone, String code);

/** 商家手机号注册：手机号未被任何角色占用 + 验证码（merchant-register 场景）→ 建 role=1 用户 + 补密码。 */
Map<String, Object> merchantRegisterWithCode(String phone, String code, String password);
```

### 2.2 `PhoneAuthServiceImpl` 改动

- `SCENES` 加 `"merchant-register"`；
- `verifyAndGetUser` 加一个 `requiredRole` 参数（或新增专用方法）：登录查到用户后校验 `role == 1`；
- `createUser(phone, role)` 参数化：原调用传 0，商家注册传 1；
- `registerWithCode` 逻辑复用：抽私有方法 `registerWithRole(phone, code, password, scene, role)`。

### 2.3 `UserController` 新增接口

```
POST /user/merchant/phone/login      {phone, code}              → {token, user}
POST /user/merchant/phone/register   {phone, code, password}    → {token, user}
```

放在 UserController 而非新建 MerchantController——用户/商家共用 user 表和 JWT 体系，
接口路径带 `/merchant/` 前缀已经足够区分，避免多一个 Controller 的空壳。

### 2.4 安全约束（沿用现有）

- 60 秒发送间隔、5 次验证码错误熔断、验证码一次性（verifyCodeOnly 删 key）——全部复用；
- 未登录也能调（公开接口，WebConfig 白名单 `/user/phone/**` 已覆盖，新增路径要补白名单）；
- 账号 `status=0` 禁用照旧拦截。

## 3. 前端设计（`admin/src/views/Login.vue`）

- 加 `el-tabs`：「账号密码」/「手机号」；
- 手机号 tab：手机号输入 + 验证码输入 + 「获取验证码」按钮（60 秒倒计时）+ 密码输入（注册时必填）；
- 底部小字切换："已有商家账号？验证码登录" / "还没有账号？手机号注册"；
- 复用 `/user/sms/send`（scene=merchant-register 用于注册、scene=login 用于登录）；
- store 加 `merchantPhoneLogin/Register` action，拿到 token 后和现有 login 一样 commit + 跳 dashboard；
- role 校验不变：只有 role=1 或 2 能进后台（验证码注册的商家是 role=1，自然通过）。

## 4. 验证清单

- [ ] 新手机号 → 发 `merchant-register` 验证码 → 注册 → 拿到 token，DB role=1；
- [ ] 同手机号再注册 → 拒绝"手机号已注册"；
- [ ] 用**用户手机号**（role=0）走商家验证码登录 → 拒绝"该手机号不是商家账号"；
- [ ] 商家手机号走用户 `/user/phone/login` → 能登录（JWT role=1 正确）——这是合理行为，商家也是 user 表账号；
- [ ] 用户注册场景的验证码不能用于商家注册（场景隔离）；
- [ ] 60s 节流 / 5 次熔断 / 验证码防重放照旧生效；
- [ ] 管理员创建商家入口不受影响；
- [ ] 前端两个 tab 切换、60 秒倒计时、注册/登录正常跳转；
- [ ] 单测 + 端到端 + README 同步。

## 5. 明确不做

- 不做营业执照/资质上传审核（演示项目，真实电商才需要）；
- 不做管理员手机号注册（管理员仍由系统内置/管理员创建）；
- 不做"用户升级为商家"（一个手机号 role 固定，见 §1.1）；
- 不删管理员创建商家接口。
