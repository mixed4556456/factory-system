package com.factory.system.attachment;

import com.factory.system.auth.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/** R17 订单附件端点（A24 文件级鉴权）：上传仅 ADMIN；列表/下载登录即可。 */
@RestController
@RequestMapping("/api/v1")
public class AttachmentController {

    private final AttachmentService service;

    public AttachmentController(AttachmentService service) {
        this.service = service;
    }

    @PostMapping("/orders/{id}/attachments")
    public Map<String, Object> upload(@PathVariable UUID id,
                                      @RequestParam("file") MultipartFile file,
                                      HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        if (file == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "FILE_READ_FAILED");
        }
        var actor = RoleGuard.require(request);
        return service.upload(id, file.getOriginalFilename(),
                file.getContentType() == null ? "" : file.getContentType(),
                file.getSize(), bytes, actor);
    }

    @GetMapping("/orders/{id}/attachments")
    public Map<String, Object> list(@PathVariable UUID id, HttpServletRequest request) {
        RoleGuard.require(request);
        return service.list(id);
    }

    /** 文件下载（登录即可，A24：附件下载走鉴权）。 */
    @GetMapping("/attachments/{id}/download")
    public ResponseEntity<byte[]> download(@PathVariable UUID id, HttpServletRequest request) {
        RoleGuard.require(request);
        Map<String, Object> result = service.download(id);
        byte[] content = (byte[]) result.get("content");
        String contentType = (String) result.get("contentType");
        String fileName = (String) result.get("fileName");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .header("Content-Disposition", "attachment; filename=\"" + fileName + "\"")
                .body(content);
    }
}
