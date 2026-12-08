package com.factory.system.audit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R23 审计集成测试（H2 隔离）。复刻 A30 口径：
 * 关键写操作统一落审计（requestId/主体/资源/结果，响应头 X-Request-Id 与错误体 requestId 一致）；
 * 审计查询仅 ADMIN；无任何改删入口（PATCH/DELETE 路由不存在）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuditIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void ensureUsers() {
        String hash = new BCryptPasswordEncoder().encode("Admin@2026!");
        jdbc.update("INSERT INTO admin_user (id, username, password_hash, role, active, created_at) "
                        + "SELECT ?, 'prod-t-audit', ?, 'PRODUCTION', TRUE, ? WHERE NOT EXISTS "
                        + "(SELECT 1 FROM admin_user WHERE username = 'prod-t-audit')",
                UUID.randomUUID(), hash, OffsetDateTime.now());
    }

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession();
    }

    private int auditCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_log", Integer.class);
    }

    // ---------- R23（A30） ----------

    @Test
    void writeOperationsAreAuditedWithMatchingRequestId() throws Exception {
        MockHttpSession adm = login("admin");
        int before = auditCount(); // 登录本身也是 POST 写操作，快照取在登录之后
        // 一次成功写操作（建单）
        MvcResult ok = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":3,\"unitPrice\":\"10.00\",\"dueDate\":\"2027-06-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String headerId = ok.getResponse().getHeader("X-Request-Id");
        assertTrue(headerId != null && !headerId.isBlank(), "应返回 X-Request-Id 响应头");
        // 一次失败写操作（数量 0 → 400），错误体 requestId 与响应头一致
        MvcResult bad = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":0,\"unitPrice\":\"10.00\",\"dueDate\":\"2027-06-01\"}"))
                .andExpect(status().isBadRequest())
                .andReturn();
        String bodyId = com.jayway.jsonpath.JsonPath.read(
                bad.getResponse().getContentAsString(), "$.requestId");
        String badHeaderId = bad.getResponse().getHeader("X-Request-Id");
        assertEquals(badHeaderId, bodyId, "错误体 requestId 应与 X-Request-Id 一致");

        // 两条审计：一成功一失败；主体/资源/结果正确
        assertEquals(before + 2, auditCount());
        var latest = jdbc.queryForMap(
                "SELECT actor_username, actor_role, method, path, status_code, result, request_id "
                        + "FROM audit_log ORDER BY at DESC, id DESC LIMIT 1");
        assertEquals("admin", latest.get("actor_username"));
        assertEquals("ADMIN", latest.get("actor_role"));
        assertEquals("POST", latest.get("method"));
        assertEquals("/api/v1/orders", latest.get("path"));
        assertEquals(400, (int) latest.get("status_code"));
        assertEquals("ERROR", latest.get("result"));
        assertEquals(badHeaderId, String.valueOf(latest.get("request_id")).toLowerCase(),
                "审计 requestId 应与响应头一致");
    }

    @Test
    void auditQueryIsAdminOnlyAndReadOnly() throws Exception {
        // 写一条以便查询
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk());
        // ADMIN 可查
        mockMvc.perform(get("/api/v1/audit-logs").session(login("admin")))
                .andExpect(status().isOk());
        // 普通角色 403
        mockMvc.perform(get("/api/v1/audit-logs").session(login("prod-t-audit")))
                .andExpect(status().isForbidden());
        // 未登录 401
        mockMvc.perform(get("/api/v1/audit-logs"))
                .andExpect(status().isUnauthorized());
        // 改删入口不存在：DELETE 落到 404/405（无路由），审计不可改删
        MvcResult del = mockMvc.perform(
                        delete("/api/v1/audit-logs/" + UUID.randomUUID()).session(login("admin")))
                .andReturn();
        assertTrue(del.getResponse().getStatus() == 404 || del.getResponse().getStatus() == 405,
                "不应存在审计删除路由");
    }
}
