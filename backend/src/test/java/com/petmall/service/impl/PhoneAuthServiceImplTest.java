package com.petmall.service.impl;

import com.petmall.common.JwtUtil;
import com.petmall.entity.User;
import com.petmall.mapper.UserMapper;
import com.petmall.service.AuthService;
import com.petmall.service.SmsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 手机号登录/注册单测（docs/account/phone-auth-v1.md）。 */
class PhoneAuthServiceImplTest {

    private RedissonClient redisson;
    private SmsService smsService;
    private UserMapper userMapper;
    private JwtUtil jwtUtil;
    private AuthService authService;
    private PhoneAuthServiceImpl service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        redisson = mock(RedissonClient.class);
        smsService = mock(SmsService.class);
        userMapper = mock(UserMapper.class);
        jwtUtil = mock(JwtUtil.class);
        authService = mock(AuthService.class);

        service = new PhoneAuthServiceImpl();
        ReflectionTestUtils.setField(service, "redisson", redisson);
        ReflectionTestUtils.setField(service, "smsService", smsService);
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(service, "authService", authService);
        ReflectionTestUtils.setField(service, "codeTtlMinutes", 5);
        ReflectionTestUtils.setField(service, "sendIntervalSeconds", 60);
        ReflectionTestUtils.setField(service, "maxVerifyFails", 5);

        // 按 key 前缀返回不同 mock
        Mockito.when(redisson.getBucket(startsWith("petmall:auth:sms:code:")))
                .thenAnswer(inv -> codeBucket);
        Mockito.when(redisson.getBucket(startsWith("petmall:auth:sms:sent:")))
                .thenAnswer(inv -> sentBucket);
        Mockito.when(redisson.getAtomicLong(startsWith("petmall:auth:sms:fails:")))
                .thenAnswer(inv -> failsCounter);
    }

    private RBucket<String> codeBucket = mock(RBucket.class);
    private RBucket<String> sentBucket = mock(RBucket.class);
    private RAtomicLong failsCounter = mock(RAtomicLong.class);

    @Test
    void sendCode_invalidPhoneRejected() {
        assertEquals("手机号格式错误", service.sendCode("123", "login"));
        assertEquals("手机号格式错误", service.sendCode("23800138000", "login"));
        verifyNoInteractions(smsService);
    }

    @Test
    void sendCode_unknownSceneRejected() {
        assertEquals("验证码场景不支持", service.sendCode("13800138000", "hack"));
        verifyNoInteractions(smsService);
    }

    @Test
    void sendCode_successful() {
        when(sentBucket.isExists()).thenReturn(false);
        assertNull(service.sendCode("13800138000", "login"));
        verify(smsService).sendCode(eq("13800138000"), matches("\\d{6}"), eq("login"));
        verify(sentBucket).set(eq("1"), eq(60L), any());
        verify(codeBucket).set(matches("\\d{6}"), eq(5L), any());
    }

    @Test
    void sendCode_tooFrequent() {
        when(sentBucket.isExists()).thenReturn(true);
        assertEquals("发送太频繁，请 60 秒后再试", service.sendCode("13800138000", "login"));
        verifyNoInteractions(smsService);
    }

    @Test
    void login_wrongCodeCountsFailure() {
        when(codeBucket.get()).thenReturn("123456");
        when(failsCounter.incrementAndGet()).thenReturn(1L);
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service.loginWithCode("13800138000", "999999"));
        assertEquals("验证码错误", ex.getMessage());
        verify(userMapper, never()).selectByPhone(anyString());
    }

    @Test
    void login_correctCodeAutoRegisters() {
        when(codeBucket.get()).thenReturn("123456");
        User u = new User();
        u.setId(88L); u.setUsername("pet_auto"); u.setRole(0); u.setStatus(1);
        when(userMapper.selectByPhone("13800138000")).thenReturn(null);
        when(userMapper.insert(any(User.class))).thenAnswer(inv -> { 
            User arg = inv.getArgument(0); arg.setId(88L); return 1; 
        });
        when(jwtUtil.generateToken(anyLong(), anyString(), anyInt())).thenReturn("jwt-token");

        // selectByPhone 第一次 null（未注册），create 后再查也应返回新用户
        when(userMapper.selectByPhone("13800138000")).thenReturn(null, u);

        java.util.Map<String, Object> r = service.loginWithCode("13800138000", "123456");
        assertEquals("jwt-token", r.get("token"));
        verify(codeBucket).delete();               // 防重放
        // 自动注册必须带非空密码（DB 的 password NOT NULL）
        org.mockito.ArgumentCaptor<User> cap = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(cap.capture());
        assertNotNull(cap.getValue().getPassword(), "自动注册不能留空密码，否则 DB 报 Column 'password' cannot be null");
        assertEquals("13800138000", cap.getValue().getPhone());
    }

    @Test
    void login_codeReplayRejected() {
        when(codeBucket.get()).thenReturn(null);
        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service.loginWithCode("13800138000", "123456"));
        assertEquals("验证码已过期，请重新获取", ex.getMessage());
    }

    @Test
    void login_bannedUserRejected() {
        when(codeBucket.get()).thenReturn("123456");
        User banned = new User();
        banned.setId(5L); banned.setUsername("banned"); banned.setRole(0); banned.setStatus(0);
        when(userMapper.selectByPhone("13800138000")).thenReturn(banned);

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service.loginWithCode("13800138000", "123456"));
        assertEquals("账号已被禁用", ex.getMessage());
        verify(codeBucket).delete(); // 即使失败也删 code，防重放
    }
}
