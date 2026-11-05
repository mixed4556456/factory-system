package com.factory.system.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 认证集成测试（R01）：H2 内存库隔离运行，V1/V2 迁移真实执行（种子管理员 admin）。
 * 关键断言：无效凭证不泄露账号存在性（错误码/文案一致）；会话由服务端持有。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private static String loginJson(String username, String password) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
    }

    private MvcResult login(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(username, password)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value(username))
                .andReturn();
    }

    private org.springframework.mock.web.MockHttpSession sessionOf(MvcResult result) {
        // MockMvc 不通过 JSESSIONID Cookie 关联会话；直接取登录请求上创建的会话对象
        return (org.springframework.mock.web.MockHttpSession) result.getRequest().getSession(false);
    }

    @Test
    void loginSuccessReturnsActorAndRole() throws Exception {
        login("admin", "Admin@2026!");
    }

    @Test
    void wrongPasswordReturnsUniformError() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("admin", "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.error.message").value("用户名或密码错误"));
    }

    @Test
    void unknownUserReturnsSameErrorAsWrongPassword() throws Exception {
        // 与 wrongPasswordReturnsUniformError 完全一致的响应（不泄露账号存在性）
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("no-such-user", "whatever")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.error.message").value("用户名或密码错误"));
    }

    @Test
    void meWithoutSessionIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
    }

    @Test
    void meWithSessionReturnsActor() throws Exception {
        MvcResult loginResult = login("admin", "Admin@2026!");
        mockMvc.perform(get("/api/v1/auth/me").session(sessionOf(loginResult)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.username").value("admin"))
                .andExpect(jsonPath("$.user.role").value("ADMIN"));
    }

    @Test
    void logoutRevokesSession() throws Exception {
        MvcResult loginResult = login("admin", "Admin@2026!");
        var session = sessionOf(loginResult); // 登出前保存引用
        mockMvc.perform(post("/api/v1/auth/logout").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));
        // 旧会话必须已失效
        mockMvc.perform(get("/api/v1/auth/me").session(session))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedUnknownEndpointRequiresSession() throws Exception {
        // 过滤器覆盖任意 /api/v1/** 路径（含尚不存在的业务端点）
        mockMvc.perform(get("/api/v1/some-future-endpoint"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHENTICATED"));
    }
}
