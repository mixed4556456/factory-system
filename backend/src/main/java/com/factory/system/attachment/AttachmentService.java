package com.factory.system.attachment;

import com.factory.system.auth.Actor;
import com.factory.system.auth.AdminUserRepository;
import com.factory.system.common.web.ApiException;
import com.factory.system.order.OrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * R17 订单附件（M / A24）：
 * - 一类允许文件：仅 PDF（MIME application/pdf），上限 5MB（multipart 层兜底）；
 * - 上传仅 ADMIN；下载/列表登录即可（文件级鉴权：无匿名下载）；
 * - 内容落库，随库备份恢复；上传失败前端可用同语义重试（新文件即新记录，天然幂等无害）；
 * - 附件不修改任何业务数量。
 */
@Service
public class AttachmentService {

    private static final Set<String> ALLOWED_TYPES = Set.of("application/pdf");
    private static final long MAX_SIZE = 5L * 1024 * 1024;

    private final OrderAttachmentRepository attachments;
    private final OrderRepository orders;
    private final AdminUserRepository users;

    public AttachmentService(OrderAttachmentRepository attachments,
                             OrderRepository orders,
                             AdminUserRepository users) {
        this.attachments = attachments;
        this.orders = orders;
        this.users = users;
    }

    public record AttachmentView(UUID id, UUID orderId, String fileName, String contentType,
                                 long sizeBytes, String uploadedByUsername, String createdAt) {
    }

    @Transactional
    public Map<String, Object> upload(UUID orderId, String fileName, String contentType,
                                      long size, byte[] content, Actor actor) {
        if (!orders.existsById(orderId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "订单不存在");
        }
        if (fileName == null || fileName.isBlank() || fileName.length() > 255) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "文件名非法");
        }
        if (contentType == null || !ALLOWED_TYPES.contains(contentType)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_FILE_TYPE",
                    "仅允许 PDF 文件（application/pdf）");
        }
        if (size <= 0 || size > MAX_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_TOO_LARGE",
                    "文件大小须在 1B–5MB 之间");
        }
        var e = new OrderAttachmentEntity();
        e.setId(UUID.randomUUID());
        e.setOrderId(orderId);
        e.setFileName(fileName.trim());
        e.setContentType(contentType);
        e.setSizeBytes(size);
        e.setContent(content);
        e.setUploadedBy(actor.userId());
        e.setCreatedAt(OffsetDateTime.now());
        var saved = attachments.save(e);
        return Map.of("attachment", toView(saved));
    }

    /** 文件级鉴权（A24）：登录即可读；删除/修改不提供（M 不可改删）。 */
    public Map<String, Object> download(UUID id) {
        var e = attachments.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "附件不存在"));
        String username = users.findById(e.getUploadedBy()).map(u -> u.getUsername()).orElse("—");
        return Map.of(
                "fileName", e.getFileName(),
                "contentType", e.getContentType(),
                "content", e.getContent(),
                "uploadedBy", username);
    }

    public Map<String, Object> list(UUID orderId) {
        List<AttachmentView> views = attachments.findByOrderIdOrderByCreatedAtDescIdDesc(orderId)
                .stream().map(this::toView).toList();
        return Map.of("attachments", views);
    }

    private AttachmentView toView(OrderAttachmentEntity e) {
        String username = users.findById(e.getUploadedBy()).map(u -> u.getUsername()).orElse("—");
        return new AttachmentView(e.getId(), e.getOrderId(), e.getFileName(), e.getContentType(),
                e.getSizeBytes(), username, e.getCreatedAt().toString());
    }
}
