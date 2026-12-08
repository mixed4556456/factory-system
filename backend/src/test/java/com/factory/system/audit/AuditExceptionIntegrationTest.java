package com.factory.system.audit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R23 审计 + R22 异常上报集成测试（H2 隔离）。
 * R23（A30）：关键写操作落审计（requestId/主体/资源/结果），错误也记录，审计只读且无改删入口；
 * R22（A29）：现场员工可上报本部门资源的异常（不改业务数量），跨部门 403，ADMIN 无员工档案 400。
 * 种子来自 V8（prod_a=DEPT-A、prod_b=DEPT-B，各带员工档案）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuditExceptionIntegrationTest {

    private static final UUID DEPT_A = UUID.fromString("55555555-5555-5555-5555-555555555501");
    private static final UUID DEPT_B = UUID.fromString("55555555-5555-5555-5555-555555555502");
    private static final UUID EMP_A = UUID.fromString("66666666-6666-6666-6666-666666666601");
    private static final UUID ADMIN_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    // ---------- 会话 ----------

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession();
    }

    // ---------- R23 审计 ----------

    @Test
    void auditRecordsSuccessfulWriteWithActorAndRequestId() throws Exception {
        MockHttpSession adm = login("admin");
        MvcResult created = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":3,\"unitPrice\":\"10.00\",\"dueDate\":\"2027-06-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String requestId = created.getResponse().getHeader("X-Request-Id");
        assertNotNull(requestId, "写操作响应必须携带 X-Request-Id");

        MvcResult list = mockMvc.perform(get("/api/v1/audit-logs").session(adm))
                .andExpect(status().isOk())
                .andReturn();
        String body = list.getResponse().getContentAsString();
        List<Map<String, Object>> logs = com.jayway.jsonpath.JsonPath.read(body, "$.logs[*]");
        Map<String, Object> hit = logs.stream()
                .filter(l -> "/api/v1/orders".equals(l.get("path")) && "POST".equals(l.get("method")))
                .findFirst().orElseThrow(() -> new AssertionError("建单写操作未落审计"));
        assertEquals("admin", hit.get("actorUsername"));
        assertEquals("ADMIN", hit.get("actorRole"));
        assertEquals("SUCCESS", hit.get("result"));
        assertEquals(requestId, String.valueOf(hit.get("requestId")));
        assertNotNull(hit.get("at"));
    }

    @Test
    void auditRecordsFailedWriteAsError() throws Exception {
        MockHttpSession adm = login("admin");
        MvcResult failed = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":-1}"))
                .andReturn();
        int status = failed.getResponse().getStatus();
        assertTrue(status >= 400, "非法建单应失败");
        String requestId = failed.getResponse().getHeader("X-Request-Id");
        assertNotNull(requestId, "错误响应同样携带 X-Request-Id");

        MvcResult list = mockMvc.perform(get("/api/v1/audit-logs?path=/api/v1/orders").session(adm))
                .andExpect(status().isOk())
                .andReturn();
        String body = list.getResponse().getContentAsString();
        List<Map<String, Object>> logs = com.jayway.jsonpath.JsonPath.read(body, "$.logs[*]");
        boolean errorLogged = logs.stream().anyMatch(l ->
                "ERROR".equals(l.get("result"))
                        && requestId.equals(String.valueOf(l.get("requestId")))
                        && Integer.valueOf(status).equals(((Number) l.get("statusCode")).intValue()));
        assertTrue(errorLogged, "失败写操作必须以 ERROR 落审计且复用同一 requestId");
    }

    @Test
    void auditListIsAdminOnly() throws Exception {
        MockHttpSession pro = login("prod_a");
        assertEquals(403, mockMvc.perform(get("/api/v1/audit-logs").session(pro))
                .andReturn().getResponse().getStatus());
        assertEquals(401, mockMvc.perform(get("/api/v1/audit-logs"))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void auditHasNoMutationEndpoint() throws Exception {
        MockHttpSession adm = login("admin");
        assertNotEquals(200, mockMvc.perform(
                patch("/api/v1/audit-logs/" + UUID.randomUUID()).session(adm)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"result\":\"SUCCESS\"}"))
                .andReturn().getResponse().getStatus());
        assertNotEquals(200, mockMvc.perform(
                delete("/api/v1/audit-logs/" + UUID.randomUUID()).session(adm))
                .andReturn().getResponse().getStatus());
    }

    // ---------- R22 异常上报 ----------

    /** 直接落一条 DEPT-A 的生产任务（R22 只引用资源，不需要完整下单链路）。 */
    private UUID seedTask(UUID dept, UUID emp) {
        UUID taskId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        jdbc.update("INSERT INTO orders (id, order_no, customer_id, part_id, quantity, unit_price, "
                        + "due_date, status, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                orderId, "SO-AUD-" + orderId.toString().substring(0, 8),
                UUID.fromString("22222222-2222-2222-2222-222222222222"),
                UUID.fromString("33333333-3333-3333-3333-333333333301"),
                10, java.math.BigDecimal.ZERO, LocalDate.now().plusDays(7),
                "IN_PRODUCTION", ADMIN_ID, OffsetDateTime.now());
        jdbc.update("INSERT INTO production_task (id, task_no, order_id, part_id, process, department_id, "
                        + "employee_id, quantity, unit_price, price_visible, due_date, status, created_by, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                taskId, "PT-AUD-" + taskId.toString().substring(0, 8),
                orderId, UUID.fromString("33333333-3333-3333-3333-333333333301"),
                "装配", dept, emp, 10, java.math.BigDecimal.ZERO, false,
                LocalDate.now().plusDays(7), "PENDING_FEEDBACK", ADMIN_ID, OffsetDateTime.now());
        return taskId;
    }

    @Test
    void employeeReportsOwnDepartmentResource() throws Exception {
        MockHttpSession pro = login("prod_a");
        UUID taskId = seedTask(DEPT_A, EMP_A);
        MvcResult created = mockMvc.perform(post("/api/v1/exceptions").session(pro)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceType\":\"PRODUCTION_TASK\",\"resourceId\":\"" + taskId
                                + "\",\"description\":\"设备异响，装配暂停\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String body = created.getResponse().getContentAsString();
        assertEquals("OPEN", com.jayway.jsonpath.JsonPath.read(body, "$.exceptionReport.status"));
        assertEquals("PRODUCTION_TASK", com.jayway.jsonpath.JsonPath.read(body, "$.exceptionReport.resourceType"));
        assertEquals("prod_a", com.jayway.jsonpath.JsonPath.read(body, "$.exceptionReport.reportedByUs\u0065rname"));
        assertNotNull(com.jayway.jsonpath.JsonPath.read(body, "$.exceptionReport.departmentName"));

        // 现场列表可见本部门；数量口径：异常记录不携带业务数量
        MvcResult list = mockMvc.perform(get("/api/v1/exceptions").session(pro))
                .andExpect(status().isOk())
                .andReturn();
        List<Map<String, Object>> reports = com.jayway.jsonpath.JsonPath.read(
                list.getResponse().getContentAsString(), "$.exceptionReports[*]");
        assertTrue(reports.stream().anyMatch(r -> taskId.equals(UUID.fromString(
                String.valueOf(r.get("resourceId"))))), "上报后本人可见");
        assertFalse(reports.isEmpty());
    }

    @Test
    void crossDepartmentResourceForbidden() throws Exception {
        MockHttpSession proB = login("prod_b");
        UUID taskId = seedTask(DEPT_A, EMP_A);
        MvcResult result = mockMvc.perform(post("/api/v1/exceptions").session(proB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceType\":\"PRODUCTION_TASK\",\"resourceId\":\"" + taskId
                                + "\",\"description\":\"跨部门尝试\"}"))
                .andReturn();
        assertEquals(403, result.getResponse().getStatus());
    }

    @Test
    void adminWithoutEmployeeProfileRejected() throws Exception {
        MockHttpSession adm = login("admin");
        UUID taskId = seedTask(DEPT_A, EMP_A);
        MvcResult result = mockMvc.perform(post("/api/v1/exceptions").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceType\":\"PRODUCTION_TASK\",\"resourceId\":\"" + taskId
                                + "\",\"description\":\"管理员无员工档案\"}"))
                .andReturn();
        assertEquals(400, result.getResponse().getStatus());
    }

    @Test
    void unsupportedResourceTypeRejected() throws Exception {
        MockHttpSession pro = login("prod_a");
        MvcResult result = mockMvc.perform(post("/api/v1/exceptions").session(pro)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceType\":\"PART\",\"resourceId\":\""
                                + UUID.randomUUID() + "\",\"description\":\"不支持的类型\"}"))
                .andReturn();
        assertEquals(400, result.getResponse().getStatus());
    }

    @Test
    void listScopeAdminSeesAllEmployeeSeesOwnDepartment() throws Exception {
        MockHttpSession adm = login("admin");
        UUID taskA = seedTask(DEPT_A, EMP_A);
        MockHttpSession pro = login("prod_a");
        mockMvc.perform(post("/api/v1/exceptions").session(pro)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resourceType\":\"PRODUCTION_TASK\",\"resourceId\":\"" + taskA
                                + "\",\"description\":\"部门范围验证\"}"))
                .andExpect(status().isOk());

        MvcResult adminList = mockMvc.perform(get("/api/v1/exceptions").session(adm))
                .andExpect(status().isOk())
                .andReturn();
        List<Map<String, Object>> all = com.jayway.jsonpath.JsonPath.read(
                adminList.getResponse().getContentAsString(), "$.exceptionReports[*]");
        assertTrue(all.stream().anyMatch(r -> taskA.equals(UUID.fromString(
                String.valueOf(r.get("resourceId"))))), "ADMIN 可见全部部门");

        // prod_b 只能看 DEPT-B，看不到 DEPT-A 的上报
        MockHttpSession proB = login("prod_b");
        MvcResult bList = mockMvc.perform(get("/api/v1/exceptions").session(proB))
                .andExpect(status().isOk())
                .andReturn();
        List<Map<String, Object>> own = com.jayway.jsonpath.JsonPath.read(
                bList.getResponse().getContentAsString(), "$.exceptionReports[*]");
        assertTrue(own.stream().noneMatch(r -> taskA.equals(UUID.fromString(
                String.valueOf(r.get("resourceId"))))), "跨部门列表不可见");
    }
}
