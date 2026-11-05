package com.factory.system.auth;

import com.factory.system.common.web.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 登录与会话逻辑（R01）。
 *
 * 安全要点：
 * - 无效凭证（用户不存在/停用/口令错误）返回完全相同的错误码与文案，不泄露账号存在性；
 * - 用户不存在与口令校验的耗时差异用一次恒定时间哈希校验抹平（对不存在账号也执行一次 dummy 校验）；
 * - 登录成功后重建会话（先失效旧会话），防会话固定攻击；
 * - 角色只存服务端会话，前端不自报。
 */
@Service
public class AuthService {

    /** 会话属性名。SessionAuthFilter 依据它判断已认证。 */
    public static final String SESSION_ACTOR = "actor";

    private final AdminUserRepository repository;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    /** 用于对不存在账号执行等耗时校验的固定 dummy 哈希。 */
    private static final String DUMMY_HASH = "$2b$10$7EqJtq98hPqEX7fNZaFWoOhi5B0X8hZ9nJdYcF9l9CkQh5p1k5G5O";

    public AuthService(AdminUserRepository repository) {
        this.repository = repository;
    }

    public Actor login(String username, String password, jakarta.servlet.http.HttpServletRequest request) {
        var user = repository.findByUsername(username);
        boolean matches;
        String role;
        UUID id;

        if (user.isEmpty() || !user.get().isActive()) {
            encoder.matches(password, DUMMY_HASH); // 恒定时间对齐
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "用户名或密码错误");
        } else {
            var u = user.get();
            matches = encoder.matches(password, u.getPasswordHash());
            role = u.getRole();
            id = u.getId();
        }

        if (!matches) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "用户名或密码错误");
        }

        // 会话固定防护：废弃旧会话，建立新会话后写入主体
        var oldSession = request.getSession(false);
        if (oldSession != null) {
            oldSession.invalidate();
        }
        var session = request.getSession(true);
        Actor actor = new Actor(id, username, role);
        session.setAttribute(SESSION_ACTOR, actor);
        return actor;
    }

    public void logout(jakarta.servlet.http.HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }
}
