package com.petmall.config;

import com.petmall.common.AuthInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {
    @Autowired
    private AuthInterceptor authInterceptor;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns("/user/login", "/user/register", "/user/public/**",
                        "/user/sms/**", "/user/phone/**", "/user/merchant/phone/**",  // 手机号验证码登录/注册/重置：公开接口
                        "/product/public/**", "/category/public/**", "/file/upload",
                        "/review/product/**", "/review/summary/**",
                        // 秒杀活动列表：商品详情页要展示秒杀入口，未登录也能看（点抢购时再要求登录）
                        "/seckill/activities",
                        // 第三方异步通知由支付服务器调用，不携带我们的 JWT
                        "/pay/alipay/notify", "/pay/unionpay/notify",
                        // AI 服务写站内信用内部密钥鉴权（docs/trade/in-site-notification-v1.md §1.5），没有用户 JWT
                        "/notification/internal",
                        // 异常转发到 /error 时不该再走登录校验，否则真实错误会被盖成 401
                        "/error");
    }
}
