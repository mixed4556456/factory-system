package com.factory.system.auth;

import com.factory.system.common.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/** 认证端点（R01）。登录/登出/me；响应不返回口令哈希等敏感字段。 */
@RestController
@RequestMapping("/api/v1/auth")
@Validated
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {
    }

    public record MeResponse(UUID userId, String username, String role) {
    }

    @PostMapping("/login")
    public Map<String, Object> login(@Validated @RequestBody LoginRequest body, HttpServletRequest request) {
        Actor actor = authService.login(body.username(), body.password(), request);
        return Map.of("user", new MeResponse(actor.userId(), actor.username(), actor.role()));
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest request) {
        authService.logout(request);
        return Map.of("ok", true);
    }

    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest request) {
        var session = request.getSession(false);
        var actor = session == null ? null : session.getAttribute(AuthService.SESSION_ACTOR);
        if (actor == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "未登录或会话已过期");
        }
        var a = (Actor) actor;
        return Map.of("user", new MeResponse(a.userId(), a.username(), a.role()));
    }
}
