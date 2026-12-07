package com.petmall.pay;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.DefaultAlipayClient;
import com.alipay.api.domain.AlipayTradeCloseModel;
import com.alipay.api.domain.AlipayTradePagePayModel;
import com.alipay.api.domain.AlipayTradeQueryModel;
import com.alipay.api.domain.AlipayTradeRefundModel;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradeCloseRequest;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.response.AlipayTradeCloseResponse;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.petmall.config.AlipayProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * 支付宝沙箱网关：电脑网站支付（alipay.trade.page.pay）。
 *
 * <p>只负责与支付宝通信，不碰业务状态；订单状态由 OrderService 在回调/查单后更新。
 */
@Component
public class AlipayGateway {
    private static final Logger log = LoggerFactory.getLogger(AlipayGateway.class);
    private static final String CHARSET = "UTF-8";
    private static final String SIGN_TYPE = "RSA2";
    private static final String PRODUCT_CODE = "FAST_INSTANT_TRADE_PAY";

    @Autowired
    private AlipayProperties props;

    private volatile AlipayClient client;

    private AlipayClient client() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    client = new DefaultAlipayClient(props.getGateway(), props.getAppId(),
                            props.getPrivateKey(), "json", CHARSET,
                            props.getAlipayPublicKey(), SIGN_TYPE);
                }
            }
        }
        return client;
    }

    /**
     * 生成电脑网站支付的自动提交表单 HTML，前端把它写进新窗口即跳收银台。
     *
     * <p>out_trade_no 用订单号：同一订单反复发起都是同一笔交易，天然幂等。
     */
    public String buildPagePayForm(String orderNo, BigDecimal amount, String subject) throws AlipayApiException {
        return buildPagePayForm(orderNo, amount, subject, null);
    }

    /**
     * 同 buildPagePayForm，但允许按业务覆盖同步跳回地址。
     *
     * <p>为什么需要：订单支付付完跳订单页，充值付完跳个人中心，两者的 return_url 不同。
     * 异步 notify_url 仍然全局共用（按单号前缀分发业务），不受影响。
     *
     * @param returnUrlOverride 本次支付的同步跳回地址；null 表示用全局配置
     */
    public String buildPagePayForm(String orderNo, BigDecimal amount, String subject,
                                   String returnUrlOverride) throws AlipayApiException {
        AlipayTradePagePayRequest request = new AlipayTradePagePayRequest();
        request.setNotifyUrl(props.getNotifyUrl());
        String returnUrl = (returnUrlOverride != null && !returnUrlOverride.trim().isEmpty())
                ? returnUrlOverride : props.getReturnUrl();
        if (returnUrl != null && !returnUrl.trim().isEmpty()) {
            request.setReturnUrl(returnUrl);
        }
        AlipayTradePagePayModel model = new AlipayTradePagePayModel();
        model.setOutTradeNo(orderNo);
        model.setTotalAmount(amount.setScale(2, RoundingMode.HALF_UP).toPlainString());
        model.setSubject(subject);
        model.setProductCode(PRODUCT_CODE);
        model.setTimeoutExpress("30m");
        request.setBizModel(model);
        return client().pageExecute(request).getBody();
    }

    /** 异步通知验签：必须用支付宝公钥，不是应用公钥。 */
    public boolean verifyNotify(Map<String, String> params) throws AlipayApiException {
        return AlipaySignature.rsaCheckV1(params, props.getAlipayPublicKey(), CHARSET, SIGN_TYPE);
    }

    /** 查单（回调丢失时的兜底）。 */
    public AlipayTradeQueryResponse query(String outTradeNo) throws AlipayApiException {
        AlipayTradeQueryRequest request = new AlipayTradeQueryRequest();
        AlipayTradeQueryModel model = new AlipayTradeQueryModel();
        model.setOutTradeNo(outTradeNo);
        request.setBizModel(model);
        return client().execute(request);
    }

    /**
     * 原路退款：钱退回用户支付宝，不能退到平台余额。
     *
     * @param tradeNo      支付宝交易号（回调里拿到的 trade_no）
     * @param outRequestNo 退款请求号，用订单号即可——同一单重复调用支付宝会按幂等处理
     */
    public boolean refund(String tradeNo, String outRequestNo, BigDecimal amount) {
        try {
            AlipayTradeRefundRequest request = new AlipayTradeRefundRequest();
            AlipayTradeRefundModel model = new AlipayTradeRefundModel();
            model.setTradeNo(tradeNo);
            model.setRefundAmount(amount.setScale(2, RoundingMode.HALF_UP).toPlainString());
            model.setOutRequestNo(outRequestNo);
            model.setRefundReason("用户申请退款");
            request.setBizModel(model);
            AlipayTradeRefundResponse resp = client().execute(request);
            if (!resp.isSuccess()) {
                log.warn("支付宝退款失败 tradeNo={} code={} msg={}", tradeNo, resp.getCode(), resp.getSubMsg());
            }
            return resp.isSuccess();
        } catch (Exception e) {
            log.warn("支付宝退款异常 tradeNo={}: {}", tradeNo, e.getMessage());
            return false;
        }
    }

    /** 关单：订单超时取消时调用，避免“订单已取消但支付宝还能付”。 */
    public boolean close(String outTradeNo) {
        try {
            AlipayTradeCloseRequest request = new AlipayTradeCloseRequest();
            AlipayTradeCloseModel model = new AlipayTradeCloseModel();
            model.setOutTradeNo(outTradeNo);
            request.setBizModel(model);
            AlipayTradeCloseResponse resp = client().execute(request);
            return resp.isSuccess();
        } catch (Exception e) {
            log.warn("支付宝关单失败 outTradeNo={}: {}", outTradeNo, e.getMessage());
            return false;
        }
    }
}
