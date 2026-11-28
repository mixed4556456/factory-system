package com.factory.system.production;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R07 生产下发与反馈 + R08 单价开关集成测试（H2 隔离）。
 * 复刻 A10（管理员下发、本部门反馈、超量拒绝）与 A02（跨部门 403、单价服务端裁剪）口径。
 * 演示部门/员工/生产账号由 V8 迁移种子提供（DEPT-A=5555..01，DEPT-B=5555..02）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProductionIntegrationTest {

    private static final UUID DEPT_A = UUID.fromString("55555555-5555-5555-5555-555555555501");
    private static final UUID DEPT_B = UUID.fromString("55555555-5555-5555-5555-555555555502");
    private static final UUID EMP_A = UUID.fromString("66666666-6666-6666-6666-666666666601");
    private static final UUID EMP_B = UUID.fromString("66666666-6666-6666-6666-666666666602");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.junit.jupiter.api.BeforeEach
    void ensureUsers() {
        String hash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                .encode("Admin@2026!");
        jdbc.update("INSERT INTO admin_user (id, username, password_hash, role, active, created_at) "
                        + "SELECT ?, ?, ?, ?, TRUE, NOW() WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = ?)",
                UUID.randomUUID(), "log-t-prod", hash, "LOGISTICS", "log-t-prod");
    }

    // ---------- 会话 ----------

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession();
    }

    private MockHttpSession admin() throws Exception {
        return login("admin");
    }

    // ---------- 前置：建单 → 采购 → 全量到货（订单 ARRIVED） ----------

    private String createArrivedOrder(int quantity) throws Exception {
        MockHttpSession adm = admin();
        MvcResult orderResult = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":" + quantity + ",\"unitPrice\":\"100.00\","
                                + "\"dueDate\":\"2027-06-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String orderId = com.jayway.jsonpath.JsonPath.read(
                orderResult.getResponse().getContentAsString(), "$.order.id");

        MvcResult purchaseResult = mockMvc.perform(post("/api/v1/purchase-orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":" + quantity + ",\"unitPrice\":\"50.00\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String purchaseId = com.jayway.jsonpath.JsonPath.read(
                purchaseResult.getResponse().getContentAsString(), "$.purchase.id");

        MockHttpSession log = login("log-t-prod");
        mockMvc.perform(post("/api/v1/arrivals").session(log)
                        .header("Idempotency-Key", "arr-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purchaseOrderId\":\"" + purchaseId + "\",\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk());
        return orderId;
    }

    private String dispatch(MockHttpSession adm, String orderId, UUID deptId, UUID empId,
                            int quantity, String unitPrice, boolean priceVisible) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/production-tasks").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"process\":\"注塑\","
                                + "\"departmentId\":\"" + deptId + "\",\"employeeId\":\"" + empId + "\","
                                + "\"quantity\":" + quantity + ",\"unitPrice\":\"" + unitPrice + "\","
                                + "\"dueDate\":\"2027-07-01\",\"priceVisible\":" + priceVisible + "}"))
                .andReturn();
        return result.getResponse().getContentAsString();
    }

    private String dispatchForNewOrder(UUID deptId, UUID empId, int quantity,
                                       String unitPrice, boolean priceVisible) throws Exception {
        String orderId = createArrivedOrder(quantity);
        return dispatch(admin(), orderId, deptId, empId, quantity, unitPrice, priceVisible);
    }

    // ---------- A10：管理员下发 ----------

    @Test
    void adminDispatchesTaskAndOrderMovesToInProduction() throws Exception {
        String orderId = createArrivedOrder(100);
        String body = dispatch(admin(), orderId, DEPT_A, EMP_A, 100, "12.50", false);
        assertEquals(200, com.jayway.jsonpath.JsonPath.read(body, "$.task") == null ? 500 : 200);
        assertEquals("PT-", ((String) com.jayway.jsonpath.JsonPath.read(body, "$.task.taskNo")).substring(0, 3));
        assertEquals("PENDING_FEEDBACK",
                com.jayway.jsonpath.JsonPath.read(body, "$.task.status"));
        // 详情可读、订单状态已推进（ARRIVED → IN_PRODUCTION）
        String taskId = com.jayway.jsonpath.JsonPath.read(body, "$.task.id");
        MvcResult orderDetail = mockMvc.perform(get("/api/v1/orders/" + orderId).session(admin()))
                .andExpect(status().isOk()).andReturn();
        assertEquals("IN_PRODUCTION", com.jayway.jsonpath.JsonPath.read(
                orderDetail.getResponse().getContentAsString(), "$.order.status"));
    }

    @Test
    void duplicateTaskPerOrderRejected() throws Exception {
        String orderId = createArrivedOrder(50);
        assertEquals(200, com.jayway.jsonpath.JsonPath.read(
                dispatch(admin(), orderId, DEPT_A, EMP_A, 50, "10.00", false) , "$.task") != null ? 200 : 500);
        MvcResult again = mockMvc.perform(post("/api/v1/production-tasks").session(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"process\":\"注塑\","
                                + "\"departmentId\":\"" + DEPT_A + "\",\"employeeId\":\"" + EMP_A + "\","
                                + "\"quantity\":50,\"unitPrice\":\"10.00\",\"dueDate\":\"2027-07-01\"}"))
                .andReturn();
        assertEquals(409, again.getResponse().getStatus());
        assertEquals("PRODUCTION_TASK_EXISTS", com.jayway.jsonpath.JsonPath.read(
                again.getResponse().getContentAsString(), "$.error.code"));
    }

    @Test
    void dispatchRequiresFullArrival() throws Exception {
        // 只建单 + 采购，未到货 → 400 ORDER_NOT_ARRIVED（A10 前提）
        MockHttpSession adm = admin();
        MvcResult orderResult = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":80,\"unitPrice\":\"100.00\",\"dueDate\":\"2027-06-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String orderId = com.jayway.jsonpath.JsonPath.read(
                orderResult.getResponse().getContentAsString(), "$.order.id");
        mockMvc.perform(post("/api/v1/purchase-orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":80,\"unitPrice\":\"50.00\"}"))
                .andExpect(status().isOk());
        MvcResult result = mockMvc.perform(post("/api/v1/production-tasks").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"process\":\"注塑\","
                                + "\"departmentId\":\"" + DEPT_A + "\",\"employeeId\":\"" + EMP_A + "\","
                                + "\"quantity\":80,\"unitPrice\":\"10.00\",\"dueDate\":\"2027-07-01\"}"))
                .andReturn();
        assertEquals(400, result.getResponse().getStatus());
        assertEquals("ORDER_NOT_ARRIVED", com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.error.code"));
    }

    @Test
    void employeeDepartmentMismatchRejected() throws Exception {
        // EMP_B 属于 DEPT-B，目标部门 DEPT-A → 400（R07：员工属于目标部门且有效）
        String orderId = createArrivedOrder(60);
        MvcResult result = mockMvc.perform(post("/api/v1/production-tasks").session(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"process\":\"注塑\","
                                + "\"departmentId\":\"" + DEPT_A + "\",\"employeeId\":\"" + EMP_B + "\","
                                + "\"quantity\":60,\"unitPrice\":\"10.00\",\"dueDate\":\"2027-07-01\"}"))
                .andReturn();
        assertEquals(400, result.getResponse().getStatus());
        assertEquals("EMPLOYEE_DEPARTMENT_MISMATCH", com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.error.code"));
    }

    // ---------- A10：本部门反馈、累计受限 ----------

    @Test
    void prodAFeedbackReachesFullThenClosed() throws Exception {
        String body = dispatchForNewOrder(DEPT_A, EMP_A, 100, "12.50", false);
        String taskId = com.jayway.jsonpath.JsonPath.read(body, "$.task.id");

        MockHttpSession proA = login("prod_a");
        MvcResult fb = mockMvc.perform(post("/api/v1/production-tasks/" + taskId + "/feedback").session(proA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":100}"))
                .andReturn();
        assertEquals(200, fb.getResponse().getStatus());
        assertEquals(100, (int) com.jayway.jsonpath.JsonPath.read(
                fb.getResponse().getContentAsString(), "$.feedback.feedbackAccumulated"));
        assertEquals("FEEDBACK_DONE", com.jayway.jsonpath.JsonPath.read(
                fb.getResponse().getContentAsString(), "$.feedback.taskStatus"));

        // 任务已完成 → 再提交 409（A10：再提交直接拒）
        MvcResult again = mockMvc.perform(post("/api/v1/production-tasks/" + taskId + "/feedback").session(proA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andReturn();
        assertEquals(409, again.getResponse().getStatus());
        assertEquals("TASK_ALREADY_COMPLETED", com.jayway.jsonpath.JsonPath.read(
                again.getResponse().getContentAsString(), "$.error.code"));
        // 累计不变
        MvcResult detail = mockMvc.perform(get("/api/v1/production-tasks/" + taskId).session(admin()))
                .andExpect(status().isOk()).andReturn();
        assertEquals(100, (int) com.jayway.jsonpath.JsonPath.read(
                detail.getResponse().getContentAsString(), "$.task.feedbackAccumulated"));
    }

    @Test
    void cumulativeFeedbackExceedsTaskRejected() throws Exception {
        String body = dispatchForNewOrder(DEPT_A, EMP_A, 100, "12.50", false);
        String taskId = com.jayway.jsonpath.JsonPath.read(body, "$.task.id");
        MockHttpSession proA = login("prod_a");
        mockMvc.perform(post("/api/v1/production-tasks/" + taskId + "/feedback").session(proA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":60}"))
                .andExpect(status().isOk());
        // 累计 60 + 50 = 110 > 100 → 409（state-and-quantity：生产反馈超量 409）
        MvcResult over = mockMvc.perform(post("/api/v1/production-tasks/" + taskId + "/feedback").session(proA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":50}"))
                .andReturn();
        assertEquals(409, over.getResponse().getStatus());
        assertEquals("QUANTITY_EXCEEDS_TASK", com.jayway.jsonpath.JsonPath.read(
                over.getResponse().getContentAsString(), "$.error.code"));
        // 数量 0 → 400
        MvcResult zero = mockMvc.perform(post("/api/v1/production-tasks/" + taskId + "/feedback").session(proA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":0}"))
                .andReturn();
        assertTrue(zero.getResponse().getStatus() >= 400);
    }

    // ---------- A02：跨部门与价格权限 ----------

    @Test
    void proBCannotFeedbackOtherDepartmentTask() throws Exception {
        String body = dispatchForNewOrder(DEPT_A, EMP_A, 100, "12.50", false);
        String taskId = com.jayway.jsonpath.JsonPath.read(body, "$.task.id");
        MockHttpSession proB = login("prod_b");
        MvcResult fb = mockMvc.perform(post("/api/v1/production-tasks/" + taskId + "/feedback").session(proB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":10}"))
                .andReturn();
        assertEquals(403, fb.getResponse().getStatus());
        // PRO-B 列表看不到 A 部门任务、详情 403
        MvcResult list = mockMvc.perform(get("/api/v1/production-tasks").session(proB))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, (int) (Integer) com.jayway.jsonpath.JsonPath.read(
                list.getResponse().getContentAsString(), "$.tasks.length()"));
        mockMvc.perform(get("/api/v1/production-tasks/" + taskId).session(proB))
                .andExpect(status().isForbidden());
    }

    @Test
    void priceVisibilityServerSideTrimming() throws Exception {
        // 开关关闭：PRO-A 读任务无单价（A02 步骤 3）；LOG/QC 等任何情况无单价
        String body = dispatchForNewOrder(DEPT_A, EMP_A, 100, "12.50", false);
        String taskId = com.jayway.jsonpath.JsonPath.read(body, "$.task.id");
        MvcResult proView = mockMvc.perform(get("/api/v1/production-tasks/" + taskId).session(login("prod_a")))
                .andExpect(status().isOk()).andReturn();
        assertEquals(true, com.jayway.jsonpath.JsonPath.read(
                proView.getResponse().getContentAsString(), "$.task.unitPrice") == null);

        MvcResult logView = mockMvc.perform(get("/api/v1/production-tasks/" + taskId).session(login("log-t-prod")))
                .andExpect(status().isOk()).andReturn();
        assertEquals(true, com.jayway.jsonpath.JsonPath.read(
                logView.getResponse().getContentAsString(), "$.task.unitPrice") == null);

        // ADM 开启开关 → PRO-A 只出现获准工艺价
        mockMvc.perform(post("/api/v1/production-tasks/" + taskId + "/price-visibility").session(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visible\":true}"))
                .andExpect(status().isOk());
        MvcResult proAfter = mockMvc.perform(get("/api/v1/production-tasks/" + taskId).session(login("prod_a")))
                .andExpect(status().isOk()).andReturn();
        assertEquals(12.5, ((Number) com.jayway.jsonpath.JsonPath.read(
                proAfter.getResponse().getContentAsString(), "$.task.unitPrice")).doubleValue(), 1e-9);
        // LOG 仍然无单价（A02 步骤 2：嵌套对象无采购价/生产成本）
        MvcResult logAfter = mockMvc.perform(get("/api/v1/production-tasks/" + taskId).session(login("log-t-prod")))
                .andExpect(status().isOk()).andReturn();
        assertEquals(true, com.jayway.jsonpath.JsonPath.read(
                logAfter.getResponse().getContentAsString(), "$.task.unitPrice") == null);
        // 非管理员不能改开关
        MvcResult toggleByPro = mockMvc.perform(
                        post("/api/v1/production-tasks/" + taskId + "/price-visibility").session(login("prod_a"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"visible\":false}"))
                .andReturn();
        assertEquals(403, toggleByPro.getResponse().getStatus());
    }

    @Test
    void feedbackRequiresProductionRole() throws Exception {
        String body = dispatchForNewOrder(DEPT_A, EMP_A, 100, "12.50", false);
        String taskId = com.jayway.jsonpath.JsonPath.read(body, "$.task.id");
        // LOGISTICS 反馈 → 403（A10：任务由本部门反馈）
        mockMvc.perform(post("/api/v1/production-tasks/" + taskId + "/feedback").session(login("log-t-prod"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":10}"))
                .andExpect(status().isForbidden());
        // ADM 下发任务：非 ADMIN 403
        mockMvc.perform(post("/api/v1/production-tasks").session(login("prod_a"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + UUID.randomUUID() + "\",\"process\":\"注塑\","
                                + "\"departmentId\":\"" + DEPT_A + "\",\"employeeId\":\"" + EMP_A + "\","
                                + "\"quantity\":10,\"unitPrice\":\"1.00\",\"dueDate\":\"2027-07-01\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void listRequiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/production-tasks"))
                .andExpect(status().isUnauthorized());
    }
}
