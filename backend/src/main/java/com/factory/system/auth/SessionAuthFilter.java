package com.factory.system.auth;

import com.factory.system.common.web.ApiException;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;

/**
 * 会话认证过滤器（R01/R08）。
 *
 * 覆盖 /api/v1/**，放行公开端点；其余必须持有有效会话主体，否则统一 401。
 * 权限判定只在服务端（不信任请求头/body 中的角色自报）。
 */
public class SessionAuthFilter implements Filter {

    private static final Set<String> PUBLIC_PATHS = Set.of(
            "/api/v1/health",
            "/api/v1/ready",
            "/api/v1/auth/login");

    @Override
    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest request = (HttpServletRequest) req;
        HttpServletResponse response = (HttpServletResponse) res;

        if (PUBLIC_PATHS.contains(request.getRequestURI())) {
            chain.doFilter(req, res);
            return;
        }

        var session = request.getSession(false);
        var actor = session == null ? null : session.getAttribute(AuthService.SESSION_ACTOR);
        if (actor == null) {
            String requestId = UUID.randomUUID().toString();
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(
                    "{\"requestId\":\"" + requestId
                            + "\",\"error\":{\"code\":\"UNAUTHENTICATED\",\"message\":\"未登录或会话已过期\"}}");
            return;
        }
        chain.doFilter(req, res);
    }
}
