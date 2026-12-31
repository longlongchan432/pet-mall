package com.petmall.service;

import java.util.Map;

/** 手机号验证码登录/注册（docs/account/phone-auth-v1.md）。 */
public interface PhoneAuthService {
    /** 发送验证码，返回错误提示（null 表示成功）。 */
    String sendCode(String phone, String scene);

    /** 手机号验证码登录（不存在则自动注册），返回 {token, user} 或抛业务异常信息。 */
    Map<String, Object> loginWithCode(String phone, String code);

    /** 手机号注册（已存在则失败）。 */
    Map<String, Object> registerWithCode(String phone, String code, String password);

    /** 手机号重置密码。 */
    String resetPasswordWithCode(String phone, String code, String newPassword);

    /** 商家验证码登录：只放行 role=1 的账号（docs/account/merchant-phone-auth-v1.md）。 */
    Map<String, Object> merchantLoginWithCode(String phone, String code);

    /** 商家手机号注册：手机号未被占用 + merchant-register 场景验证码 → role=1。 */
    Map<String, Object> merchantRegisterWithCode(String phone, String code, String password);
}
