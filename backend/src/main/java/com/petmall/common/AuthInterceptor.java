package com.petmall.common;

import com.alibaba.fastjson.JSON;
import com.petmall.service.AuthService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils; // 引入StringUtils
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.PrintWriter;

@Component
public class AuthInterceptor implements HandlerInterceptor {
    @Autowired
    private JwtUtil jwtUtil;
    @Autowired
    private AuthService authService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 1. 从请求头获取Token
        String token = request.getHeader("Authorization");
        
        // 2. 处理Bearer前缀
        if (StringUtils.hasText(token) && token.startsWith("Bearer ")) {
            token = token.substring(7);
        }

        // 3. 排除登录、注册等公开接口
        String uri = request.getRequestURI();
        if (uri.contains("/login") || uri.contains("/register") || uri.contains("/public")) {
            return true;
        }

        // 4. 校验Token是否存在且有效
        // 如果Token为空或已过期，则拦截
        if (!StringUtils.hasText(token) || jwtUtil.isTokenExpired(token)) {
            response.setContentType("application/json;charset=UTF-8");
            PrintWriter out = response.getWriter();
            out.write(JSON.toJSONString(Result.error(401, "未登录或token已过期")));
            out.flush();
            return false;
        }

        // 5. 将用户信息存入request，供后续Controller使用
        Long userId = jwtUtil.getUserIdFromToken(token);
        Integer role = jwtUtil.getRoleFromToken(token);

        // 6. 版本号校验：登出/改密/封禁后 INCR 版本号，旧 token 立即失效。
        //    Redis 故障时 getVersion 返回 -1 → 跳过校验放行：
        //    不能拿假值 1 比对，否则 ver=2 的正常用户会被误踢下线。
        long currentVer = authService.getVersion(userId);
        if (currentVer >= 0 && jwtUtil.getVersionFromToken(token) != currentVer) {
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(JSON.toJSONString(Result.error(401, "登录状态已失效，请重新登录")));
            response.getWriter().flush();
            return false;
        }

        request.setAttribute("userId", userId);
        request.setAttribute("role", role);
        
        return true;
    }
}