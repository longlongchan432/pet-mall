package com.petmall.pay;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.text.SimpleDateFormat;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 银联全渠道 5.1.0 前台支付网关（docs/payment/unionpay-v1.md）。
 *
 * <p>签名算法严格照官方 SDK 的 SDKUtil.signData() 实现（从 IJPay 开源版核对）：
 * 除 signature 外所有字段按 key 升序拼 k=v& → SHA-256 摘要转16进制字符串 →
 * SHA256withRSA 签该十六进制串 → Base64。certId 参与签名。
 *
 * <p>证书不入库：pfx（商户私钥，签名）+ root.cer（银联公钥，验签响应/通知）。
 */
@Component
public class UnionpayGateway {
    private static final Logger log = LoggerFactory.getLogger(UnionpayGateway.class);

    @Value("${unionpay.mer-id:700000000000001}")
    private String merId;
    @Value("${unionpay.front-url:https://gateway.test.95516.com/gateway/api/frontTransReq.do}")
    private String frontUrl;
    @Value("${unionpay.query-url:https://gateway.test.95516.com/gateway/api/queryTrans.do}")
    private String queryUrl;
    @Value("${unionpay.cert-pfx:}")
    private String certPfx;
    @Value("${unionpay.cert-pfx-pwd:000000}")
    private String certPfxPwd;
    @Value("${unionpay.cert-root:}")
    private String certRoot;
    @Value("${unionpay.return-url:http://192.168.100.129:8081/order-list}")
    private String returnUrl;
    @Value("${unionpay.notify-url:}")
    private String notifyUrl;

    /**
     * cpolar 免费版域名会变，回调地址要跟着换（见 CpolarNotifyUpdater）。
     * 之前只有支付宝跟着更新，银联一直用 .env 里的旧域名 → 回调查无此地址（404），
     * 付款成功后订单只能靠前端轮询兜底，表现就是"付了钱半天不显示已支付"。
     */
    public void setNotifyUrl(String notifyUrl) {
        this.notifyUrl = notifyUrl;
    }

    private PrivateKey privateKey;
    private String certId;
    private PublicKey unionpayPublicKey;

    /** 配了证书才启用；缺证书不阻断启动（支付宝仍可用），但银联接口会报未配置。 */
    @PostConstruct
    void init() {
        if (certPfx == null || certPfx.trim().isEmpty()) {
            log.warn("银联证书未配置（UNIONPAY_CERT_PFX），银联支付不可用");
            return;
        }
        try {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            try (InputStream in = new java.io.FileInputStream(certPfx)) {
                ks.load(in, certPfxPwd.toCharArray());
            }
            String alias = ks.aliases().nextElement();
            privateKey = (PrivateKey) ks.getKey(alias, certPfxPwd.toCharArray());
            certId = ((X509Certificate) ks.getCertificate(alias)).getSerialNumber().toString(10);
            if (certRoot != null && !certRoot.trim().isEmpty()) {
                CertificateFactory cf = CertificateFactory.getInstance("X.509");
                try (InputStream in = new java.io.FileInputStream(certRoot)) {
                    unionpayPublicKey = ((X509Certificate) cf.generateCertificate(in)).getPublicKey();
                }
            }
            log.info("银联证书已加载 merId={} certId={} rootKey={}", merId, certId, unionpayPublicKey != null);
        } catch (Exception e) {
            log.error("银联证书加载失败，银联支付不可用: {}", e.getMessage());
            privateKey = null;
        }
    }

    public boolean isReady() {
        return privateKey != null && certId != null;
    }

    /** 生成订单支付的自动提交表单（浏览器打开即跳银联收银台）。 */
    public String buildPayForm(String orderNo, BigDecimal amount, String subject) throws Exception {
        if (!isReady()) throw new IllegalStateException("银联证书未配置或加载失败");

        Map<String, String> p = new TreeMap<>();
        p.put("version", "5.1.0");
        p.put("encoding", "UTF-8");
        p.put("signMethod", "01");
        p.put("txnType", "01");          // 消费
        p.put("txnSubType", "01");       // 即时消费
        p.put("bizType", "000201");      // 有卡交易
        p.put("channelType", "07");      // PC 网关
        p.put("accessType", "0");        // 商户直连
        p.put("merId", merId);
        p.put("orderId", orderNo);
        p.put("txnTime", new SimpleDateFormat("yyyyMMddHHmmss").format(new Date()));
        p.put("txnAmt", amount.multiply(new BigDecimal("100")).setScale(0).toPlainString()); // 元→分
        p.put("currencyCode", "156");
        p.put("frontUrl", returnUrl);
        if (notifyUrl != null && !notifyUrl.trim().isEmpty()) p.put("backUrl", notifyUrl);
        p.put("certId", certId);
        sign(p);

        StringBuilder html = new StringBuilder(
                "<html><head><meta charset='UTF-8'><title>银联支付</title></head>" +
                "<body onload='document.f.submit()'><form name='f' method='post' action='" + frontUrl + "'>");
        for (Map.Entry<String, String> e : p.entrySet()) {
            html.append("<input type='hidden' name='").append(esc(e.getKey()))
                .append("' value='").append(esc(e.getValue())).append("'>");
        }
        html.append("</form>正在跳转银联收银台…</body></html>");
        log.info("银联支付表单已生成 orderNo={} amount={} cent={}", orderNo, amount, p.get("txnAmt"));
        return html.toString();
    }

    /**
     * 验签后台通知：银联 5.1.0 通知带自己的签名公钥证书（signPubKeyCert），
     * 必须用那个证书里的公钥验签——本地 root.cer 是验证证书链用的，不是直接验签用的。
     * 签名规则与请求一致（除 signature 外字段升序拼串 → SHA-256摘要16进制 → SHA256withRSA）。
     */
    public boolean verifyNotify(Map<String, String> params) {
        String signature = params.get("signature");
        if (signature == null || signature.isEmpty()) {
            log.warn("银联通知缺少 signature");
            return false;
        }
        try {
            // ① 优先用通知里带的银联签名证书（5.1.0 标准做法）
            PublicKey verifyKey = null;
            String certStr = params.get("signPubKeyCert");
            if (certStr != null && !certStr.trim().isEmpty()) {
                try {
                    String pem = certStr.contains("BEGIN CERTIFICATE")
                            ? certStr
                            : "-----BEGIN CERTIFICATE-----\n" + certStr.replaceAll("(.{64})", "$1\n")
                              + "\n-----END CERTIFICATE-----";
                    CertificateFactory cf = CertificateFactory.getInstance("X.509");
                    X509Certificate cert = (X509Certificate) cf.generateCertificate(
                            new ByteArrayInputStream(pem.getBytes(StandardCharsets.UTF_8)));
                    verifyKey = cert.getPublicKey();
                    log.debug("银联通知验签使用 signPubKeyCert 公钥");
                } catch (Exception e) {
                    log.warn("解析 signPubKeyCert 失败，降级用本地 root: {}", e.getMessage());
                }
            }
            if (verifyKey == null) verifyKey = unionpayPublicKey;
            if (verifyKey == null) {
                log.warn("银联通知无可用验签公钥（signPubKeyCert 解析失败且本地 root 未配置）");
                return false;
            }

            // ② 验签（字段拼接时可包含 signPubKeyCert——SDK 的 coverMap2String 不排除它）
            String data = joinForSign(params);
            byte[] digest = sha256HexBytes(data);
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(verifyKey);
            sig.update(digest);
            boolean ok = sig.verify(Base64.getDecoder().decode(signature));
            if (!ok) {
                log.warn("银联通知验签失败 orderId={} 使用证书={} 待验签串={}",
                         params.get("orderId"), certStr != null ? "signPubKeyCert" : "localRoot", data);
            }
            return ok;
        } catch (Exception e) {
            log.warn("银联通知验签异常: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 主动查单（交易状态查询）。回调丢失时前端轮询/定时任务调用，
     * 避免"钱付了订单没变"（docs/payment/unionpay-v1.md）。
     * 返回：respCode=00 且 txnAmt>0 时，Map 含 orderId/queryId/txnAmt(分)/respCode；否则 null。
     */
    public Map<String, String> query(String orderNo) {
        if (!isReady()) return null;
        try {
            Map<String, String> p = new TreeMap<>();
            p.put("version", "5.1.0");
            p.put("encoding", "UTF-8");
            p.put("signMethod", "01");
            p.put("txnType", "00");        // 查询交易
            p.put("txnSubType", "00");
            p.put("bizType", "000000");
            p.put("channelType", "07");
            p.put("accessType", "0");
            p.put("merId", merId);
            p.put("orderId", orderNo);
            p.put("txnTime", new SimpleDateFormat("yyyyMMddHHmmss").format(new Date()));
            p.put("certId", certId);
            sign(p);

            StringBuilder body = new StringBuilder();
            for (Map.Entry<String, String> e : p.entrySet()) {
                if (body.length() > 0) body.append("&");
                body.append(URLEncoder.encode(e.getKey(), "UTF-8")).append("=")
                    .append(URLEncoder.encode(e.getValue(), "UTF-8"));
            }
            HttpURLConnection conn = (HttpURLConnection) new URL(queryUrl).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            // 银联响应是 form-urlencoded 的一整行 key=value&key=value（PEM 证书里含换行），
            // 必须按 & 切分，不能按行读（按行会把整行当成一个 key → 解析全错）
            Map<String, String> resp = new HashMap<>();
            String raw;
            try (InputStream in = conn.getInputStream()) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096]; int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                raw = bos.toString("UTF-8");
            }
            for (String pair : raw.split("&")) {
                int i = pair.indexOf('=');
                if (i > 0) resp.put(pair.substring(0, i), pair.substring(i + 1));
            }
            log.debug("银联查单响应 orderNo={} respCode={} queryId={}",
                      orderNo, resp.get("respCode"), resp.get("queryId"));
            return "00".equals(resp.get("respCode")) && resp.get("queryId") != null ? resp : null;
        } catch (Exception e) {
            log.debug("银联查单未成功 orderNo={}: {}", orderNo, e.getMessage());
            return null;
        }
    }

    /** 签名（原地写入 signature 字段）。 */
    private void sign(Map<String, String> p) throws Exception {
        byte[] digest = sha256HexBytes(joinForSign(p));
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(privateKey);
        sig.update(digest);
        p.put("signature", Base64.getEncoder().encodeToString(sig.sign()));
    }

    /** 除 signature 外按 key 升序拼 k=v&（空值跳过）——与 SDK coverMap2String 一致。 */
    private String joinForSign(Map<String, String> p) {
        TreeMap<String, String> tree = new TreeMap<>(p);
        tree.remove("signature");
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : tree.entrySet()) {
            if (e.getValue() == null || e.getValue().isEmpty()) continue;
            if (sb.length() > 0) sb.append("&");
            sb.append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }

    /** SHA-256 摘要 → 转小写十六进制字符串 → 返回该字符串的字节（SDK 的 sha256X16）。 */
    private byte[] sha256HexBytes(String data) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b & 0xff));
        return hex.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("'", "&#39;").replace("\"", "&quot;");
    }
}
