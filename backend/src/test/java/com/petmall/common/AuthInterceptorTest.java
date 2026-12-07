package com.petmall.common;

import com.petmall.service.AuthService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 拦截器 token 版本号校验单测（含 Redis 宕机降级）。 */
class AuthInterceptorTest {

    private AuthInterceptor interceptor;
    private JwtUtil jwtUtil;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        interceptor = new AuthInterceptor();
        jwtUtil = mock(JwtUtil.class);
        authService = mock(AuthService.class);
        ReflectionTestUtils.setField(interceptor, "jwtUtil", jwtUtil);
        ReflectionTestUtils.setField(interceptor, "authService", authService);
    }

    private MockHttpServletRequest req(String token) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRequestURI("/user/info");
        if (token != null) r.addHeader("Authorization", "Bearer " + token);
        return r;
    }

    @Test
    void versionMatch_passes() throws Exception {
        when(jwtUtil.isTokenExpired("t")).thenReturn(false);
        when(jwtUtil.getUserIdFromToken("t")).thenReturn(1L);
        when(jwtUtil.getRoleFromToken("t")).thenReturn(0);
        when(jwtUtil.getVersionFromToken("t")).thenReturn(2L);
        when(authService.getVersion(1L)).thenReturn(2L);

        assertTrue(interceptor.preHandle(req("t"), new MockHttpServletResponse(), new Object()));
    }

    @Test
    void versionMismatch_rejects() throws Exception {
        when(jwtUtil.isTokenExpired("t")).thenReturn(false);
        when(jwtUtil.getUserIdFromToken("t")).thenReturn(1L);
        when(jwtUtil.getRoleFromToken("t")).thenReturn(0);
        when(jwtUtil.getVersionFromToken("t")).thenReturn(1L);  // 旧 token
        when(authService.getVersion(1L)).thenReturn(2L);        // 已登出/封禁

        assertFalse(interceptor.preHandle(req("t"), new MockHttpServletResponse(), new Object()));
    }

    @Test
    void redisDown_highVersionTokenNotKicked() throws Exception {
        // 回归测试：Redis 宕机时 getVersion 返回 -1，ver=2 的正常用户必须放行
        when(jwtUtil.isTokenExpired("t")).thenReturn(false);
        when(jwtUtil.getUserIdFromToken("t")).thenReturn(1L);
        when(jwtUtil.getRoleFromToken("t")).thenReturn(0);
        when(jwtUtil.getVersionFromToken("t")).thenReturn(2L);
        when(authService.getVersion(1L)).thenReturn(-1L);       // Redis 故障哨兵值

        assertTrue(interceptor.preHandle(req("t"), new MockHttpServletResponse(), new Object()),
                "Redis 宕机时不能把 ver=2 的正常用户踢下线");
        verify(jwtUtil, never()).getVersionFromToken(anyString()); // 短路：不必再读 token 版本
    }

    @Test
    void publicEndpoints_passWithoutToken() throws Exception {
        MockHttpServletRequest r = req(null);
        r.setRequestURI("/api/user/login");
        assertTrue(interceptor.preHandle(r, new MockHttpServletResponse(), new Object()));
    }
}
