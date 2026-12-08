package com.factory.system.dashboard;

import com.factory.system.auth.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** R21 看板端点（A28）：仅 ADMIN；空数据显 0、不造数。 */
@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    @GetMapping
    public Map<String, Object> overview(HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        return service.overview();
    }
}
