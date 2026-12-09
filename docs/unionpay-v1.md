# 银联全渠道支付接入（2026-12-07）

> 状态：**已实现并通过真实付款端到端验证（2026-12-07）**。91 条单测全过（新增 7 条）。
>
> **第二轮真实付款又暴露的坑**：银联测试环境后台通知可能不发（不像支付宝必发），
> 导致"钱扣了订单没变"，再点支付银联报"重复交易"。修复：加 `queryTrans.do` 查单兜底——
> `/pay/status` 轮询 + 前端订单列表加载时静默查单，查到 respCode=00 就复用 confirmPayment 入账。
> 还修了响应解析 bug：银联查单响应是一整行 `key=value&...`（含多行 PEM 证书），
> 必须按 `&` 切分，按行读会解析全错。已验证：真实扣款的订单通过查单补偿入账成功
> （queryId=172612072208216218108，订单 status 0→1，trade_no 落库）。
> 真实验证：沙箱付款 2000 元 → 后台通知验签通过 → 订单 status=2（待发货）、
> payment.method=5/status=1/trade_no=222612072153013528128 落库、日志"银联支付成功"。
>
> **真实付款才暴露的两个 bug**（单测发现不了）：
> ① 5.1.0 通知带 `signPubKeyCert`，必须用**通知里那张证书的公钥**验签，本地 root.cer 是验证证书链用的；
> ② 银联同步回跳用 POST，nginx 静态回落 `/index.html` 拒绝 POST → 405；
> 修法：POST 页面请求 302 → GET（用 `$http_host` 保留端口，不能写 `$host`）。
> 触发原因：支付宝沙箱服务端故障（支付宝技术确认我方参数无误但无法解决），
> 需要一个**个人可用、能真实跑通付款+回调**的支付渠道作为可演示的替代。
> 微信支付个人无法申请商户号；银联开放平台个人注册即得测试商户号 + 测试证书 + 测试卡号——**唯一可行选项**。
>
> **方案修正（2026-12-07 实测后）**：原设计用 6.0 `api/trans.do`，但官方 6.0 二维码支付文档
> 散落在动态页面/PDF 里抓不到完整字段（`bizMethod` / `bizContent` 互相矛盾），继续猜就是硬试。
> 改用 **5.1.0 前台支付 `gateway/api/frontTransReq.do`**——文档齐全、SDK 开源实现可查、测试卡号配套。
> 实测已跑通：签名被银联接受、返回收银台自动提交表单（订单号/金额正确）。
> 6.0 搁置，等官方完整文档再说。

## 0. 为什么选银联全渠道 6.0 而不是 5.1 前台支付

银联有两套测试入口：

| 方案 | 地址 | 评价 |
|---|---|---|
| 5.x 前台支付 | `gateway.test.95516.com/gateway/api/frontTransReq.do` | 跳银联收银台，行为和支付宝最像，但**功能缩水版** |
| **6.0 全渠道**（采用） | `gateway.test.95516.com/api/trans.do` | 统一接口，支持二维码/APP/公众号，订单查询/退款也走同一地址；用户说"要做就做全点" |

选 6.0，前端展示**二维码**（用户用云闪付/微信/支付宝扫码），这比单纯跳转收银台更贴近真实电商的聚合支付形态。

## 1. 测试环境参数（已获取）

```
测试商户号 merId: 777290058213939
测试网关:         https://gateway.test.95516.com/api/trans.do
签名算法:         RSA-SHA256（SHA256withRSA）
证书（D:\Dev\key\银联）:
  acp_test_sign.zip  → acp_test_sign.pfx   商户私钥证书（签名，密码 000000）
  acp_test_root.cer                         根证书（验签银联响应/回调）
```

**6.0 公共请求参数**：

| 字段 | 值 |
|---|---|
| `version` | `6.0.0` |
| `encoding` | `UTF-8` |
| `signMethod` | `RSA-SHA256` |
| `merId` | 测试商户号 |
| `merCertId` | pfx 证书序列号（十进制，用 JDK 从 pfx 读出） |
| `bizMethod` | 业务方法名（如 `busicPay` / `queryTrans` / `refund`，按实际文档填） |
| `signature` | 签名字段 |

**签名规则**：除 `signature` 外所有参数按 key 升序排列，`k=v&k=v` 拼接 → SHA-256 摘要 → 商户私钥签名 → Base64。
验签同理，用根证书公钥。

## 2. 与现有支付体系的关系（核心设计）

**复用现有订单/支付表，只加业务类型字段**，不新建一套：

```
payment.payment_method:  1=余额  2=支付宝  3=微信(预留)  4=银联(本次新增)
payment.trade_no:        银联的 queryId（渠道交易号）
payment.payment_no:      我们的支付流水号（PT/RC 前缀保持不变）
```

**回调统一入口**：新增 `POST /pay/unionpay/notify`（不走支付宝的 `/pay/alipay/notify`）——
两套验签逻辑差异大（RSA2 密钥 vs pfx 证书），分开更清晰。

但**业务分发复用同一套**：`PayController` 里把回调后的入账逻辑抽成共用方法
`confirmPayment(paymentNo, tradeNo, amount, channel)`，银联回调验签通过后也调它——
幂等、异常流水、余额更新全部复用，**不写第二遍**。

## 3. 支付流程（6.0 二维码）

```
用户下单/充值 → 选"银联支付"
  → 后端生成支付流水号（PT/RC 前缀，复用现有）
  → 构造 6.0 请求（bizMethod=busicPay 或对应二维码产品）
  → 私钥签名 → POST trans.do
  → 银联返回 qrCode/支付地址
  → 前端展示二维码（用户用云闪付/支付宝/微信扫码付款）
  → 付款完成：
      a. 后台通知 POST /pay/unionpay/notify（验签 → 入账）
      b. 前端轮询 /order/pay/status/{no} → 查单兜底（bizMethod=queryTrans）
```

**查单兜底复用现有**：`syncAlipayPayment()` 那套定时任务的模式照搬，只是把网关换成银联 6.0 `queryTrans`。

## 4. 证书加载（不入库）

pfx/根证书放在宿主机 `/opt/pet-mall/certs/unionpay/`（bind mount 进后端容器），
路径通过环境变量 `UNIONPAY_CERT_PFX` / `UNIONPAY_CERT_ROOT` 配置，**证书文件绝不入库**。

```java
@PostConstruct
void validate() {
    // 启动时加载 pfx 失败/证书过期 → 直接炸，不等用户支付才发现
    KeyStore ks = KeyStore.getInstance("PKCS12");
    ks.load(new FileInputStream(pfxPath), "000000".toCharArray());
    // 读 merCertId = 证书序列号（十进制）
}
```

## 5. 前端改动

- 订单支付页 / 用户中心充值页 → 支付方式多一个「银联支付」；
- 点击后调用 `POST /order/{id}/pay/unionpay` 或 `/user/recharge/unionpay`；
- 后端返回二维码内容（或支付 URL），前端用 `qrcode` 库渲染二维码；
- 轮轮询现有状态接口即可（`/order/pay/status/{no}` / `/user/recharge/status/{no}`），
  后端根据 payment_method 自动选银联查单。

## 6. 验证清单

- [ ] 单测：签名串拼接顺序、pfx 加载、merCertId 提取、验签成功/失败；
- [ ] 真实建单：调 trans.do 返回二维码，不报签名错误；
- [ ] 扫码付款：用银联测试卡号/云闪付完成付款；
- [ ] 后台通知：cpolar 收到 notify → 验签通过 → 订单/充值到账（**核心验证点**）；
- [ ] 重复通知幂等：同 queryId 两次通知只入账一次；
- [ ] 查单兜底：不付款时轮询走 queryTrans，状态正确；
- [ ] 前端二维码渲染 + 状态轮询；
- [ ] 三证书/两证书够不够（如报"缺少中级证书"再补）。

## 7. 明确不做

- 不做微信/支付宝渠道的聚合（银联 6.0 一个接口能受理多渠道，但我们的前端只展示一个二维码）；
- 不做退款的自动化（先做支付+查单，退款接口同网关但本次不集成）；
- 不做生产环境配置（生产证书要走入网流程，个人拿不到）；
- 不新建订单/充值表（复用 payment + trade_no 字段）。

## 8. 工作量与顺序

| 阶段 | 内容 |
|---|---|
| 0 | **可行性验证**（写最小脚本跑一笔测试卡支付，确认 6.0 能通、后台通知能到 cpolar） |
| 1 | pom 加银联 SDK（或手写签名，去掉 SDK 依赖）；证书加载 + 签名验签工具类 |
| 2 | `UnionpayGateway` + Controller 接口（支付发起 + notify） |
| 3 | 业务分发复用 + 查单兜底 |
| 4 | 前端加银联支付选项 + 二维码 |
| 5 | 单测 + 端到端验证 + README |

## 9. 风险

- **6.0 文档字段多且杂**：`bizMethod` 具体值、二维码产品编码可能要对文档查很久，阶段 0 的验证脚本能提前暴露；
- **后台通知可能不到达**：如果银联沙箱只走前台返回不发后台通知，核心的"异步回调入账"演示不了——阶段 0 必须验证；
- **证书路径**：容器里要挂 `/opt/pet-mall/certs/unionpay`，证书不入库；
- **调试成本**：银联测试环境的错误码不如支付宝友好，签名错误排查可能耗时。
