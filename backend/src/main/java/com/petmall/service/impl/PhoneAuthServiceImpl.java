package com.petmall.service.impl;

import com.petmall.common.JwtUtil;
import com.petmall.common.PhoneUtil;
import com.petmall.entity.User;
import com.petmall.mapper.UserMapper;
import com.petmall.service.AuthService;
import com.petmall.service.PhoneAuthService;
import com.petmall.service.SmsService;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 手机号验证码登录/注册。流程参考黑马点评 UserServiceImpl，
 * 但会话管理用我们自己的 JWT + 版本号（不照搬它的 Redis token）。
 */
@Service
public class PhoneAuthServiceImpl implements PhoneAuthService {
    private static final Logger log = LoggerFactory.getLogger(PhoneAuthServiceImpl.class);

    private static final String PREFIX = "petmall:auth:sms:";
    private static final String CODE = PREFIX + "code:";
    private static final String SENT = PREFIX + "sent:";
    private static final String FAILS = PREFIX + "fails:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private static final java.util.Set<String> SCENES =
            new java.util.HashSet<>(Arrays.asList("login", "register", "reset", "merchant-register"));

    @Autowired private RedissonClient redisson;
    @Autowired private SmsService smsService;
    @Autowired private UserMapper userMapper;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private AuthService authService;

    @Value("${auth.sms.code-ttl-minutes:5}") private int codeTtlMinutes;
    @Value("${auth.sms.send-interval-seconds:60}") private int sendIntervalSeconds;
    @Value("${auth.sms.max-verify-fails:5}") private int maxVerifyFails;

    @Override
    public String sendCode(String phone, String scene) {
        if (!PhoneUtil.isValid(phone)) return "手机号格式错误";
        if (!SCENES.contains(scene)) return "验证码场景不支持";
        try {
            RBucket<String> sent = redisson.getBucket(SENT + phone);
            if (sent.isExists()) return "发送太频繁，请 60 秒后再试";

            String code = String.format("%06d", RANDOM.nextInt(1000000));
            redisson.getBucket(CODE + phone + ":" + scene).set(code, codeTtlMinutes, TimeUnit.MINUTES);
            redisson.getAtomicLong(FAILS + phone + ":" + scene).delete();
            sent.set("1", sendIntervalSeconds, TimeUnit.SECONDS);

            smsService.sendCode(phone, code, scene);  // 有凭据发真短信，否则打日志
            return null;
        } catch (Exception e) {
            log.warn("验证码发送失败 phone={}: {}", PhoneUtil.mask(phone), e.getMessage());
            return "验证码发送失败，请稍后重试";
        }
    }

    @Override
    public Map<String, Object> loginWithCode(String phone, String code) {
        User user = verifyAndGetUser(phone, code, "login", true);  // 未注册手机号自动注册
        return issue(user);
    }

    @Override
    public Map<String, Object> registerWithCode(String phone, String code, String password) {
        return registerWithRole(phone, code, password, "register", 0);
    }

    @Override
    public Map<String, Object> merchantLoginWithCode(String phone, String code) {
        User user = verifyAndGetUser(phone, code, "login", false);  // 商家账号必须已存在
        if (user.getRole() == null || user.getRole() != 1) {
            throw new RuntimeException("该手机号不是商家账号");
        }
        return issue(user);
    }

    @Override
    public Map<String, Object> merchantRegisterWithCode(String phone, String code, String password) {
        // 一个手机号一个账号：不管原来是什么角色都拒绝
        return registerWithRole(phone, code, password, "merchant-register", 1);
    }

    /** 通用注册：手机号唯一 + 指定场景验证码 + 指定角色（docs/account/merchant-phone-auth-v1.md §1）。 */
    private Map<String, Object> registerWithRole(String phone, String code, String password,
                                                  String scene, int role) {
        User existing = userMapper.selectByPhone(phone);
        if (existing != null) throw new RuntimeException("手机号已注册");
        if (password == null || password.trim().length() < 6) throw new RuntimeException("密码至少 6 位");

        verifyCodeOnly(phone, code, scene);  // 场景隔离：用户码不能注册商家
        User user = createUser(phone, role);
        user.setPassword(DigestUtils.md5DigestAsHex(password.getBytes()));
        userMapper.updatePassword(user.getId(), user.getPassword());
        return issue(user);
    }

    @Override
    public String resetPasswordWithCode(String phone, String code, String newPassword) {
        if (newPassword == null || newPassword.trim().length() < 6) return "密码至少 6 位";
        try {
            verifyCodeOnly(phone, code, "reset");
            User user = userMapper.selectByPhone(phone);
            if (user == null) return "手机号未注册";
            if (userMapper.updatePassword(user.getId(),
                    DigestUtils.md5DigestAsHex(newPassword.getBytes())) > 0) {
                authService.bumpVersion(user.getId());  // 改密后旧 token 失效
                return null;
            }
            return "密码重置失败";
        } catch (RuntimeException e) {
            return e.getMessage();
        }
    }

    // ── 内部方法 ────────────────────────────────────────────────

    /** 验证码校验 + 取用户（不存在则自动注册）；register 场景不允许自动注册。 */
    private User verifyAndGetUser(String phone, String code, String scene, boolean allowCreate) {
        verifyCodeOnly(phone, code, scene);
        User user = userMapper.selectByPhone(phone);
        if (user == null) {
            if (!allowCreate) throw new RuntimeException("手机号未注册");
            user = createUser(phone, 0);
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new RuntimeException("账号已被禁用");
        }
        return user;
    }

    /** 只校验验证码，成功即删 key 防重放；失败计数 5 次删 code。 */
    private void verifyCodeOnly(String phone, String code, String scene) {
        if (!PhoneUtil.isValid(phone)) throw new RuntimeException("手机号格式错误");
        RBucket<String> bucket = redisson.getBucket(CODE + phone + ":" + scene);
        String cached = bucket.get();
        if (cached == null) throw new RuntimeException("验证码已过期，请重新获取");
        if (!cached.equals(code)) {
            RAtomicLong fails = redisson.getAtomicLong(FAILS + phone + ":" + scene);
            long n = fails.incrementAndGet();
            fails.expire(codeTtlMinutes, TimeUnit.MINUTES);
            if (n >= maxVerifyFails) {
                bucket.delete();
                fails.delete();
                throw new RuntimeException("验证码错误次数过多，请重新获取");
            }
            throw new RuntimeException("验证码错误");
        }
        bucket.delete();  // 防重放
        redisson.getAtomicLong(FAILS + phone + ":" + scene).delete();
    }

    /** 手机号自动注册：随机用户名 + 随机初始密码（DB 的 password NOT NULL）+ 默认角色/状态。 */
    private User createUser(String phone, int role) {
        User user = new User();
        user.setPhone(phone);
        user.setUsername("pet_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
        // 手机号用户没有设置密码，但 user.password 是 NOT NULL——给个随机值；
        // 该用户走验证码登录，密码无实际用途，后续可通过重置密码设置。
        user.setPassword(DigestUtils.md5DigestAsHex(
                UUID.randomUUID().toString().getBytes()));
        user.setRole(role);
        user.setStatus(1);
        user.setCreateTime(new Date());
        userMapper.insert(user);
        return user;
    }

    /** 签发 JWT + 组装返回（与用户名登录结构一致）。 */
    private Map<String, Object> issue(User user) {
        String token = jwtUtil.generateToken(user.getId(), user.getUsername(), user.getRole());
        Map<String, Object> data = new HashMap<>();
        data.put("token", token);
        data.put("user", user);
        return data;
    }
}
