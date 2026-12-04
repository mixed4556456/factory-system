package com.factory.system.order;

import com.factory.system.auth.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/** 订单端点（R03）。创建仅 ADMIN；列表与详情登录即可（现场平板 R08 的字段裁剪在专用端点处理）。 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService service;
    private final ProfitService profitService;
    private final TimelineService timelineService;
    private final OrderExportService exportService;

    public OrderController(OrderService service, ProfitService profitService,
                           TimelineService timelineService, OrderExportService exportService) {
        this.service = service;
        this.profitService = profitService;
        this.timelineService = timelineService;
        this.exportService = exportService;
    }

    @PostMapping
    public Map<String, Object> create(@Valid @RequestBody OrderService.CreateOrderRequest body,
                                      HttpServletRequest request) {
        var actor = RoleGuard.requireRole(request, "ADMIN");
        var view = service.create(body, actor);
        return Map.of("order", view);
    }

    @GetMapping
    public Map<String, Object> list(@RequestParam(required = false) String keyword,
                                    @RequestParam(required = false) String status,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        Page<OrderService.OrderView> result = service.list(keyword, status, page, size);
        return Map.of(
                "orders", result.getContent(),
                "page", result.getNumber(),
                "size", result.getSize(),
                "totalElements", result.getTotalElements(),
                "totalPages", result.getTotalPages());
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable UUID id) {
        return Map.of("order", service.detail(id));
    }

    /** R15 订单利润（仅 ADMIN）：销售额−采购−生产成本；成本字段对现场角色敏感（R08）。 */
    @GetMapping("/{id}/profit")
    public Map<String, Object> profit(@PathVariable UUID id, HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        return Map.of("profit", profitService.profit(id));
    }

    /** R16 订单时间线（登录即可）：后端事件聚合（操作者/时间/数量），真实数据投影。 */
    @GetMapping("/{id}/timeline")
    public Map<String, Object> timeline(@PathVariable UUID id) {
        return timelineService.timeline(id);
    }

    /** R19 订单导出（仅 ADMIN）：真实数据 xlsx，支持与列表一致的筛选条件；现场角色 403（A26）。 */
    @GetMapping("/export")
    public void export(@RequestParam(required = false) String keyword,
                       @RequestParam(required = false) String status,
                       HttpServletRequest request,
                       HttpServletResponse response) throws IOException {
        RoleGuard.requireRole(request, "ADMIN");
        exportService.export(keyword, status, response);
    }
}
