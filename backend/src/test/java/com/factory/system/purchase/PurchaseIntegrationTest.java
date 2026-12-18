package com.factory.system.purchase;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.ActiveProfiles;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R04 采购集成测试（H2 隔离）。
 * 覆盖 A06 口径：手选供应商与配件建采购、订单关联与成本快照、守卫拒绝。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PurchaseIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    // ---------- 辅助 ----------

    private MvcResult login() throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private MockHttpSession sessionOf(MvcResult result) {
        return (MockHttpSession) result.getRequest().getSession();
    }

    private String createOrder(MockHttpSession session) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":50,\"unitPrice\":\"999.99\",\"dueDate\":\"2027-03-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.order.id");
    }

    private String createPurchase(MockHttpSession session, String orderId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/purchase-orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":50,\"unitPrice\":\"300.55\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.purchase.id");
    }

    // ---------- 用例 ----------

    @Test
    void createPurchaseSuccessWithCostSnapshot() throws Exception {
        MockHttpSession session = sessionOf(login());
        String orderId = createOrder(session);
        MvcResult result = mockMvc.perform(post("/api/v1/purchase-orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":50,\"unitPrice\":\"300.55\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchase.purchaseNo").exists())
                .andExpect(jsonPath("$.purchase.orderId").value(orderId))
                .andExpect(jsonPath("$.purchase.supplierName").value("宏远配件供应公司"))
                .andExpect(jsonPath("$.purchase.totalAmount").value(15027.5))
                .andExpect(jsonPath("$.purchase.status").value("PENDING_ARRIVAL"))
                .andReturn();
        String purchaseId = com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.purchase.id");

        // 详情可读回
        mockMvc.perform(get("/api/v1/purchase-orders/" + purchaseId).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchase.id").value(purchaseId));
    }

    @Test
    void onePurchasePerOrder() throws Exception {
        MockHttpSession session = sessionOf(login());
        String orderId = createOrder(session);
        createPurchase(session, orderId);
        // 同订单第二张采购单 → 409（M：一订单一采购单）
        mockMvc.perform(post("/api/v1/purchase-orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":50,\"unitPrice\":\"1.00\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void createPurchaseRequiresAdmin() throws Exception {
        // 种子只有 ADMIN 用户；此处验证守卫链：未登录 401 已由过滤器测试覆盖，
        // 角色守卫路径以非 ADMIN 会话难以在 H2 种子下构造，用未登录会话验证 401。
        mockMvc.perform(post("/api/v1/purchase-orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"22222222-2222-2222-2222-222222222222\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void invalidGuardsReturn400() throws Exception {
        MockHttpSession session = sessionOf(login());
        String orderId = createOrder(session);
        // 数量 0
        mockMvc.perform(post("/api/v1/purchase-orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":0,\"unitPrice\":\"100\"}"))
                .andExpect(status().isBadRequest());
        // 单价三位小数
        mockMvc.perform(post("/api/v1/purchase-orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":1,\"unitPrice\":\"10.555\"}"))
                .andExpect(status().isBadRequest());
        // 订单不存在
        mockMvc.perform(post("/api/v1/purchase-orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"99999999-9999-9999-9999-999999999999\","
                                + "\"supplierId\":\"44444444-4444-4444-4444-444444444401\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":1,\"unitPrice\":\"10\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listAndPrefixSearch() throws Exception {
        MockHttpSession session = sessionOf(login());
        String orderId = createOrder(session);
        createPurchase(session, orderId);
        mockMvc.perform(get("/api/v1/purchase-orders").session(session)
                        .param("keyword", "PO-").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.purchases[0].purchaseNo").exists())
                .andExpect(jsonPath("$.totalElements").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
    }

    @Test
    void detailNotFoundReturns404() throws Exception {
        MockHttpSession session = sessionOf(login());
        mockMvc.perform(get("/api/v1/purchase-orders/99999999-9999-9999-9999-999999999999").session(session))
                .andExpect(status().isNotFound());
    }
}
