package com.factory.system.qc;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R09 质检集成测试（H2 隔离）。复刻 A12 口径：
 * QC 录入 ≠ 放行（未 PASS 前不可供给包装）；ADM PASS 后放行量 100、重复 PASS 不再增加；
 * 检验量与合格/不合格不等、未下发检验、超可检量均拒绝。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QcIntegrationTest {

    private static final UUID DEPT_A = UUID.fromString("55555555-5555-5555-5555-555555555501");
    private static final UUID EMP_A = UUID.fromString("66666666-6666-6666-6666-666666666601");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void ensureUsers() {
        String hash = new BCryptPasswordEncoder().encode("Admin@2026!");
        String[] names = {"qc-t", "pack-t", "log-t-qc"};
        for (String name : names) {
            String role = name.startsWith("qc") ? "QC" : (name.startsWith("pack") ? "PACKING" : "LOGISTICS");
            jdbc.update("INSERT INTO admin_user (id, username, password_hash, role, active, created_at) "
                            + "SELECT ?, ?, ?, ?, TRUE, ? WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = ?)",
                    UUID.randomUUID(), name, hash, role, OffsetDateTime.now(), name);
        }
    }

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

    /** 前置：建单 → 采购 → 全量到货 → 下发生产 → PRO-A 反馈满（任务 FEEDBACK_DONE）。 */
    private String createCompletedTask(int quantity) throws Exception {
        MockHttpSession adm = admin();
        MvcResult orderResult = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":" + quantity + ",\"unitPrice\":\"100.00\",\"dueDate\":\"2027-06-01\"}"))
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
        mockMvc.perform(post("/api/v1/arrivals").session(login("log-t-qc"))
                        .header("Idempotency-Key", "arr-qc-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purchaseOrderId\":\"" + purchaseId + "\",\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk());
        MvcResult taskResult = mockMvc.perform(post("/api/v1/production-tasks").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"process\":\"注塑\","
                                + "\"departmentId\":\"" + DEPT_A + "\",\"employeeId\":\"" + EMP_A + "\","
                                + "\"quantity\":" + quantity + ",\"unitPrice\":\"12.50\",\"dueDate\":\"2027-07-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String taskId = com.jayway.jsonpath.JsonPath.read(
                taskResult.getResponse().getContentAsString(), "$.task.id");
        mockMvc.perform(post("/api/v1/production-tasks/" + taskId + "/feedback").session(login("prod_a"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk());
        return taskId;
    }

    private String dispatchQc(String taskId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/qc-records").session(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"" + taskId + "\"}"))
                .andReturn();
        return result.getResponse().getContentAsString();
    }

    // ---------- 下发质检 ----------

    @Test
    void adminDispatchesQcAndOrderMovesToPendingQc() throws Exception {
        String taskId = createCompletedTask(100);
        String body = dispatchQc(taskId);
        assertEquals("PENDING_RECORD",
                com.jayway.jsonpath.JsonPath.read(body, "$.qcRecord.status"));
        String qcId = com.jayway.jsonpath.JsonPath.read(body, "$.qcRecord.id");
        // 重复下发 409（M 一次质检）
        MvcResult again = mockMvc.perform(post("/api/v1/qc-records").session(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"" + taskId + "\"}"))
                .andReturn();
        assertEquals(409, again.getResponse().getStatus());
        assertEquals("QC_ALREADY_DISPATCHED", com.jayway.jsonpath.JsonPath.read(
                again.getResponse().getContentAsString(), "$.error.code"));
        // 订单推进 PENDING_QC
        String orderId = com.jayway.jsonpath.JsonPath.read(body, "$.qcRecord.orderId");
        MvcResult orderDetail = mockMvc.perform(get("/api/v1/orders/" + orderId).session(admin()))
                .andExpect(status().isOk()).andReturn();
        assertEquals("PENDING_QC", com.jayway.jsonpath.JsonPath.read(
                orderDetail.getResponse().getContentAsString(), "$.order.status"));
    }

    @Test
    void dispatchBeforeFeedbackDoneRejected() throws Exception {
        // 建一个仅到货+下发生产的任务（未反馈满）→ 400 TASK_NOT_COMPLETED
        MockHttpSession adm = admin();
        MvcResult orderResult = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":40,\"unitPrice\":\"100.00\",\"dueDate\":\"2027-06-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String orderId = com.jayway.jsonpath.JsonPath.read(
                orderResult.getResponse().getContentAsString(), "$.order.id");
        MvcResult purchaseResult = mockMvc.perform(post("/api/v1/purchase-orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":40,\"unitPrice\":\"50.00\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String purchaseId = com.jayway.jsonpath.JsonPath.read(
                purchaseResult.getResponse().getContentAsString(), "$.purchase.id");
        mockMvc.perform(post("/api/v1/arrivals").session(login("log-t-qc"))
                        .header("Idempotency-Key", "arr-qc-p-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purchaseOrderId\":\"" + purchaseId + "\",\"quantity\":40}"))
                .andExpect(status().isOk());
        MvcResult taskResult = mockMvc.perform(post("/api/v1/production-tasks").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"process\":\"注塑\","
                                + "\"departmentId\":\"" + DEPT_A + "\",\"employeeId\":\"" + EMP_A + "\","
                                + "\"quantity\":40,\"unitPrice\":\"12.50\",\"dueDate\":\"2027-07-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String taskId = com.jayway.jsonpath.JsonPath.read(
                taskResult.getResponse().getContentAsString(), "$.task.id");
        MvcResult result = mockMvc.perform(post("/api/v1/qc-records").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"" + taskId + "\"}"))
                .andReturn();
        assertEquals(400, result.getResponse().getStatus());
        assertEquals("TASK_NOT_COMPLETED", com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.error.code"));
    }

    // ---------- 录入（QC，保存 ≠ 放行） ----------

    @Test
    void qcRecordsFullPassInspection() throws Exception {
        String taskId = createCompletedTask(100);
        String qcId = com.jayway.jsonpath.JsonPath.read(dispatchQc(taskId), "$.qcRecord.id");
        MvcResult rec = mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/inspection").session(login("qc-t"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":100,\"qualifiedQuantity\":100,\"unqualifiedQuantity\":0}"))
                .andReturn();
        assertEquals(200, rec.getResponse().getStatus());
        assertEquals("RECORDED", com.jayway.jsonpath.JsonPath.read(
                rec.getResponse().getContentAsString(), "$.qcRecord.status"));
        // 保存 ≠ 放行：放行量仍 0、决策 PENDING（A12 步骤 1：未决策前不可包装）
        assertEquals("PENDING", com.jayway.jsonpath.JsonPath.read(
                rec.getResponse().getContentAsString(), "$.qcRecord.decision"));
        assertEquals(0, (int) com.jayway.jsonpath.JsonPath.read(
                rec.getResponse().getContentAsString(), "$.qcRecord.releasedQuantity"));
        // 重复录入 → 409
        MvcResult again = mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/inspection").session(login("qc-t"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":100,\"qualifiedQuantity\":100,\"unqualifiedQuantity\":0}"))
                .andReturn();
        assertEquals(409, again.getResponse().getStatus());
    }

    @Test
    void inspectionGuards() throws Exception {
        String taskId = createCompletedTask(100);
        String qcId = com.jayway.jsonpath.JsonPath.read(dispatchQc(taskId), "$.qcRecord.id");
        // 恒等式不成立（100 ≠ 80+30）→ 400
        MvcResult mismatch = mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/inspection").session(login("qc-t"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":100,\"qualifiedQuantity\":80,\"unqualifiedQuantity\":30}"))
                .andReturn();
        assertEquals(400, mismatch.getResponse().getStatus());
        assertEquals("VALIDATION_FAILED", com.jayway.jsonpath.JsonPath.read(
                mismatch.getResponse().getContentAsString(), "$.error.code"));
        // 恒等式成立但不合格 > 0 → 400（M 仅全合格）
        MvcResult partial = mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/inspection").session(login("qc-t"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":100,\"qualifiedQuantity\":95,\"unqualifiedQuantity\":5}"))
                .andReturn();
        assertEquals(400, partial.getResponse().getStatus());
        assertEquals("QC_PARTIAL_NOT_SUPPORTED", com.jayway.jsonpath.JsonPath.read(
                partial.getResponse().getContentAsString(), "$.error.code"));
        // 超过可检量（有效产量 100）→ 400
        MvcResult over = mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/inspection").session(login("qc-t"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":150,\"qualifiedQuantity\":150,\"unqualifiedQuantity\":0}"))
                .andReturn();
        assertEquals(400, over.getResponse().getStatus());
        assertEquals("QUANTITY_EXCEEDS_TASK", com.jayway.jsonpath.JsonPath.read(
                over.getResponse().getContentAsString(), "$.error.code"));
        // 未录入前 ADM 决策 → 400 QC_NOT_RECORDED（录入与决策分离）
        MvcResult early = mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/decision").session(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"PASS\"}"))
                .andReturn();
        assertEquals(400, early.getResponse().getStatus());
        assertEquals("QC_NOT_RECORDED", com.jayway.jsonpath.JsonPath.read(
                early.getResponse().getContentAsString(), "$.error.code"));
        // PACK 无权录入 → 403（A12 步骤 1：未决策前 PACK 不可包装，更不可自检）
        mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/inspection").session(login("pack-t"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":100,\"qualifiedQuantity\":100,\"unqualifiedQuantity\":0}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void undispatchedInspectionRejected() throws Exception {
        // 任意不存在的质检 ID → 409 QC_NOT_DISPATCHED（A12：未下发检验拒绝）
        MvcResult result = mockMvc.perform(post("/api/v1/qc-records/" + UUID.randomUUID() + "/inspection")
                        .session(login("qc-t"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":10,\"qualifiedQuantity\":10,\"unqualifiedQuantity\":0}"))
                .andReturn();
        assertEquals(409, result.getResponse().getStatus());
        assertEquals("QC_NOT_DISPATCHED", com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.error.code"));
    }

    // ---------- PASS 决策（ADM，放行量 = 合格量） ----------

    @Test
    void adminPassReleasesAndNoDoubleRelease() throws Exception {
        String taskId = createCompletedTask(100);
        String qcId = com.jayway.jsonpath.JsonPath.read(dispatchQc(taskId), "$.qcRecord.id");
        mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/inspection").session(login("qc-t"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":100,\"qualifiedQuantity\":100,\"unqualifiedQuantity\":0}"))
                .andExpect(status().isOk());
        MvcResult pass = mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/decision").session(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"PASS\"}"))
                .andReturn();
        assertEquals(200, pass.getResponse().getStatus());
        assertEquals("PASSED", com.jayway.jsonpath.JsonPath.read(
                pass.getResponse().getContentAsString(), "$.qcRecord.status"));
        assertEquals(100, (int) com.jayway.jsonpath.JsonPath.read(
                pass.getResponse().getContentAsString(), "$.qcRecord.releasedQuantity"));
        // 重复 PASS → 409，放行量不增加（A12 步骤 2）
        MvcResult again = mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/decision").session(admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"PASS\"}"))
                .andReturn();
        assertEquals(409, again.getResponse().getStatus());
        assertEquals("QC_ALREADY_DECIDED", com.jayway.jsonpath.JsonPath.read(
                again.getResponse().getContentAsString(), "$.error.code"));
        assertEquals(100, (int) com.jayway.jsonpath.JsonPath.read(
                mockMvc.perform(get("/api/v1/qc-records/" + qcId).session(admin()))
                        .andReturn().getResponse().getContentAsString(), "$.qcRecord.releasedQuantity"));
        // QC 无权决策、非 QC 无权录入
        mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/decision").session(login("qc-t"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"PASS\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void listRequiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/qc-records"))
                .andExpect(status().isUnauthorized());
    }
}
