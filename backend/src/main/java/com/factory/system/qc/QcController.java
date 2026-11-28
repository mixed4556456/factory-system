package com.factory.system.qc;

import com.factory.system.auth.RoleGuard;
import com.factory.system.common.web.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 质检端点（R09 M，A12）。下发与 PASS 决策仅 ADM；录入仅 QC（品控保存 ≠ 放行）；
 * 查询登录即可。质检记录不含任何价格字段（R08：成本不泄露）。
 */
@RestController
@RequestMapping("/api/v1/qc-records")
public class QcController {

    private final QcService service;

    public QcController(QcService service) {
        this.service = service;
    }

    public record DispatchBody(UUID taskId, String note) {
    }

    public record InspectionBody(Integer inspectedQuantity, Integer qualifiedQuantity,
                                 Integer unqualifiedQuantity, String note) {
    }

    public record DecisionBody(String decision) {
    }

    /** ADM 下发质检（一任务一次，前提：生产任务已完成反馈）。 */
    @PostMapping
    public Map<String, Object> dispatch(@RequestBody DispatchBody body, HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        if (body == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "请求体不能为空");
        }
        var actor = RoleGuard.require(request);
        return Map.of("qcRecord", service.dispatch(
                new QcService.DispatchRequest(body.taskId(), body.note()), actor.userId()));
    }

    /** QC 录入检验结果（仅全合格；保存不等于放行）。 */
    @PostMapping("/{id}/inspection")
    public Map<String, Object> inspection(@PathVariable UUID id,
                                          @RequestBody InspectionBody body,
                                          HttpServletRequest request) {
        RoleGuard.requireRole(request, "QC");
        if (body == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "请求体不能为空");
        }
        var actor = RoleGuard.require(request);
        return Map.of("qcRecord", service.recordInspection(id,
                new QcService.InspectionRequest(body.inspectedQuantity(), body.qualifiedQuantity(),
                        body.unqualifiedQuantity(), body.note()), actor.userId()));
    }

    /** ADM PASS 决策（放行量 = 合格量；重复 PASS 409 不累加）。 */
    @PostMapping("/{id}/decision")
    public Map<String, Object> decision(@PathVariable UUID id,
                                        @RequestBody DecisionBody body,
                                        HttpServletRequest request) {
        RoleGuard.requireRole(request, "ADMIN");
        if (body == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "请求体不能为空");
        }
        var actor = RoleGuard.require(request);
        return Map.of("qcRecord", service.decide(id,
                new QcService.DecisionRequest(body.decision()), actor.userId()));
    }

    @GetMapping
    public Map<String, Object> list(HttpServletRequest request) {
        RoleGuard.require(request);
        List<QcService.QcView> views = service.list();
        return Map.of("qcRecords", views);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable UUID id, HttpServletRequest request) {
        RoleGuard.require(request);
        return Map.of("qcRecord", service.detail(id));
    }

    @GetMapping(params = "taskId")
    public Map<String, Object> byTask(@RequestParam UUID taskId, HttpServletRequest request) {
        RoleGuard.require(request);
        return Map.of("qcRecord", service.findByTask(taskId));
    }
}
