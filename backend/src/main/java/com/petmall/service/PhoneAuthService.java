package com.petmall.service;

import java.util.Map;

/** 手机号验证码登录/注册（docs/phone-auth-v1.md）。 */
public interface PhoneAuthService {
    /** 发送验证码，返回错误提示（null 表示成功）。 */
    String sendCode(String phone, String scene);

    /** 手机号验证码登录（不存在则自动注册），返回 {token, user} 或抛业务异常信息。 */
    Map<String, Object> loginWithCode(String phone, String code);

    /** 手机号注册（已存在则失败）。 */
    Map<String, Object> registerWithCode(String phone, String code, String password);

    /** 手机号重置密码。 */
    String resetPasswordWithCode(String phone, String code, String newPassword);
}
