package com.petmall.service;

/** 短信验证码发送抽象：有阿里云凭据走真实发送，否则打日志（演示用）。 */
public interface SmsService {
    /**
     * @param phone 已校验的手机号
     * @param code  6 位验证码
     * @param scene login / register / reset
     */
    void sendCode(String phone, String code, String scene);
}
