package com.factory.system.inventory;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 库存接口（R13 配件 / R14 成品）。写操作仅 ADMIN；读需登录。 */
@RestController
@RequestMapping("/api/v1/inventory")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    /** 配件库存列表 + 名称/规格包含搜索（keyword 可选）。 */
    @GetMapping("/parts")
    public Map<String, Object> listParts(@RequestParam(value = "keyword", required = false) String keyword,
                                         HttpServletRequest request) {
        RoleGuard.require(request);
        return Map.of("items", inventoryService.listParts(keyword));
    }

    /** 成品库存列表 + 名称/规格包含搜索（keyword 可选）。 */
    @GetMapping("/products")
    public Map<String, Object> listProducts(@RequestParam(value = "keyword", required = false) String keyword,
                                            HttpServletRequest request) {
        RoleGuard.require(request);
        return Map.of("items", inventoryService.listProducts(keyword));
    }

    /** 库存流水（keyword 可选按名称/规格过滤；limit 默认 50）。 */
    @GetMapping("/logs")
    public Map<String, Object> listLogs(@RequestParam(value = "keyword", required = false) String keyword,
                                        @RequestParam(value = "limit", defaultValue = "50") int limit,
                                        HttpServletRequest request) {
        RoleGuard.require(request);
        return Map.of("logs", inventoryService.recentLogs(keyword, limit));
    }

    /** R13 配件库存手工调整（仅 ADMIN；幂等键必填）。 */
    @PostMapping("/parts/{partId}/adjust")
    public Map<String, Object> adjustPart(@PathVariable UUID partId,
                                          @RequestBody InventoryService.AdjustPartRequest req,
                                          @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
                                          HttpServletRequest request) {
        requireIdemKey(idemKey);
        var actor = RoleGuard.requireRole(request, "ADMIN");
        return Map.of("adjustment", inventoryService.adjustPart(partId, req, idemKey, actor.userId()));
    }

    /** R14 成品库存手工调整（仅 ADMIN；身份=名称|规格|来源；幂等键必填；首建并发安全）。 */
    @PostMapping("/products/adjust")
    public Map<String, Object> adjustProduct(@RequestBody InventoryService.AdjustProductRequest req,
                                             @RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
                                             HttpServletRequest request) {
        requireIdemKey(idemKey);
        var actor = RoleGuard.requireRole(request, "ADMIN");
        return Map.of("adjustment", inventoryService.adjustProduct(req, idemKey, actor.userId()));
    }

    private void requireIdemKey(String idemKey) {
        if (idemKey == null || idemKey.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "缺少请求头 Idempotency-Key（库存调整必须携带幂等键）");
        }
    }
}
