package com.factory.system.arrival;

import com.factory.system.auth.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 到货端点（R05 M + R25 幂等入口）。登记仅 LOGISTICS（A07：物流写、管理员可查）；
 * 列表登录即可。幂等键必填：请求头 Idempotency-Key。
 */
@RestController
@RequestMapping("/api/v1/arrivals")
public class ArrivalController {

    private final ArrivalService service;

    public ArrivalController(ArrivalService service) {
        this.service = service;
    }

    public record RegisterArrivalBody(@NotNull UUID purchaseOrderId,
                                      @Positive Integer quantity,
                                      String note) {
    }

    @PostMapping
    public Map<String, Object> register(@RequestBody RegisterArrivalBody body,
                                        @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
                                        HttpServletRequest request) {
        // A07：物流写——生产（PRO）等其他角色在此被 403 拒绝
        var actor = RoleGuard.requireRole(request, "LOGISTICS");
        if (body == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED");
        }
        var view = service.register(new ArrivalService.RegisterArrivalRequest(
                body.purchaseOrderId(), body.quantity(), body.note()), idemKey, actor.userId());
        return Map.of("arrival", view);
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) UUID purchaseOrderId,
                                    HttpServletRequest request) {
        RoleGuard.require(request);
        List<ArrivalRecordEntity> records;
        if (purchaseOrderId != null) {
            records = service.listByPurchase(purchaseOrderId);
        } else {
            records = service.listAll();
        }
        var views = records.stream()
                .map(a -> Map.of(
                        "id", a.getId(),
                        "purchaseOrderId", a.getPurchaseOrderId(),
                        "quantity", a.getQuantity(),
                        "arrivedBy", a.getArrivedBy(),
                        "arrivedAt", a.getArrivedAt().toString(),
                        "note", a.getNote() == null ? "" : a.getNote()))
                .toList();
        return Map.of("arrivals", views);
    }
}
