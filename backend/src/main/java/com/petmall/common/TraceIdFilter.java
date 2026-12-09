package com.petmall.common;

import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.servlet.*;
import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.UUID;

/**
 * 全链路 traceId：每个 HTTP 请求生成/透传一个 8 位 ID 写入 MDC，
 * logback pattern 用 %X{traceId} 输出，一次请求的所有日志可串起来排查。
 *
 * <p>用 Filter 而非 Interceptor：Filter 在 DispatcherServlet 之前执行，
 * 能覆盖 /error 转发、被排除的公开接口、异步通知等所有请求。
 * 前端传 X-Trace-Id 时透传（方便跨服务/前端联调），否则生成新的。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter implements Filter {
    public static final String TRACE_ID = "traceId";
    public static final String HEADER = "X-Trace-Id";

    @Override
    public void doFilter(ServletRequest req, ServletResponse resp, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) req;
        String traceId = request.getHeader(HEADER);
        if (traceId == null || traceId.isEmpty() || traceId.length() > 32) {
            traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        }
        MDC.put(TRACE_ID, traceId);
        try {
            chain.doFilter(req, resp);
        } finally {
            MDC.remove(TRACE_ID);   // 线程池复用必须清理，否则下个请求串日志
        }
    }
}
