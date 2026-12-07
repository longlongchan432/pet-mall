package com.petmall.service.impl;

import com.aliyuncs.DefaultAcsClient;
import com.aliyuncs.IAcsClient;
import com.aliyuncs.dysmsapi.model.v20170525.SendSmsRequest;
import com.aliyuncs.dysmsapi.model.v20170525.SendSmsResponse;
import com.aliyuncs.profile.DefaultProfile;
import com.petmall.common.PhoneUtil;
import com.petmall.service.SmsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.Map;

/**
 * 短信发送：优先阿里云 SMS，无凭据时降级打印日志。
 *
 * <p>个人实名账号无法申请短信签名（平台合规限制），所以本地/演示环境走 Log 实现。
 * 代码里保留了完整的阿里云 SDK 调用，配置好 AccessKey + 签名 + 模板即可启用真实发送，无需改代码。
 */
@Service
public class SmsServiceImpl implements SmsService {
    private static final Logger log = LoggerFactory.getLogger(SmsServiceImpl.class);

    @Value("${aliyun.sms.access-key-id:}")
    private String accessKeyId;
    @Value("${aliyun.sms.access-key-secret:}")
    private String accessKeySecret;
    @Value("${aliyun.sms.sign-name:宠旅驿站}")
    private String signName;
    @Value("${aliyun.sms.template-code:SMS_20785639}")
    private String templateCode;

    private static final Map<String, String> SCENE_NAME = new HashMap<String, String>() {{
        put("login", "登录");
        put("register", "注册");
        put("reset", "重置密码");
    }};

    @Override
    public void sendCode(String phone, String code, String scene) {
        String sceneName = SCENE_NAME.getOrDefault(scene, "验证");
        if (!StringUtils.hasText(accessKeyId) || !StringUtils.hasText(accessKeySecret)) {
            // 降级：演示时从后端控制台拿验证码，链路其余部分与真实发送完全一致
            log.info("【短信验证码】{} {}验证码={}，5分钟内有效（未配置阿里云凭据，Log 降级）",
                    PhoneUtil.mask(phone), sceneName, code);
            return;
        }
        try {
            DefaultProfile profile = DefaultProfile.getProfile("cn-hangzhou", accessKeyId, accessKeySecret);
            IAcsClient client = new DefaultAcsClient(profile);
            SendSmsRequest request = new SendSmsRequest();
            request.setPhoneNumbers(phone);
            request.setSignName(signName);
            request.setTemplateCode(templateCode);
            request.setTemplateParam("{\"code\":\"" + code + "\"}");
            SendSmsResponse response = client.getAcsResponse(request);
            if ("OK".equals(response.getCode())) {
                log.info("短信发送成功 phone={} scene={}", PhoneUtil.mask(phone), scene);
            } else {
                log.warn("短信发送失败 phone={} code={} message={}",
                        PhoneUtil.mask(phone), response.getCode(), response.getMessage());
            }
        } catch (Exception e) {
            log.error("短信发送异常 phone={}: {}", PhoneUtil.mask(phone), e.getMessage());
        }
    }
}
