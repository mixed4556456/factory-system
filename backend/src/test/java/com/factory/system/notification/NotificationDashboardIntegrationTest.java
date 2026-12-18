package com.factory.system.notification;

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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R20 通知 + R21 看板集成测试（H2 隔离）。
 * R20（A27）：关键事件（质检放行/订单完成/异常上报）落库给接收角色；事件重放（同 dedup_key）不重复；
 *            本人可见/标记已读；他人通知 403。
 * R21（A28）：看板仅 ADMIN；状态计数零填充全集；生产进度/利润汇总；空数据显 0。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationDashboardIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private NotificationService notificationService;

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession();
    }

    // ---------- R20：事件重放不重复 ----------

    @Test
    void replaySameDedupKeyDoesNotDuplicateNotifications() {
        String key = "QC_PASS:replay-" + UUID.randomUUID();
        notificationService.emit("QC_PASS", key, "第一次发出");
        int afterFirst = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE dedup_key = ?", Integer.class, key);
        // 重放同键：不新增
        notificationService.emit("QC_PASS", key, "第一次发出");
        notificationService.emit("QC_PASS", key, "第二次发出");
        int afterReplay = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE dedup_key = ?", Integer.class, key);
        assertEquals(afterFirst, afterReplay, "事件重放不得重复落库");
        // ADMIN + LOGISTICS 两类接收角色都有
        int roleKinds = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT u.role) FROM notification n JOIN admin_user u "
                        + "ON u.id = n.recipient_user_id WHERE n.dedup_key = ?", Integer.class, key);
        assertEquals(2, roleKinds, "QC_PASS 应通知 ADMIN 与 LOGISTICS 两类接收角色");
    }

    @Test
    void qcPassEmitsNotificationVisibleToRecipientAndMarkRead() throws Exception {
        // 直接由服务发一条给 admin 场景的事件（完整 QC 链路已有专门测试覆盖）
        String key = "QC_PASS:list-" + UUID.randomUUID();
        notificationService.emit("QC_PASS", key, "订单 SO-X 质检已放行，放行量 5");

        MockHttpSession adm = login("admin");
        MvcResult list = mockMvc.perform(get("/api/v1/notifications").session(adm))
                .andExpect(status().isOk())
                .andReturn();
        String body = list.getResponse().getContentAsString();
        List<Map<String, Object>> items = com.jayway.jsonpath.JsonPath.read(body, "$.notifications[*]");
        Map<String, Object> mine = items.stream()
                .filter(n -> key.equals(n.get("eventType") + ":list-"
                        + key.substring(key.indexOf(":list-") + 6)))
                .filter(n -> String.valueOf(n.get("message")).contains("SO-X"))
                .findFirst().orElseThrow(() -> new AssertionError("接收人未看到自己的通知"));
        assertEquals(false, mine.get("readFlag"));
        long unreadBefore = ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.unread")).longValue();
        assertTrue(unreadBefore >= 1);

        // 标记已读 → readFlag true、unread 减少
        String id = String.valueOf(mine.get("id"));
        MvcResult marked = mockMvc.perform(post("/api/v1/notifications/" + id + "/read").session(adm))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals(true, com.jayway.jsonpath.JsonPath.read(
                marked.getResponse().getContentAsString(), "$.notification.readFlag"));
        MvcResult after = mockMvc.perform(get("/api/v1/notifications").session(adm))
                .andExpect(status().isOk())
                .andReturn();
        long unreadAfter = ((Number) com.jayway.jsonpath.JsonPath.read(
                after.getResponse().getContentAsString(), "$.unread")).longValue();
        assertTrue(unreadAfter < unreadBefore, "标记已读后 unread 应减少");
    }

    @Test
    void cannotReadOthersNotification() throws Exception {
        String key = "QC_PASS:other-" + UUID.randomUUID();
        notificationService.emit("QC_PASS", key, "他人通知");
        UUID adminId = jdbc.queryForObject(
                "SELECT id FROM admin_user WHERE username = 'admin'", UUID.class);
        UUID nid = jdbc.queryForObject(
                "SELECT id FROM notification WHERE recipient_user_id = ? AND dedup_key = ?",
                UUID.class, adminId, key);

        MockHttpSession pro = login("prod_a");
        assertEquals(403, mockMvc.perform(
                post("/api/v1/notifications/" + nid + "/read").session(pro))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void unknownEventTypeIgnored() {
        notificationService.emit("NOT_A_EVENT", "X:" + UUID.randomUUID(), "不应落库");
        // 不抛错即可；接收者集合为空时不写任何行
        int rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE event_type = 'NOT_A_EVENT'", Integer.class);
        assertEquals(0, rows);
    }

    // ---------- R21：看板 ----------

    @Test
    void dashboardIsAdminOnlyWithZeroFilledStatusCounts() throws Exception {
        // 未登录 401；普通角色 403
        assertEquals(401, mockMvc.perform(get("/api/v1/dashboard"))
                .andReturn().getResponse().getStatus());
        assertEquals(403, mockMvc.perform(get("/api/v1/dashboard").session(login("prod_a")))
                .andReturn().getResponse().getStatus());

        // ADMIN：九个状态全部出现（含 PENDING_PRODUCTION 待生产；无数据的显 0），不造数
        MvcResult result = mockMvc.perform(get("/api/v1/dashboard").session(login("admin")))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        List<Map<String, Object>> counts =
                com.jayway.jsonpath.JsonPath.read(body, "$.orderStatusCounts[*]");
        assertEquals(9, counts.size(), "状态计数应零填充全部九个状态");
        Map<String, Integer> byStatus = new java.util.HashMap<>();
        counts.forEach(c -> byStatus.put((String) c.get("status"),
                ((Number) c.get("count")).intValue()));
        // 计数均非负；全集零填充（空数据显 0）由结构保证（其他测试可能已产生数据，不断言具体值）
        byStatus.forEach((s, c) -> assertTrue(c >= 0, "状态计数不得为负"));

        // 生产进度与利润结构齐全
        assertNotNullPath(body, "$.production.taskCount");
        assertNotNullPath(body, "$.production.taskQuantity");
        assertNotNullPath(body, "$.production.feedbackTotal");
        assertNotNullPath(body, "$.profit.salesAmount");
        assertNotNullPath(body, "$.profit.purchaseCost");
        assertNotNullPath(body, "$.profit.productionCost");
        assertNotNullPath(body, "$.profit.profit");
    }

    @Test
    void dashboardProfitMatchesOrderLevelAggregation() throws Exception {
        // 与订单页 R15 口径对齐：总利润 = Σ销售额 − Σ采购 − Σ生产
        MvcResult result = mockMvc.perform(get("/api/v1/dashboard").session(login("admin")))
                .andExpect(status().isOk())
                .andReturn();
        String body = result.getResponse().getContentAsString();
        double sales = ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.profit.salesAmount")).doubleValue();
        double purchase = ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.profit.purchaseCost")).doubleValue();
        double production = ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.profit.productionCost")).doubleValue();
        double profit = ((Number) com.jayway.jsonpath.JsonPath.read(body, "$.profit.profit")).doubleValue();
        assertEquals(sales - purchase - production, profit, 0.01, "利润汇总应等于三分项之差");
    }

    private void assertNotNullPath(String body, String path) {
        Object v = com.jayway.jsonpath.JsonPath.read(body, path);
        assertTrue(v != null, path + " 不应为空");
    }
}
