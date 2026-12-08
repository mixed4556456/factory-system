package com.factory.system.notification;

import com.factory.system.auth.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** R20 通知端点（A27）：登录即可，仅本人可见/标记已读。无删除入口（M）。 */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationRepository notifications;

    public NotificationController(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    public record NotificationView(UUID id, String eventType, String message,
                                   boolean readFlag, String createdAt) {
    }

    @GetMapping
    public Map<String, Object> list(HttpServletRequest request) {
        var actor = RoleGuard.require(request);
        List<NotificationEntity> list =
                notifications.findTop50ByRecipientUserIdOrderByCreatedAtDescIdDesc(actor.userId());
        long unread = notifications.countByRecipientUserIdAndReadFlagFalse(actor.userId());
        return Map.of(
                "notifications", list.stream().map(e -> new NotificationView(
                        e.getId(), e.getEventType(), e.getMessage(), e.isReadFlag(),
                        e.getCreatedAt().toString())).toList(),
                "unread", unread);
    }

    @PostMapping("/{id}/read")
    public Map<String, Object> markRead(@PathVariable UUID id, HttpServletRequest request) {
        var actor = RoleGuard.require(request);
        NotificationEntity e = notifications.findById(id)
                .orElseThrow(() -> new com.factory.system.common.web.ApiException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "NOT_FOUND", "通知不存在"));
        if (!e.getRecipientUserId().equals(actor.userId())) {
            // 只能标记本人的通知
            throw new com.factory.system.common.web.ApiException(
                    org.springframework.http.HttpStatus.FORBIDDEN, "FORBIDDEN", "只能操作本人通知");
        }
        e.setReadFlag(true);
        notifications.save(e);
        return Map.of("notification", new NotificationView(e.getId(), e.getEventType(),
                e.getMessage(), e.isReadFlag(), e.getCreatedAt().toString()));
    }
}
