package com.petmall.pay;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/** 银联网关单测：验签串拼接规则（不连银联，纯算法）。 */
class UnionpayGatewayTest {

    @Test
    void joinForSign_excludesSignatureAndSortsKeys() throws Exception {
        UnionpayGateway gw = new UnionpayGateway();
        Map<String, String> m = new TreeMap<>();
        m.put("txnAmt", "1");
        m.put("version", "5.1.0");
        m.put("signature", "xxx");
        m.put("empty", "");
        Method join = UnionpayGateway.class.getDeclaredMethod("joinForSign", Map.class);
        join.setAccessible(true);
        String result = (String) join.invoke(gw, m);
        assertEquals("txnAmt=1&version=5.1.0", result,
                "应按key升序、排除signature和空值");
    }

    @Test
    void sha256HexBytes_isDeterministicAndLowercase() throws Exception {
        UnionpayGateway gw = new UnionpayGateway();
        Method sha = UnionpayGateway.class.getDeclaredMethod("sha256HexBytes", String.class);
        sha.setAccessible(true);
        byte[] a = (byte[]) sha.invoke(gw, "a=1&b=2");
        byte[] b = (byte[]) sha.invoke(gw, "a=1&b=2");
        assertArrayEquals(a, b, "同一输入摘要应一致");
        String hex = new String(a, java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(64, hex.length(), "SHA-256 摘要转16进制应为64字符");
        assertTrue(hex.matches("[0-9a-f]+"), "应为小写十六进制");
    }

    @Test
    void amountConversion_yuanToCent() {
        // 订单金额 12.34 元 → 银联 txnAmt 1234 分
        String cent = new BigDecimal("12.34").multiply(new BigDecimal("100"))
                .setScale(0).toPlainString();
        assertEquals("1234", cent);
        // 通知回来 1234 分 → 12.34 元
        BigDecimal yuan = new BigDecimal("1234").divide(new BigDecimal("100"));
        assertEquals(0, yuan.compareTo(new BigDecimal("12.34")));
    }
}
