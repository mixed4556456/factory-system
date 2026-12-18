package com.factory.system.ship;

import com.factory.system.auth.RoleGuard;
import com.factory.system.common.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/** 包装与发货接口（R10/R11）。守卫在服务端（角色会话 + 闸门公式）。 */
@RestController
@RequestMapping("/api/v1")
public class ShipController {

    private final ShipService shipService;

    public ShipController(ShipService shipService) {
        this.shipService = shipService;
    }

    public record PackageRequest(Integer quantity, String note) {
    }

    public record ShipmentRequest(Integer quantity, String note) {
    }

    /** R10 下发包装（仅 LOGISTICS；物流确认守卫，2026-12-19 依用户要求由 ADMIN 调整）。 */
    @PostMapping("/orders/{id}/packaging-dispatch")
    public Map<String, Object> dispatchPackaging(@PathVariable UUID id, HttpServletRequest request) {
        RoleGuard.requireRole(request, "LOGISTICS");
        return Map.of("logistics", shipService.dispatchPackaging(id));
    }

    /** R10 包装登记（仅 PACKING；闸门：≤ 可包装剩余）。 */
    @PostMapping("/orders/{id}/packaging")
    public Map<String, Object> registerPackaging(@PathVariable UUID id,
                                                 @RequestBody PackageRequest req,
                                                 HttpServletRequest request) {
        var actor = RoleGuard.requireRole(request, "PACKING");
        var view = shipService.registerPackaging(id, req.quantity(), actor.userId(), req.note());
        return Map.of("packageRecord", view);
    }

    /** R11 触发发货（仅 LOGISTICS；物流确认守卫，2026-12-19 依用户要求由 ADMIN 调整）。 */
    @PostMapping("/orders/{id}/shipping-trigger")
    public Map<String, Object> triggerShipping(@PathVariable UUID id, HttpServletRequest request) {
        RoleGuard.requireRole(request, "LOGISTICS");
        return Map.of("logistics", shipService.triggerShipping(id));
    }

    /** R11 发货登记（仅 LOGISTICS；幂等键必填；双闸门）。 */
    @PostMapping("/orders/{id}/shipments")
    public Map<String, Object> registerShipment(@PathVariable UUID id,
                                                @RequestBody ShipmentRequest req,
                                                @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
                                                HttpServletRequest request) {
        if (idemKey == null || idemKey.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "缺少请求头 Idempotency-Key（发货登记必须携带幂等键）");
        }
        var actor = RoleGuard.requireRole(request, "LOGISTICS");
        var view = shipService.registerShipment(id, req.quantity(), idemKey, actor.userId(), req.note());
        return Map.of("shipment", view);
    }

    /** 物流汇总（登录即可读；后台与现场同一口径）。 */
    @GetMapping("/orders/{id}/logistics")
    public Map<String, Object> logistics(@PathVariable UUID id, HttpServletRequest request) {
        RoleGuard.require(request);
        return Map.of("logistics", shipService.summary(id));
    }
}
