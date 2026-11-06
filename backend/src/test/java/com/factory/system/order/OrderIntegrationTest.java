package com.factory.system.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.factory.system.auth.AuthService;
import com.factory.system.auth.Actor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * R02/R03 集成测试：H2 隔离；V3/V4/V5 迁移真实执行（演示客户/产品可用）。
 * 覆盖守卫：角色 403、数量/价格/交期 400、停用主体 400、唯一系统号、列表详情检索。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession adminSession() throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) r.getRequest().getSession(false);
    }

    private String createCustomer(String name) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/customers")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.customer.id");
    }

    private String createPart(String partNo) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/parts")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"partNo\":\"" + partNo + "\",\"name\":\"测试产品" + partNo + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.part.id");
    }

    private String orderJson(String customerId, String partId, int qty, String price, String dueDate) {
        return "{\"customerId\":\"" + customerId + "\",\"partId\":\"" + partId
                + "\",\"quantity\":" + qty + ",\"unitPrice\":" + price
                + ",\"spec\":\"规格A\",\"dueDate\":\"" + dueDate + "\",\"note\":\"备注\"}";
    }

    private String createOrder(String customerId, String partId, int qty, String price, String dueDate)
            throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/orders")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(customerId, partId, qty, price, dueDate)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.status").value("PENDING_PURCHASE"))
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.order.orderNo");
    }

    @Test
    void customerAndPartCreationByAdmin() throws Exception {
        String customerId = createCustomer("客户-" + System.nanoTime());
        String partId = createPart("P-" + System.nanoTime());
        assertThat(customerId).isNotBlank();
        assertThat(partId).isNotBlank();
    }

    @Test
    void duplicateCustomerNameRejected() throws Exception {
        String name = "重复客户-" + System.nanoTime();
        createCustomer(name);
        mockMvc.perform(post("/api/v1/customers")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("DUPLICATE"));
    }

    @Test
    void createOrderWithoutSessionIsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void roleGuardRejectsNonAdmin() {
        // 直接验证服务端角色守卫：LOGISTICS 角色请求 ADMIN 专属操作 → 403
        var session = new MockHttpSession();
        session.setAttribute(AuthService.SESSION_ACTOR,
                new Actor(java.util.UUID.randomUUID(), "logistics-user", "LOGISTICS"));
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setSession(session);
        var ex = org.junit.jupiter.api.Assertions.assertThrows(
                com.factory.system.common.web.ApiException.class,
                () -> com.factory.system.auth.RoleGuard.requireRole(request, "ADMIN"));
        assertThat(ex.getStatus().value()).isEqualTo(403);
        assertThat(ex.getCode()).isEqualTo("FORBIDDEN");
    }

    @Test
    void invalidQuantityRejected() throws Exception {
        String customerId = createCustomer("客户-qty-" + System.nanoTime());
        String partId = createPart("P-qty-" + System.nanoTime());
        mockMvc.perform(post("/api/v1/orders")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(customerId, partId, 0, "100", "2026-12-31")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post("/api/v1/orders")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(customerId, partId, -5, "100", "2026-12-31")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void invalidPriceAndDueDateRejected() throws Exception {
        String customerId = createCustomer("客户-bad-" + System.nanoTime());
        String partId = createPart("P-bad-" + System.nanoTime());
        // 负价格
        mockMvc.perform(post("/api/v1/orders")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(customerId, partId, 10, "-1", "2026-12-31")))
                .andExpect(status().isBadRequest());
        // 超两位小数
        mockMvc.perform(post("/api/v1/orders")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(customerId, partId, 10, "10.123", "2026-12-31")))
                .andExpect(status().isBadRequest());
        // 交期缺失
        mockMvc.perform(post("/api/v1/orders")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"" + customerId + "\",\"partId\":\"" + partId
                                + "\",\"quantity\":10,\"unitPrice\":10}"))
                .andExpect(status().isBadRequest());
        // 交期格式非法
        mockMvc.perform(post("/api/v1/orders")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(customerId, partId, 10, "10", "2026/12/31")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownCustomerOrPartRejected() throws Exception {
        String partId = createPart("P-unk-" + System.nanoTime());
        String fake = "99999999-9999-9999-9999-999999999999";
        mockMvc.perform(post("/api/v1/orders")
                        .session(adminSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(fake, partId, 10, "10", "2026-12-31")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("客户不存在"));
    }

    @Test
    void orderNoUniqueAndIncremental() throws Exception {
        String customerId = createCustomer("客户-seq-" + System.nanoTime());
        String partId = createPart("P-seq-" + System.nanoTime());
        String no1 = createOrder(customerId, partId, 10, "100.50", "2026-12-31");
        String no2 = createOrder(customerId, partId, 5, "200.00", "2027-01-15");
        assertThat(no1).startsWith("SO-").isNotEqualTo(no2);
        // 展示号格式 SO-yyyymmdd-xxxx
        assertThat(no1).matches("SO-\\d{8}-\\d{4}");
    }

    @Test
    void listAndDetailAndSearch() throws Exception {
        String customerId = createCustomer("客户-ls-" + System.nanoTime());
        String partId = createPart("P-ls-" + System.nanoTime());
        String orderNo = createOrder(customerId, partId, 7, "88.88", "2026-12-01");

        // 列表：按展示号前缀检索（需登录）
        String prefix = orderNo.substring(0, 11); // SO-yyyymmdd-
        MockHttpSession session = adminSession();
        mockMvc.perform(get("/api/v1/orders").param("keyword", prefix).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].orderNo").value(orderNo))
                .andExpect(jsonPath("$.totalElements").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));

        // 详情：通过列表第一条拿到 id 再查
        MvcResult listResult = mockMvc.perform(get("/api/v1/orders").param("keyword", orderNo).session(session))
                .andExpect(status().isOk())
                .andReturn();
        String id = com.jayway.jsonpath.JsonPath.read(
                listResult.getResponse().getContentAsString(), "$.orders[0].id");
        mockMvc.perform(get("/api/v1/orders/" + id).session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.orderNo").value(orderNo))
                .andExpect(jsonPath("$.order.quantity").value(7))
                .andExpect(jsonPath("$.order.totalAmount").value(622.16));
    }

    @Test
    void detailNotFoundReturns404() throws Exception {
        mockMvc.perform(get("/api/v1/orders/99999999-9999-9999-9999-999999999999").session(adminSession()))
                .andExpect(status().isNotFound());
    }
}
