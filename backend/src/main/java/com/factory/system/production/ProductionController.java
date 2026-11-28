package com.factory.system.production;

import com.factory.system.auth.Actor;
import com.factory.system.auth.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 生产端点（R07/R08）。下发与单价开关仅 ADMIN（A02/A10）；反馈仅 PRODUCTION 本人部门（A10）；
 * 查询登录即可，但字段裁剪与部门资源范围在服务端执行（R08：不靠隐藏按钮授权）。
 */
@RestController
@RequestMapping("/api/v1/production-tasks")
public class ProductionController {

    private final ProductionService service;

    public ProductionController(ProductionService service) {
        this.service = service;
    }

    public record CreateTaskBody(@NotNull UUID orderId, String process, @NotNull UUID departmentId,
                                 @NotNull UUID employeeId, Integer quantity,
                                 java.math.BigDecimal unitPrice, java.time.LocalDate dueDate,
                                 Boolean priceVisible) {
    }

    public record FeedbackBody(Integer quantity, String note) {
    }

    public record PriceVisibilityBody(@NotNull Boolean visible) {
    }

    @PostMapping
    public Map<String, Object> create(@RequestBody CreateTaskBody body, HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        if (body == null) {
            throw new com.factory.system.common.web.ApiException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "请求体不能为空");
        }
        var actor = RoleGuard.require(request);
        var view = service.create(new ProductionService.CreateTaskRequest(
                body.orderId(), body.process(), body.departmentId(), body.employeeId(),
                body.quantity(), body.unitPrice(), body.dueDate(), body.priceVisible()), actor.userId());
        return Map.of("task", view);
    }

    @PostMapping("/{id}/feedback")
    public Map<String, Object> feedback(@PathVariable UUID id,
                                        @Valid @RequestBody FeedbackBody body,
                                        HttpServletRequest request) {
        var actor = RoleGuard.requireRole(request, "PRODUCTION");
        if (body == null) {
            throw new com.factory.system.common.web.ApiException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "请求体不能为空");
        }
        var view = service.feedback(id, new ProductionService.FeedbackRequest(body.quantity(), body.note()), actor);
        return Map.of("feedback", view);
    }

    @PostMapping("/{id}/price-visibility")
    public Map<String, Object> setPriceVisibility(@PathVariable UUID id,
                                                  @Valid @RequestBody PriceVisibilityBody body,
                                                  HttpServletRequest request) {
        var actor = RoleGuard.requireRole(request, "ADMIN");
        var view = service.setPriceVisible(id, body.visible(), actor);
        return Map.of("task", view);
    }

    @GetMapping
    public Map<String, Object> list(HttpServletRequest request) {
        var actor = RoleGuard.require(request);
        List<ProductionService.TaskView> views = service.list(actor);
        return Map.of("tasks", views);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable UUID id, HttpServletRequest request) {
        var actor = RoleGuard.require(request);
        return Map.of("task", service.detail(id, actor));
    }

    @GetMapping("/{id}/feedbacks")
    public Map<String, Object> feedbacks(@PathVariable UUID id, HttpServletRequest request) {
        var actor = RoleGuard.require(request);
        return Map.of("feedbacks", service.listFeedbacks(id, actor));
    }
}
