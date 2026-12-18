package com.factory.system.exceptionreport;

import com.factory.system.auth.RoleGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** R22 异常上报端点（A29）。创建需登录（现场角色，员工档案+部门校验在服务端）；列表登录即可（现场看本部门、ADMIN 看全部）。 */
@RestController
@RequestMapping("/api/v1/exceptions")
public class ExceptionReportController {

    private final ExceptionReportService service;

    public ExceptionReportController(ExceptionReportService service) {
        this.service = service;
    }

    @PostMapping
    public Map<String, Object> create(@Valid @RequestBody ExceptionReportService.CreateRequest body,
                                      HttpServletRequest request) {
        var actor = RoleGuard.require(request);
        return service.create(body, actor);
    }

    @GetMapping
    public Map<String, Object> list(HttpServletRequest request) {
        var actor = RoleGuard.require(request);
        return service.list(actor);
    }

    /** R22-S：管理员已阅并回复建议（仅 ADMIN；OPEN → CLOSED）。 */
    @PostMapping("/{id}/reply")
    public Map<String, Object> reply(@org.springframework.web.bind.annotation.PathVariable java.util.UUID id,
                                     @RequestBody Map<String, String> body,
                                     HttpServletRequest request) {
        var actor = RoleGuard.requireRole(request, "ADMIN");
        return service.reply(id, body == null ? null : body.get("reply"), actor);
    }
}
