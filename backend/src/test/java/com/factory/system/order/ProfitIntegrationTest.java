package com.factory.system.order;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R15 订单利润集成测试（H2 隔离）。复刻 A22 口径：
 * 利润 = 销售额 − 采购成本 − 生产成本，全程 Decimal；
 * 无采购/生产时按 0；负利润如实保留；销售额为 0 毛利率按 0；仅 ADMIN 可见。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfitIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    private MockHttpSession admin() throws Exception {
        String hash = new BCryptPasswordEncoder().encode("Admin@2026!");
        String[][] users = {{"profit-admin-t", "ADMIN"}, {"log-t-profit", "LOGISTICS"}};
        for (String[] u : users) {
            jdbc.update("INSERT INTO admin_user (id, username, password_hash, role, active, created_at) "
                            + "SELECT ?, ?, ?, ?, TRUE, ? WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username = ?)",
                    UUID.randomUUID(), u[0], hash, u[1], OffsetDateTime.now(), u[0]);
        }
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"profit-admin-t\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession();
    }

    private String createOrder(MockHttpSession adm, String unitPrice, int quantity) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":" + quantity + ",\"unitPrice\":\"" + unitPrice
                                + "\",\"dueDate\":\"2027-06-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.order.id");
    }

    private String purchase(MockHttpSession adm, String orderId, int quantity, String unitPrice) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/purchase-orders").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":" + quantity + ",\"unitPrice\":\"" + unitPrice + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.purchase.id");
    }

    /** 全量到货（R07 下发生产的前置：采购单 ARRIVED）。 */
    private void arrive(String purchaseId, int quantity) throws Exception {
        mockMvc.perform(post("/api/v1/arrivals").session(login("log-t-profit"))
                        .header("Idempotency-Key", "arr-profit-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"purchaseOrderId\":\"" + purchaseId + "\",\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk());
    }

    private MvcResult getProfit(String orderId, MockHttpSession session) throws Exception {
        return mockMvc.perform(get("/api/v1/orders/" + orderId + "/profit").session(session)).andReturn();
    }

    /** JsonPath 数值统一转 double，避免 Integer/Double 混型强转失败。 */
    private double num(String body, String path) {
        return ((Number) com.jayway.jsonpath.JsonPath.read(body, path)).doubleValue();
    }

    // ---------- R15（A22） ----------

    @Test
    void profitEqualsSalesMinusCosts() throws Exception {
        MockHttpSession adm = admin();
        String orderId = createOrder(adm, "100.00", 10);
        // 采购：10 × 50.00 = 500；到货（生产下发前置）
        String purchaseId = purchase(adm, orderId, 10, "50.00");
        arrive(purchaseId, 10);
        // 生产：10 × 12.50 = 125
        mockMvc.perform(post("/api/v1/production-tasks").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"process\":\"注塑\","
                                + "\"departmentId\":\"55555555-5555-5555-5555-555555555501\","
                                + "\"employeeId\":\"66666666-6666-6666-6666-666666666601\","
                                + "\"quantity\":10,\"unitPrice\":\"12.50\",\"dueDate\":\"2027-07-01\"}"))
                .andExpect(status().isOk());
        MvcResult result = getProfit(orderId, adm);
        assertEquals(200, result.getResponse().getStatus());
        String body = result.getResponse().getContentAsString();
        assertEquals(1000.0, num(body, "$.profit.salesAmount"), 0.001);
        assertEquals(500.0, num(body, "$.profit.purchaseCost"), 0.001);
        assertEquals(125.0, num(body, "$.profit.productionCost"), 0.001);
        assertEquals(375.0, num(body, "$.profit.profit"), 0.001);
        // 毛利率 375/1000 = 0.3750
        assertEquals(0.375, num(body, "$.profit.marginRate"), 0.0001);
    }

    @Test
    void profitWithoutCostsIsSales() throws Exception {
        MockHttpSession adm = admin();
        String orderId = createOrder(adm, "88.00", 3);
        MvcResult result = getProfit(orderId, adm);
        assertEquals(200, result.getResponse().getStatus());
        String body = result.getResponse().getContentAsString();
        assertEquals(264.0, num(body, "$.profit.profit"), 0.001);
        assertEquals(0.0, num(body, "$.profit.purchaseCost"), 0.001);
        assertEquals(0.0, num(body, "$.profit.productionCost"), 0.001);
    }

    @Test
    void negativeProfitIsKept() throws Exception {
        MockHttpSession adm = admin();
        // 销售 10×10=100，采购 10×30=300 → 利润 -200，不得归零
        String orderId = createOrder(adm, "10.00", 10);
        purchase(adm, orderId, 10, "30.00");
        MvcResult result = getProfit(orderId, adm);
        String body = result.getResponse().getContentAsString();
        assertEquals(-200.0, num(body, "$.profit.profit"), 0.001);
        assertEquals(-2.0, num(body, "$.profit.marginRate"), 0.0001);
    }

    @Test
    void zeroSalesMarginIsZero() throws Exception {
        MockHttpSession adm = admin();
        // 销售单价 0 → 销售额 0，毛利率按 0；成本照扣，利润为负
        String orderId = createOrder(adm, "0.00", 5);
        purchase(adm, orderId, 5, "2.00");
        MvcResult result = getProfit(orderId, adm);
        String body = result.getResponse().getContentAsString();
        assertEquals(0.0, num(body, "$.profit.salesAmount"), 0.001);
        assertEquals(0.0, num(body, "$.profit.marginRate"), 0.0001);
        assertEquals(-10.0, num(body, "$.profit.profit"), 0.001);
    }

    @Test
    void profitIsAdminOnly() throws Exception {
        MockHttpSession adm = admin();
        String orderId = createOrder(adm, "100.00", 1);
        // 未登录 → 401
        assertEquals(401, getProfit(orderId, new MockHttpSession()).getResponse().getStatus());
        // 现场角色（prod_a 种子）→ 403（成本口径不外泄，R08 一致）
        MvcResult prod = mockMvc.perform(get("/api/v1/orders/" + orderId + "/profit").session(login("prod_a")))
                .andReturn();
        assertEquals(403, prod.getResponse().getStatus());
    }

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession();
    }
}
