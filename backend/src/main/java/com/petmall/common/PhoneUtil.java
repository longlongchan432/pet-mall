package com.petmall.common;

import java.util.regex.Pattern;

/** 手机号校验（参考黑马点评 RegexUtils）。 */
public final class PhoneUtil {
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");

    private PhoneUtil() {}

    public static boolean isValid(String phone) {
        return phone != null && PHONE.matcher(phone).matches();
    }

    /** 脱敏显示：138****8000。 */
    public static String mask(String phone) {
        if (!isValid(phone)) return phone;
        return phone.substring(0, 3) + "****" + phone.substring(7);
    }
}
