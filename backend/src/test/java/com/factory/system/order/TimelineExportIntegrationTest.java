package com.factory.system.order;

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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R16 时间线 + R19 订单导出集成测试（H2 隔离）。复刻 A23/A26 口径：
 * 时间线为后端真实事件（操作者/时间/数量），完成由发货累计推导，登录即可读；
 * 导出仅 ADMIN（现场角色 403），返回真实数据 xlsx（内容类型/非空/含表头）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TimelineExportIntegrationTest {

    private static final UUID DEPT_A = UUID.fromString("55555555-5555-5555-5555-555555555501");
    private static final UUID EMP_A = UUID.fromString("66666666-6666-6666-6666-666666666601");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void ensureUsers() {
        String hash = new BCryptPasswordEncoder().encode("Admin@2026!");
        String[][] users = {{"log-t-tl", "LOGISTICS"}, {"pack-t-tl", "PACKING"}, {"qc-t-tl", "QC"}, {"prod-t-tl", "PRODUCTION"}};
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

    /** 前置：建单→采购→到货→生产下发→反馈满→质检下发→录入→PASS→包装→发货（全量完成）。 */
    private String runFullChain(int quantity) throws Exception {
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
        mockMvc.perform(post("/api/v1/arrivals").session(login("log-t-tl"))
                        .header("Idempotency-Key", "arr-tl-" + UUID.randomUUID())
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
        mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/inspection").session(login("qc-t-tl"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inspectedQuantity\":" + quantity + ",\"qualifiedQuantity\":" + quantity
                                + ",\"unqualifiedQuantity\":0}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/qc-records/" + qcId + "/decision").session(adm)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"decision\":\"PASS\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging-dispatch").session(login("log-t-tl")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/packaging").session(login("pack-t-tl"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipping-trigger").session(login("log-t-tl")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/orders/" + orderId + "/shipments").session(login("log-t-tl"))
                        .header("Idempotency-Key", "ship-tl-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk());
        return orderId;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> eventsOf(String body) {
        return (List<Map<String, Object>>) com.jayway.jsonpath.JsonPath.read(body, "$.events");
    }

    // ---------- R16 时间线（A23） ----------

    @Test
    void timelineAggregatesRealEventsInOrder() throws Exception {
        String orderId = runFullChain(20);
        MvcResult result = mockMvc.perform(get("/api/v1/orders/" + orderId + "/timeline").session(admin()))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        List<Map<String, Object>> events = eventsOf(body);

        // 事件种类齐全（操作者/时间/数量），来源于落库记录
        List<String> types = events.stream().map(e -> (String) e.get("event")).toList();
        assertTrue(types.contains("ORDER_CREATED"), "types=" + types);
        assertTrue(types.contains("PURCHASE_CREATED"), "types=" + types);
        assertTrue(types.contains("ARRIVAL_RECORDED"), "types=" + types);
        assertTrue(types.contains("PRODUCTION_DISPATCHED"), "types=" + types);
        assertTrue(types.contains("PRODUCTION_FEEDBACK"), "types=" + types);
        assertTrue(types.contains("QC_DISPATCHED"), "types=" + types);
        assertTrue(types.contains("QC_RECORDED"), "types=" + types);
        assertTrue(types.contains("QC_PASS"), "types=" + types);
        assertTrue(types.contains("PACKAGING_RECORDED"), "types=" + types);
        assertTrue(types.contains("SHIPMENT_RECORDED"), "types=" + types);
        // 完成事件由发货累计推导，非客户端点亮
        assertTrue(types.contains("ORDER_COMPLETED"), "types=" + types);
        // 时间升序
        for (int i = 1; i < events.size(); i++) {
            String prev = (String) events.get(i - 1).get("at");
            String cur = (String) events.get(i).get("at");
            assertTrue(prev.compareTo(cur) <= 0, "非升序: " + prev + " -> " + cur);
        }
        // 数量字段：建单事件 20
        Map<String, Object> created = events.stream()
                .filter(e -> "ORDER_CREATED".equals(e.get("event"))).findFirst().orElseThrow();
        assertEquals(20, ((Number) created.get("quantity")).intValue());
        assertEquals("admin", created.get("actor"));
    }

    @Test
    void timelineRequiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/orders/" + UUID.randomUUID() + "/timeline"))
                .andExpect(status().isUnauthorized());
    }

    // ---------- R19 导出（A26） ----------

    @Test
    void exportReturnsRealXlsxForAdmin() throws Exception {
        runFullChain(10);
        MvcResult result = mockMvc.perform(get("/api/v1/orders/export").session(admin()))
                .andExpect(status().isOk())
                .andReturn();
        byte[] content = result.getResponse().getContentAsByteArray();
        // xlsx 是 zip 容器，以 PK 魔数开头；且内容非空
        assertTrue(content.length > 1000);
        assertEquals('P', content[0]);
        assertEquals('K', content[1]);
        // 真实数据行数 ≥ 建的订单数（导出全部订单）
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(content))) {
            var sheet = wb.getSheetAt(0);
            assertTrue(sheet.getLastRowNum() >= 2, "应有表头 + 至少 2 条订单数据");
            assertEquals("展示号", sheet.getRow(0).getCell(0).getStringCellValue());
        }
    }

    @Test
    void exportForbiddenForFieldRoles() throws Exception {
        // A26：现场角色请求导出 403
        mockMvc.perform(get("/api/v1/orders/export").session(login("prod_a")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/orders/export").session(login("log-t-tl")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/orders/export"))
                .andExpect(status().isUnauthorized());
    }
}
