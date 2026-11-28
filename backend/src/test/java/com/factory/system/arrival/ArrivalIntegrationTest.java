package com.factory.system.arrival;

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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R05 到货 + R25 幂等集成测试（H2 隔离）。复刻 A07 口径：
 * 物流以键 K 登记到货 → 同键重试原记录 ID 不变、累计不变 → 生产角色拒绝 → 非法数量拒绝。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ArrivalIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    // ---------- 用户与会话 ----------

    private void ensureUser(String username, String role) {
        String hash = new BCryptPasswordEncoder().encode("Admin@2026!");
        jdbc.update("INSERT INTO admin_user (id, username, password_hash, role, active, created_at) "
                        + "SELECT ?, ?, ?, ?, TRUE, ? WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = ?)",
                UUID.randomUUID(), username, hash, role, OffsetDateTime.now(), username);
    }

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession();
    }

    private MockHttpSession adminSession() throws Exception {
        return login("admin");
    }

    // ---------- 业务前置：建订单 + 建采购单（采购 100 件） ----------

    private String createPurchase(MockHttpSession session, int purchaseQuantity) throws Exception {
        MvcResult orderResult = mockMvc.perform(post("/api/v1/orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":" + purchaseQuantity + ",\"unitPrice\":\"100.00\","
                                + "\"dueDate\":\"2027-05-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String orderId = com.jayway.jsonpath.JsonPath.read(
                orderResult.getResponse().getContentAsString(), "$.order.id");

        MvcResult purchaseResult = mockMvc.perform(post("/api/v1/purchase-orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":" + purchaseQuantity + ",\"unitPrice\":\"50.00\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(
                purchaseResult.getResponse().getContentAsString(), "$.purchase.id");
    }

    private MvcResult registerArrival(MockHttpSession session, String purchaseId,
                                      int quantity, String key) throws Exception {
        return mockMvc.perform(post("/api/v1/arrivals").session(session)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purchaseOrderId\":\"" + purchaseId + "\",\"quantity\":" + quantity + "}"))
                .andReturn();
    }

    // ---------- 用例（A07 复刻） ----------

    @Test
    void logisticsRegistersArrivalWithIdempotentRetry() throws Exception {
        ensureUser("logistics-t", "LOGISTICS");
        MockHttpSession log = login("logistics-t");
        String purchaseId = createPurchase(adminSession(), 100);

        // 1. LOG 以键 K 登记 100 件 → 累计 100，采购单推进 ARRIVED
        MvcResult first = registerArrival(log, purchaseId, 100, "key-K-001");
        org.junit.jupiter.api.Assertions.assertEquals(200, first.getResponse().getStatus());
        String firstId = com.jayway.jsonpath.JsonPath.read(
                first.getResponse().getContentAsString(), "$.arrival.id");
        org.junit.jupiter.api.Assertions.assertEquals(100,
                (int) com.jayway.jsonpath.JsonPath.read(
                        first.getResponse().getContentAsString(), "$.arrival.arrivalAccumulated"));
        org.junit.jupiter.api.Assertions.assertEquals("ARRIVED",
                com.jayway.jsonpath.JsonPath.read(
                        first.getResponse().getContentAsString(), "$.arrival.purchaseStatus"));

        // 2. K 同体重试两次：原记录 ID 不变、累计仍 100、replayed=true
        for (int i = 0; i < 2; i++) {
            MvcResult retry = registerArrival(log, purchaseId, 100, "key-K-001");
            org.junit.jupiter.api.Assertions.assertEquals(200, retry.getResponse().getStatus());
            String retryId = com.jayway.jsonpath.JsonPath.read(
                    retry.getResponse().getContentAsString(), "$.arrival.id");
            org.junit.jupiter.api.Assertions.assertEquals(firstId, retryId, "重试必须复用原到货记录");
            org.junit.jupiter.api.Assertions.assertEquals(100,
                    (int) com.jayway.jsonpath.JsonPath.read(
                            retry.getResponse().getContentAsString(), "$.arrival.arrivalAccumulated"),
                    "重试不得重复计累计");
            org.junit.jupiter.api.Assertions.assertEquals(true,
                    com.jayway.jsonpath.JsonPath.read(
                            retry.getResponse().getContentAsString(), "$.arrival.replayed"));
        }
    }

    @Test
    void sameKeyDifferentBodyReturns409() throws Exception {
        ensureUser("logistics-c", "LOGISTICS");
        MockHttpSession log = login("logistics-c");
        String purchaseId = createPurchase(adminSession(), 100);

        MvcResult first = registerArrival(log, purchaseId, 30, "key-K-002");
        org.junit.jupiter.api.Assertions.assertTrue(first.getResponse().getStatus() >= 200);
        // 同键异体（数量不同）→ 409 IDEMPOTENCY_CONFLICT，不能重放旧成功
        MvcResult conflict = registerArrival(log, purchaseId, 40, "key-K-002");
        org.junit.jupiter.api.Assertions.assertEquals(409, conflict.getResponse().getStatus());
        org.junit.jupiter.api.Assertions.assertEquals("IDEMPOTENCY_CONFLICT",
                com.jayway.jsonpath.JsonPath.read(
                        conflict.getResponse().getContentAsString(), "$.error.code"));
    }

    @Test
    void productionRoleForbidden() throws Exception {
        ensureUser("pro-a", "PRODUCTION");
        MockHttpSession pro = login("pro-a");
        String purchaseId = createPurchase(adminSession(), 100);
        // PRO-A 登记 → 403（A07：无权登记）
        mockMvc.perform(post("/api/v1/arrivals").session(pro)
                        .header("Idempotency-Key", "key-pro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purchaseOrderId\":\"" + purchaseId + "\",\"quantity\":100}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidQuantityRejected() throws Exception {
        ensureUser("logistics-q", "LOGISTICS");
        MockHttpSession log = login("logistics-q");
        String purchaseId = createPurchase(adminSession(), 100);
        // 数量 0 / -1 → 400（A07）
        MvcResult q0 = registerArrival(log, purchaseId, 0, "key-q0");
        MvcResult q1 = registerArrival(log, purchaseId, -1, "key-q1");
        org.junit.jupiter.api.Assertions.assertTrue(q0.getResponse().getStatus() >= 400);
        org.junit.jupiter.api.Assertions.assertTrue(q1.getResponse().getStatus() >= 400);
        // 非法请求不得产生到货记录、采购单不得推进
        MvcResult list = mockMvc.perform(get("/api/v1/arrivals").session(log)
                        .param("purchaseOrderId", purchaseId))
                .andExpect(status().isOk())
                .andReturn();
        org.junit.jupiter.api.Assertions.assertEquals(0,
                (int) (Integer) com.jayway.jsonpath.JsonPath.read(
                        list.getResponse().getContentAsString(), "$.arrivals.length()"));
    }

    @Test
    void missingIdempotencyKeyRejected() throws Exception {
        ensureUser("logistics-m", "LOGISTICS");
        MockHttpSession log = login("logistics-m");
        String purchaseId = createPurchase(adminSession(), 100);
        mockMvc.perform(post("/api/v1/arrivals").session(log)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purchaseOrderId\":\"" + purchaseId + "\",\"quantity\":10}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cumulativeArrivalExceedsPurchaseRejected() throws Exception {
        ensureUser("logistics-x", "LOGISTICS");
        MockHttpSession log = login("logistics-x");
        String purchaseId = createPurchase(adminSession(), 100);
        MvcResult partial = registerArrival(log, purchaseId, 60, "key-x1");
        org.junit.jupiter.api.Assertions.assertTrue(partial.getResponse().getStatus() >= 200);
        // 再到 50 → 累计 110 > 100 → 400（R05 累计受控）
        MvcResult over = registerArrival(log, purchaseId, 50, "key-x2");
        org.junit.jupiter.api.Assertions.assertEquals(400, over.getResponse().getStatus());
        org.junit.jupiter.api.Assertions.assertEquals("QUANTITY_EXCEEDS_PURCHASE",
                com.jayway.jsonpath.JsonPath.read(
                        over.getResponse().getContentAsString(), "$.error.code"));
        // 主状态不回退：仍为 PENDING_ARRIVAL（部分到货）
        MvcResult detail = mockMvc.perform(get("/api/v1/purchase-orders/" + purchaseId).session(adminSession()))
                .andExpect(status().isOk())
                .andReturn();
        org.junit.jupiter.api.Assertions.assertEquals("PENDING_ARRIVAL",
                com.jayway.jsonpath.JsonPath.read(
                        detail.getResponse().getContentAsString(), "$.purchase.status"));
    }

    @Test
    void arrivalListRequiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/arrivals"))
                .andExpect(status().isUnauthorized());
    }
}
