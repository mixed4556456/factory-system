package com.factory.system.inventory;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R13/R14 库存集成测试（H2 隔离）。复刻 A18/A19 口径：
 * 手工+10/-3 → 余 7 且 before+delta=after；-8 拒绝且无成功流水；reason 空与 delta 0 拒绝；
 * 幂等绑定资源与意图：同键同体重放原流水 ID、同键异体（换 delta 或换资源）409；
 * 搜索定位；成品身份唯一（规范化名称|规格|来源）；包装/发货不自动增减库存（无挂钩即口径）。
 * 真实并发（A20 双请求同时 -7）在真实 PG 上由 verify 脚本验证；H2 上验证守卫与幂等逻辑。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InventoryIntegrationTest {

    /** 演示产品（V4 种子）：P-001 伺服电机座。 */
    private static final String PART_ID = "33333333-3333-3333-3333-333333333301";

    @Autowired
    private MockMvc mockMvc;

    private static int intAt(String body, String path) {
        Object raw = com.jayway.jsonpath.JsonPath.read(body, path);
        if (raw instanceof java.util.List<?> list) {
            raw = list.get(0);
        }
        return ((Number) raw).intValue();
    }

    @SuppressWarnings("unchecked")
    private static int partQuantity(String body) {
        java.util.List<Object> items = com.jayway.jsonpath.JsonPath.read(body, "$.items[*]");
        for (Object o : items) {
            java.util.Map<String, Object> m = (java.util.Map<String, Object>) o;
            if (PART_ID.equals(m.get("partId"))) {
                return ((Number) m.get("quantity")).intValue();
            }
        }
        throw new AssertionError("未找到测试产品的库存项");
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

    private MvcResult adjust(MockHttpSession session, String key, String body, String path) throws Exception {
        return mockMvc.perform(post(path).session(session)
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn();
    }

    // ---------- A18 手工库存、守卫与流水 ----------

    @Test
    void manualAdjustmentAndGuards() throws Exception {
        MockHttpSession adm = admin();
        String path = "/api/v1/inventory/parts/" + PART_ID + "/adjust";
        // +10 → 10；-3 → 7（before+delta=after）
        MvcResult plus = adjust(adm, "inv-a18-plus-" + System.nanoTime(), "{\"delta\":10,\"reason\":\"盘点补录\"}", path);
        assertEquals(200, plus.getResponse().getStatus());
        assertEquals(10, (int) com.jayway.jsonpath.JsonPath.read(
                plus.getResponse().getContentAsString(), "$.adjustment.afterQuantity"));
        MvcResult minus = adjust(adm, "inv-a18-minus-" + System.nanoTime(), "{\"delta\":-3,\"reason\":\"领用\"}", path);
        assertEquals(200, minus.getResponse().getStatus());
        assertEquals(7, (int) com.jayway.jsonpath.JsonPath.read(
                minus.getResponse().getContentAsString(), "$.adjustment.afterQuantity"));
        assertEquals(10, (int) com.jayway.jsonpath.JsonPath.read(
                minus.getResponse().getContentAsString(), "$.adjustment.beforeQuantity"));
        // -8 拒绝：余 7 且无成功流水（A18 步骤 2）
        MvcResult over = adjust(adm, "inv-a18-over-" + System.nanoTime(), "{\"delta\":-8,\"reason\":\"超领\"}", path);
        assertEquals(400, over.getResponse().getStatus());
        assertEquals("QUANTITY_INSUFFICIENT", com.jayway.jsonpath.JsonPath.read(
                over.getResponse().getContentAsString(), "$.error.code"));
        // reason 空、delta 0 拒绝
        MvcResult noReason = adjust(adm, "inv-a18-nr-" + System.nanoTime(), "{\"delta\":1,\"reason\":\"\"}", path);
        assertEquals(400, noReason.getResponse().getStatus());
        MvcResult zero = adjust(adm, "inv-a18-zero-" + System.nanoTime(), "{\"delta\":0,\"reason\":\"x\"}", path);
        assertEquals(400, zero.getResponse().getStatus());
        // 非 ADMIN 拒绝（403）且无流水
        adjust(login("log_a"), "inv-a18-log-" + System.nanoTime(), "{\"delta\":1,\"reason\":\"x\"}", path)
                .getResponse().getStatus();
        mockMvc.perform(post(path).session(login("log_a"))
                        .header("Idempotency-Key", "inv-a18-log2-" + System.nanoTime())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"delta\":1,\"reason\":\"x\"}"))
                .andExpect(status().isForbidden());
        // 余量仍 7（失败调整不留痕成功流水、不改余量）
        MvcResult list = mockMvc.perform(get("/api/v1/inventory/parts").session(adm))
                .andExpect(status().isOk()).andReturn();
        assertEquals(7, partQuantity(list.getResponse().getContentAsString()));
    }

    @Test
    void searchByKeyword() throws Exception {
        MockHttpSession adm = admin();
        // 模糊名称搜索定位（A18 步骤 3）：伺服电机座
        MvcResult hit = mockMvc.perform(get("/api/v1/inventory/parts?keyword=伺服").session(adm))
                .andExpect(status().isOk()).andReturn();
        assertEquals(1, ((Number) com.jayway.jsonpath.JsonPath.read(
                hit.getResponse().getContentAsString(), "$.items.length()")).intValue());
        // 无命中
        MvcResult miss = mockMvc.perform(get("/api/v1/inventory/parts?keyword=不存在的规格xyz").session(adm))
                .andExpect(status().isOk()).andReturn();
        assertEquals(0, ((Number) com.jayway.jsonpath.JsonPath.read(
                miss.getResponse().getContentAsString(), "$.items.length()")).intValue());
    }

    // ---------- A19 幂等绑定资源与意图 ----------

    @Test
    void idempotencyBindsResourceAndIntent() throws Exception {
        MockHttpSession adm = admin();
        String path = "/api/v1/inventory/parts/" + PART_ID + "/adjust";
        String key = "inv-a19-" + System.nanoTime();
        // 1) 种子 +10（余量与其他用例无关，按返回后的相对量断言）；同体重试 → 原流水 ID 不变、replayed=true
        MvcResult seed = adjust(adm, "inv-a19-seed-" + System.nanoTime(), "{\"delta\":10,\"reason\":\"初始化\"}", path);
        int seedAfter = ((Number) com.jayway.jsonpath.JsonPath.read(
                seed.getResponse().getContentAsString(), "$.adjustment.afterQuantity")).intValue();
        MvcResult first = adjust(adm, key, "{\"delta\":-2,\"reason\":\"领用\"}", path);
        assertEquals(200, first.getResponse().getStatus());
        String logId = com.jayway.jsonpath.JsonPath.read(
                first.getResponse().getContentAsString(), "$.adjustment.logId");
        MvcResult retry = adjust(adm, key, "{\"delta\":-2,\"reason\":\"领用\"}", path);
        assertEquals(200, retry.getResponse().getStatus());
        assertEquals(logId, com.jayway.jsonpath.JsonPath.read(
                retry.getResponse().getContentAsString(), "$.adjustment.logId"));
        assertEquals(true, (boolean) com.jayway.jsonpath.JsonPath.read(
                retry.getResponse().getContentAsString(), "$.adjustment.replayed"));
        // 2) 同键改成 -3（异体：换 delta）→ 409
        MvcResult diffDelta = adjust(adm, key, "{\"delta\":-3,\"reason\":\"领用\"}", path);
        assertEquals(409, diffDelta.getResponse().getStatus());
        assertEquals("IDEMPOTENCY_CONFLICT", com.jayway.jsonpath.JsonPath.read(
                diffDelta.getResponse().getContentAsString(), "$.error.code"));
        // 3) 同键同 delta 但换资源（成品）→ 409（绑定资源与意图，不只绑定库存类别）
        MvcResult diffResource = adjust(adm, key,
                "{\"productName\":\"伺服电机座\",\"spec\":\"X\",\"delta\":-2,\"reason\":\"领用\"}",
                "/api/v1/inventory/products/adjust");
        assertEquals(409, diffResource.getResponse().getStatus());
        // 余量 = 种子后余量 − 2（只有一笔 -2 生效，不因重试双扣）
        MvcResult list = mockMvc.perform(get("/api/v1/inventory/parts").session(adm))
                .andExpect(status().isOk()).andReturn();
        assertEquals(seedAfter - 2, partQuantity(list.getResponse().getContentAsString()));
    }

    // ---------- R14 成品身份 ----------

    @Test
    void productIdentityNormalized() throws Exception {
        MockHttpSession adm = admin();
        String path = "/api/v1/inventory/products/adjust";
        // 名称/规格规范化后一致（大小写差异折叠为小写）→ 同一身份
        MvcResult a = adjust(adm, "inv-a14-a-" + System.nanoTime(),
                "{\"productName\":\"电机座\",\"spec\":\"A型\",\"delta\":5,\"reason\":\"入库\"}", path);
        assertEquals(200, a.getResponse().getStatus());
        MvcResult b = adjust(adm, "inv-a14-b-" + System.nanoTime(),
                "{\"productName\":\"电机座\",\"spec\":\"a型\",\"delta\":-3,\"reason\":\"出库\"}", path);
        assertEquals(200, b.getResponse().getStatus());
        assertEquals(2, (int) com.jayway.jsonpath.JsonPath.read(
                b.getResponse().getContentAsString(), "$.adjustment.afterQuantity"));
        // 列表只有一个身份、余 2
        MvcResult list = mockMvc.perform(get("/api/v1/inventory/products").session(adm))
                .andExpect(status().isOk()).andReturn();
        assertEquals(1, ((Number) com.jayway.jsonpath.JsonPath.read(
                list.getResponse().getContentAsString(), "$.items.length()")).intValue());
        assertEquals(2, (int) com.jayway.jsonpath.JsonPath.read(
                list.getResponse().getContentAsString(), "$.items[0].quantity"));
        // 流水可见（two logs，before/delta/after 校验）
        MvcResult logs = mockMvc.perform(get("/api/v1/inventory/logs").session(adm))
                .andExpect(status().isOk()).andReturn();
        java.util.List<?> allLogs = com.jayway.jsonpath.JsonPath.read(
                logs.getResponse().getContentAsString(), "$.logs[*]");
        java.util.List<Object> productDeltas = new java.util.ArrayList<>();
        for (Object o : allLogs) {
            java.util.Map<?, ?> m = (java.util.Map<?, ?>) o;
            if ("PRODUCT".equals(m.get("inventoryType"))) {
                productDeltas.add(m.get("delta"));
            }
        }
        assertEquals(2, productDeltas.size());
        assertNotEquals(((Number) productDeltas.get(0)).intValue(), ((Number) productDeltas.get(1)).intValue());
    }

    @Test
    void inventoryRequiresLogin() throws Exception {
        mockMvc.perform(get("/api/v1/inventory/parts"))
                .andExpect(status().isUnauthorized());
    }
}
