package com.factory.system.attachment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * R17 订单附件集成测试（H2，A24 文件级鉴权）：
 * 上传仅 ADMIN（PDF ≤5MB）；列表/下载登录即可；类型/大小/存在性守卫。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AttachmentIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    // ---------- 辅助 ----------

    private MockHttpSession login(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"Admin@2026!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession();
    }

    private String createOrder(MockHttpSession session) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/orders").session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":\"22222222-2222-2222-2222-222222222222\","
                                + "\"partId\":\"33333333-3333-3333-3333-333333333301\","
                                + "\"quantity\":10,\"unitPrice\":\"10.00\",\"dueDate\":\"2027-06-01\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.order.id");
    }

    private MockMultipartFile pdf(String name) {
        return new MockMultipartFile("file", name, "application/pdf",
                "%PDF-1.4 test".getBytes(StandardCharsets.UTF_8));
    }

    // ---------- 用例 ----------

    @Test
    void adminUploadThenDownloadRoundTrip() throws Exception {
        MockHttpSession admin = login("admin");
        String orderId = createOrder(admin);
        byte[] payload = "%PDF-1.4 roundtrip".getBytes(StandardCharsets.UTF_8);

        MvcResult up = mockMvc.perform(multipart("/api/v1/orders/" + orderId + "/attachments")
                        .file(new MockMultipartFile("file", "合同.pdf", "application/pdf", payload))
                        .session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachment.fileName").value("合同.pdf"))
                .andExpect(jsonPath("$.attachment.uploadedByUsername").value("admin"))
                .andReturn();
        String id = com.jayway.jsonpath.JsonPath.read(
                up.getResponse().getContentAsString(), "$.attachment.id");

        // 列表（登录即可）
        mockMvc.perform(get("/api/v1/orders/" + orderId + "/attachments").session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachments.length()").value(1));

        // 下载内容一致（A24 文件级鉴权：登录即可下载）
        MvcResult down = mockMvc.perform(get("/api/v1/attachments/" + id + "/download").session(admin))
                .andExpect(status().isOk())
                .andReturn();
        assertArrayEquals(payload, down.getResponse().getContentAsByteArray());
    }

    @Test
    void downloadAllowedForAnyLoggedInRole() throws Exception {
        MockHttpSession admin = login("admin");
        String orderId = createOrder(admin);
        MvcResult up = mockMvc.perform(multipart("/api/v1/orders/" + orderId + "/attachments")
                        .file(pdf("a.pdf")).session(admin))
                .andExpect(status().isOk()).andReturn();
        String id = com.jayway.jsonpath.JsonPath.read(
                up.getResponse().getContentAsString(), "$.attachment.id");
        // 现场角色登录即可下载；但无权上传
        mockMvc.perform(get("/api/v1/attachments/" + id + "/download").session(login("prod_a")))
                .andExpect(status().isOk());
        mockMvc.perform(multipart("/api/v1/orders/" + orderId + "/attachments")
                        .file(pdf("b.pdf")).session(login("prod_a")))
                .andExpect(status().isForbidden());
    }

    @Test
    void wrongTypeAndOversizeRejected() throws Exception {
        MockHttpSession admin = login("admin");
        String orderId = createOrder(admin);
        // 类型不是 PDF → 400
        mockMvc.perform(multipart("/api/v1/orders/" + orderId + "/attachments")
                        .file(new MockMultipartFile("file", "x.txt", "text/plain",
                                "hi".getBytes(StandardCharsets.UTF_8)))
                        .session(admin))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("UNSUPPORTED_FILE_TYPE"));
        // 超过 5MB → 400
        byte[] big = new byte[5 * 1024 * 1024 + 1];
        mockMvc.perform(multipart("/api/v1/orders/" + orderId + "/attachments")
                        .file(new MockMultipartFile("file", "big.pdf", "application/pdf", big))
                        .session(admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anonymousRejectedEverywhere() throws Exception {
        mockMvc.perform(multipart("/api/v1/orders/"
                        + "22222222-2222-2222-2222-222222222222" + "/attachments").file(pdf("x.pdf")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/attachments/"
                        + "22222222-2222-2222-2222-222222222222" + "/download"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void uploadToMissingOrder404() throws Exception {
        MockHttpSession admin = login("admin");
        mockMvc.perform(multipart("/api/v1/orders/"
                        + "99999999-9999-9999-9999-999999999999" + "/attachments")
                        .file(pdf("x.pdf")).session(admin))
                .andExpect(status().isNotFound());
    }
}
