package com.factory.system.purchase;

import com.factory.system.auth.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/** 采购单端点（R04 M）。创建仅 ADMIN（A06）；列表与详情登录即可。 */
@RestController
@RequestMapping("/api/v1/purchase-orders")
public class PurchaseOrderController {

    private final PurchaseOrderService service;

    public PurchaseOrderController(PurchaseOrderService service) {
        this.service = service;
    }

    public record CreatePurchaseBody(@NotNull UUID orderId,
                                     @NotNull UUID supplierId,
                                     @NotNull UUID partId,
                                     @Positive Integer quantity,
                                     @DecimalMin(value = "0.00") BigDecimal unitPrice,
                                     String note) {
    }

    @PostMapping
    public Map<String, Object> create(@Valid @RequestBody CreatePurchaseBody body, HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        var view = service.create(new PurchaseOrderService.CreatePurchaseRequest(
                body.orderId(), body.supplierId(), body.partId(),
                body.quantity(), body.unitPrice(), body.note()), actorIdOf(request));
        return Map.of("purchase", view);
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String keyword,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "10") int size) {
        Page<PurchaseOrderService.PurchaseView> result = service.list(keyword, page, size);
        return Map.of("purchases", result.getContent(), "totalElements", result.getTotalElements());
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable UUID id) {
        return Map.of("purchase", service.detail(id));
    }

    private static UUID actorIdOf(HttpServletRequest request) {
        return RoleGuard.require(request).userId();
    }
}
