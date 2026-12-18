package com.factory.system.ship;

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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R10/R11 包装与发货集成测试（H2 隔离）。复刻 A14/A15 口径：
 * 包装不超过放行（未放行质检不增加可包装量）；发货不超过 min(可发货剩余, 应交剩余)；
 * 发货同键重试不重复累计；足量后订单 COMPLETED 且拒绝普通新增动作。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShipIntegrationTest {

    private static final UUID DEPT_A = UUID.fromString("55555555-5555-5555-5555-555555555501");
    private static final UUID EMP_A = UUID.fromString("66666666-6666-6666-6666-666666666601");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void ensureUsers() {
        String hash = new BCryptPasswordEncoder().encode("Admin@2026!");
        String[][] users = {{"pack-t-ship", "PACKING"}, {"log-t-ship", "LOGISTICS"}};
        for (String[] u : users) {
            jdbc.update("INSERT INTO admin_user (id, username, password_hash, role, active, created_at) "
                            + "SELECT ?, ?, ?, ?, TRUE, ? WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = ?)",
                    UUID.randomUUID(), u[0], hash, u[1], OffsetDateTime.now(), u[0]);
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

    /** 前置：建单 → 采购 → 全量到货 → 下发生产 → 反馈满 → 质检下发 → 全合格录入 → PASS（订单 QC_DONE）。 */
    private String createReleasedOrder(int quantity) throws Exception {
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
        mockMvc.perform(post("/api/v1/arrivals").session(login("log-t-ship"))
                        .header("Idempotency-Key", "arr-ship-" + UUID.randomUUID())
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
        MvcResult qcResult = mockMvc.perform(post("/api/v1/qc-records").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"" + taskId + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String qcId = com.jayway.jsonpath.JsonPath.read(qcResult.getResponse().getContentAsString(), "$.qcRecord.id");
        mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/inspection").session(login("qc_a"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":" + quantity + ",\"qualifiedQuantity\":" + quantity
                                + ",\"unqualifiedQuantity\":0}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/decision").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"PASS\"}"))
                .andExpect(status().isOk());
        return orderId;
    }

    private String logistics(String orderId) throws Exception {
        return mockMvc.perform(get("/api/v1/orders/" + orderId + "/logistics").session(admin()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    // ---------- R10 包装闸门（A14） ----------

    @Test
    void packagingGateBlocksOverRelease() throws Exception {
        String orderId = createReleasedOrder(100);
        // 未下发包装时 PACK 登记 → 403（A14：未下发包装则拒绝）
        MvcResult early = mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging").session(login("pack-t-ship"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":100}"))
                .andReturn();
        assertEquals(403, early.getResponse().getStatus());
        assertEquals("PACKAGING_NOT_DISPATCHED", com.jayway.jsonpath.JsonPath.read(
                early.getResponse().getContentAsString(), "$.error.code"));
        // ADMIN 无权下发包装（物流确认守卫）→ 403
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging-dispatch").session(admin()))
                .andExpect(status().isForbidden());
        // LOGISTICS 下发包装 → 订单 PACKING、可包装剩余 100
        MvcResult dispatch = mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging-dispatch").session(login("log-t-ship")))
                .andReturn();
        assertEquals(200, dispatch.getResponse().getStatus());
        assertEquals("PACKING", com.jayway.jsonpath.JsonPath.read(
                dispatch.getResponse().getContentAsString(), "$.logistics.status"));
        assertEquals(100, (int) com.jayway.jsonpath.JsonPath.read(
                dispatch.getResponse().getContentAsString(), "$.logistics.packageRemaining"));
        // 重复下发 → 409
        MvcResult again = mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging-dispatch").session(login("log-t-ship")))
                .andReturn();
        assertEquals(409, again.getResponse().getStatus());
        // LOG 无权登记包装 → 403；PACK 一次包装 100 成功
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging").session(login("log-t-ship"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging").session(login("pack-t-ship"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":100}"))
                .andExpect(status().isOk());
        // 再包装 1 → 409，累计不变（A14 步骤 2）
        MvcResult over = mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging").session(login("pack-t-ship"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andReturn();
        assertEquals(409, over.getResponse().getStatus());
        assertEquals("QUANTITY_EXCEEDS_RELEASE", com.jayway.jsonpath.JsonPath.read(
                over.getResponse().getContentAsString(), "$.error.code"));
        assertEquals(100, (int) com.jayway.jsonpath.JsonPath.read(
                logistics(orderId), "$.logistics.packagedAccumulated"));
        assertEquals(0, (int) com.jayway.jsonpath.JsonPath.read(
                logistics(orderId), "$.logistics.packageRemaining"));
    }

    @Test
    void packagingRequiresReleasedQuantity() throws Exception {
        // 建单但未走完质检 → 无放行量，下发包装 409 NO_RELEASED_QUANTITY
        MockHttpSession adm = admin();
        MvcResult orderResult = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":20,\"unitPrice\":\"100.00\",\"dueDate\":\"2027-06-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String orderId = com.jayway.jsonpath.JsonPath.read(
                orderResult.getResponse().getContentAsString(), "$.order.id");
        MvcResult result = mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging-dispatch").session(login("log-t-ship")))
                .andReturn();
        assertEquals(400, result.getResponse().getStatus());
        assertEquals("INVALID_ORDER_STATE", com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.error.code"));
    }

    // ---------- R11 发货闸门（A15） ----------

    @Test
    void shipmentGateAndIdempotentRetry() throws Exception {
        String orderId = createReleasedOrder(100);
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging-dispatch").session(login("log-t-ship")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging").session(login("pack-t-ship"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":100}"))
                .andExpect(status().isOk());
        // 未触发发货时 LOG 登记 → 403（A15：管理员已触发是前提）
        String key = "ship-e2e-" + UUID.randomUUID();
        MvcResult early = mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("log-t-ship"))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":100}"))
                .andReturn();
        assertEquals(403, early.getResponse().getStatus());
        assertEquals("SHIPPING_NOT_TRIGGERED", com.jayway.jsonpath.JsonPath.read(
                early.getResponse().getContentAsString(), "$.error.code"));
        // ADMIN 触发发货 → SHIPPING
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipping-trigger").session(login("log-t-ship")))
                .andExpect(status().isOk());
        // PACK 无权发货 → 403
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("pack-t-ship"))
                        .header("Idempotency-Key", "ship-e2e-x-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andExpect(status().isForbidden());
        // LOG 一次发 100 → 完成、订单 COMPLETED
        MvcResult ship = mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("log-t-ship"))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":100}"))
                .andReturn();
        assertEquals(200, ship.getResponse().getStatus());
        assertEquals(100, (int) com.jayway.jsonpath.JsonPath.read(
                ship.getResponse().getContentAsString(), "$.shipment.shippedAccumulated"));
        assertEquals("COMPLETED", com.jayway.jsonpath.JsonPath.read(
                ship.getResponse().getContentAsString(), "$.shipment.orderStatus"));
        // 相同键重试最后一笔 → 原记录 ID 不变，累计仍 100（A15 步骤 3）
        String firstId = com.jayway.jsonpath.JsonPath.read(
                ship.getResponse().getContentAsString(), "$.shipment.id");
        MvcResult retry = mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("log-t-ship"))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":100}"))
                .andReturn();
        assertEquals(200, retry.getResponse().getStatus());
        assertEquals(firstId, com.jayway.jsonpath.JsonPath.read(
                retry.getResponse().getContentAsString(), "$.shipment.id"));
        assertEquals(100, (int) com.jayway.jsonpath.JsonPath.read(
                retry.getResponse().getContentAsString(), "$.shipment.shippedAccumulated"));
        assertEquals(true, (boolean) com.jayway.jsonpath.JsonPath.read(
                retry.getResponse().getContentAsString(), "$.shipment.replayed"));
        // 已完成不能继续普通发货（新键）→ 409 ORDER_COMPLETED
        MvcResult extra = mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("log-t-ship"))
                        .header("Idempotency-Key", "ship-e2e-after-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":1}"))
                .andReturn();
        assertEquals(409, extra.getResponse().getStatus());
        assertEquals("ORDER_COMPLETED", com.jayway.jsonpath.JsonPath.read(
                extra.getResponse().getContentAsString(), "$.error.code"));
        assertEquals(100, (int) com.jayway.jsonpath.JsonPath.read(
                logistics(orderId), "$.logistics.shippedAccumulated"));
    }

    @Test
    void shipmentCannotExceedGate() throws Exception {
        // M 一次包装 100、一次发 100 完成后，同订单不存在超量空间；
        // 改用小订单验证 min(可发货剩余, 应交剩余)：包装 40（发 60 应被 409 拒，发 40 完成）
        String orderId = createReleasedOrder(40);
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging-dispatch").session(login("log-t-ship")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging").session(login("pack-t-ship"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":40}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipping-trigger").session(login("log-t-ship")))
                .andExpect(status().isOk());
        // 发 41 → 409（超过应交剩余 40，也超过可发货剩余 40）
        MvcResult over = mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("log-t-ship"))
                        .header("Idempotency-Key", "ship-over-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":41}"))
                .andReturn();
        assertEquals(409, over.getResponse().getStatus());
        assertEquals("QUANTITY_EXCEEDS_GATE", com.jayway.jsonpath.JsonPath.read(
                over.getResponse().getContentAsString(), "$.error.code"));
        // 同键异体 → 409 IDEMPOTENCY_CONFLICT（输入不同却复用同键）
        String fixedKey = "ship-fixed-" + UUID.randomUUID();
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("log-t-ship"))
                        .header("Idempotency-Key", fixedKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":10}"))
                .andExpect(status().isOk());
        MvcResult conflict = mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("log-t-ship"))
                        .header("Idempotency-Key", fixedKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":30}"))
                .andReturn();
        assertEquals(409, conflict.getResponse().getStatus());
        assertEquals("IDEMPOTENCY_CONFLICT", com.jayway.jsonpath.JsonPath.read(
                conflict.getResponse().getContentAsString(), "$.error.code"));
        // 发 30 完成（10+30=40）
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("log-t-ship"))
                        .header("Idempotency-Key", "ship-final-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":30}"))
                .andExpect(status().isOk());
        assertEquals("COMPLETED", com.jayway.jsonpath.JsonPath.read(
                logistics(orderId), "$.logistics.status"));
    }

    @Test
    void summaryRequiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/orders/" + UUID.randomUUID() + "/logistics"))
                .andExpect(status().isUnauthorized());
    }
}
