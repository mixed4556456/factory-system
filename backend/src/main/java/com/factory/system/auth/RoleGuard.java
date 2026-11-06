package com.factory.system.auth;

import com.factory.system.common.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;

/** 服务端角色守卫：从会话读取主体并校验角色（R01/R08：角色只认服务端会话）。 */
public final class RoleGuard {

    private RoleGuard() {
    }

    public static Actor require(HttpServletRequest request) {
        var session = request.getSession(false);
        var actor = session == null ? null : session.getAttribute(AuthService.SESSION_ACTOR);
        if (actor == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "未登录或会话已过期");
        }
        return (Actor) actor;
    }

    public static Actor requireRole(HttpServletRequest request, String... roles) {
        Actor actor = require(request);
        for (String r : roles) {
            if (r.equals(actor.role())) {
                return actor;
            }
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "当前角色无权执行该操作");
    }
}
