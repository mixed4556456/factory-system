package com.factory.system.qc;

import com.factory.system.common.web.ApiException;
import com.factory.system.order.OrderEntity;
import com.factory.system.order.OrderRepository;
import com.factory.system.production.ProductionFeedbackRepository;
import com.factory.system.production.ProductionTaskEntity;
import com.factory.system.production.ProductionTaskRepository;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 质检业务（R09 M：一次质检全合格；「记录检查结果」与「决定后续处理」职责分离，A12）。
 *
 * 流程与守卫（docs/state-and-quantity.md / 08 号规则 6）：
 * - 下发质检（仅 ADM）：生产任务须已完成反馈（FEEDBACK_DONE）；M 一任务一次质检（uk 兜底）；
 *   成功后订单 IN_PRODUCTION → PENDING_QC；
 * - 录入（仅 QC，且须已下发）：合格 + 不合格 = 检验量（400）；M 仅支持全合格（不合格 > 0 拒绝，
 *   部分合格/返工/报废属 F）；检验量不得超过任务量（可检量 = 任务有效产量）；
 * - PASS 决策（仅 ADM）：须已录入；重复决策 409（重复 PASS 不再增加放行量）；
 *   放行量 = 合格量（M 全合格即检验量），只有放行量可供给包装；成功后订单 PENDING_QC → QC_DONE。
 */
@Service
public class QcService {

    private final QcRecordRepository qcRecords;
    private final ProductionTaskRepository tasks;
    private final ProductionFeedbackRepository feedbacks;
    private final OrderRepository orders;

    private final com.factory.system.notification.NotificationService notificationService;

    public QcService(QcRecordRepository qcRecords, ProductionTaskRepository tasks,
                     ProductionFeedbackRepository feedbacks, OrderRepository orders,
                     com.factory.system.notification.NotificationService notificationService) {
        this.qcRecords = qcRecords;
        this.tasks = tasks;
        this.feedbacks = feedbacks;
        this.orders = orders;
        this.notificationService = notificationService;
    }

    public record DispatchRequest(UUID taskId, String note) {
    }

    public record InspectionRequest(Integer inspectedQuantity, Integer qualifiedQuantity,
                                    Integer unqualifiedQuantity, String note) {
    }

    public record DecisionRequest(String decision) {
    }

    public record QcView(UUID id, UUID taskId, String taskNo, UUID orderId, String orderNo,
                         Integer taskQuantity, Integer producedQuantity,
                         Integer inspectedQuantity, Integer qualifiedQuantity, Integer unqualifiedQuantity,
                         String decision, Integer releasedQuantity,
                         String status, UUID dispatchedBy, String dispatchedAt,
                         UUID inspectedBy, String inspectedAt, UUID decidedBy, String decidedAt,
                         String note) {
    }

    // ---------- 下发质检（ADM；A12 前提：管理员已下发） ----------

    @Transactional
    public QcView dispatch(DispatchRequest req, UUID actorId) {
        if (req.taskId() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "缺少生产任务");
        }
        ProductionTaskEntity task = tasks.findById(req.taskId()).orElse(null);
        if (task == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "生产任务不存在");
        }
        if (!"FEEDBACK_DONE".equals(task.getStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TASK_NOT_COMPLETED",
                    "生产任务未完成反馈，不能下发质检");
        }
        if (qcRecords.findByTaskId(task.getId()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "QC_ALREADY_DISPATCHED", "该任务已下发质检（M 一次质检）");
        }

        var entity = new QcRecordEntity();
        entity.setId(UUID.randomUUID());
        entity.setTaskId(task.getId());
        entity.setDecision("PENDING");
        entity.setReleasedQuantity(0);
        entity.setDispatchedBy(actorId);
        entity.setDispatchedAt(OffsetDateTime.now());
        entity.setNote(blankToNull(req.note()));
        qcRecords.save(entity);

        // 状态机：IN_PRODUCTION → PENDING_QC（由动作推导）
        OrderEntity order = orders.findById(task.getOrderId()).orElse(null);
        if (order != null) {
            order.setStatus("PENDING_QC");
            orders.save(order);
        }
        return toView(entity, task, order);
    }

    // ---------- 录入（QC；保存 ≠ 放行） ----------

    @Transactional
    public QcView recordInspection(UUID qcId, InspectionRequest req, UUID actorId) {
        if (req.inspectedQuantity() == null || req.inspectedQuantity() <= 0
                || req.qualifiedQuantity() == null || req.qualifiedQuantity() < 0
                || req.unqualifiedQuantity() == null || req.unqualifiedQuantity() < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "检验量须为正整数，合格/不合格量须为非负整数");
        }
        // 三者恒等式（A12：不等即拒）
        if (req.qualifiedQuantity() + req.unqualifiedQuantity() != req.inspectedQuantity()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "合格量 + 不合格量必须等于检验量");
        }
        // M 仅全合格（部分合格/返工/报废属 F，未选做不留旁路）
        if (req.unqualifiedQuantity() > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QC_PARTIAL_NOT_SUPPORTED",
                    "M 阶段仅支持全合格录入（不合格处置属选做范围）");
        }
        // 行级悲观锁：防并发重复录入
        QcRecordEntity qc = qcRecords.findWithLockById(qcId).orElse(null);
        if (qc == null) {
            // A12：未下发检验即录入 → 409（资源未建立）
            throw new ApiException(HttpStatus.CONFLICT, "QC_NOT_DISPATCHED", "该任务未下发质检");
        }
        if (qc.getInspectedQuantity() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "QC_ALREADY_RECORDED", "该质检已录入，不可重复覆盖");
        }
        ProductionTaskEntity task = tasks.findById(qc.getTaskId()).orElse(null);
        if (task == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "生产任务缺失");
        }
        // 可检量 = 任务有效产量（A12：超过可检量拒绝）
        int produced = feedbacks.sumQuantityByTaskId(task.getId());
        if (req.inspectedQuantity() > produced) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUANTITY_EXCEEDS_TASK",
                    "检验量超过可检量（有效产量 " + produced + "）");
        }

        qc.setInspectedQuantity(req.inspectedQuantity());
        qc.setQualifiedQuantity(req.qualifiedQuantity());
        qc.setUnqualifiedQuantity(req.unqualifiedQuantity());
        qc.setInspectedBy(actorId);
        qc.setInspectedAt(OffsetDateTime.now());
        if (blankToNull(req.note()) != null) {
            qc.setNote(blankToNull(req.note()));
        }
        qcRecords.save(qc);
        return toView(qc, task, orders.findById(task.getOrderId()).orElse(null));
    }

    // ---------- PASS 决策（ADM；放行量 = 合格量） ----------

    @Transactional
    public QcView decide(UUID qcId, DecisionRequest req, UUID actorId) {
        if (!"PASS".equalsIgnoreCase(req.decision() == null ? "" : req.decision().trim())) {
            // M 只支持 PASS（REWORK/SCRAP 属 F）
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "M 阶段仅支持 PASS 决策");
        }
        QcRecordEntity qc = qcRecords.findWithLockById(qcId).orElse(null);
        if (qc == null) {
            throw new ApiException(HttpStatus.CONFLICT, "QC_NOT_DISPATCHED", "该任务未下发质检");
        }
        if (qc.getInspectedQuantity() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QC_NOT_RECORDED",
                    "品控尚未录入检验结果，不能决策（录入与决策分离）");
        }
        // A12：重复 PASS 不再增加放行量
        if ("PASS".equals(qc.getDecision())) {
            throw new ApiException(HttpStatus.CONFLICT, "QC_ALREADY_DECIDED",
                    "该质检已 PASS 放行（放行量 " + qc.getReleasedQuantity() + "，不重复累加）");
        }

        qc.setDecision("PASS");
        qc.setReleasedQuantity(qc.getQualifiedQuantity());
        qc.setDecidedBy(actorId);
        qc.setDecidedAt(OffsetDateTime.now());
        qcRecords.save(qc);

        // 状态机：PENDING_QC → QC_DONE
        ProductionTaskEntity task = tasks.findById(qc.getTaskId()).orElse(null);
        OrderEntity order = task == null ? null : orders.findById(task.getOrderId()).orElse(null);
        if (order != null) {
            order.setStatus("QC_DONE");
            orders.save(order);
        }
        // R20：质检放行通知 ADMIN + LOGISTICS（与业务同事务；重放同键去重）
        notificationService.emit("QC_PASS", "QC_PASS:" + qc.getId(),
                "订单 " + (order != null ? order.getOrderNo() : qc.getTaskId())
                        + " 质检已放行，放行量 " + qc.getReleasedQuantity());
        return toView(qc, task, order);
    }

    // ---------- 查询 ----------

    public List<QcView> list() {
        return qcRecords.findAll(Sort.by(Sort.Direction.DESC, "dispatchedAt")).stream()
                .map(q -> {
                    var task = tasks.findById(q.getTaskId()).orElse(null);
                    return toView(q, task, task == null ? null : orders.findById(task.getOrderId()).orElse(null));
                })
                .toList();
    }

    public QcView detail(UUID qcId) {
        QcRecordEntity qc = qcRecords.findById(qcId).orElse(null);
        if (qc == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "质检单不存在");
        }
        var task = tasks.findById(qc.getTaskId()).orElse(null);
        return toView(qc, task, task == null ? null : orders.findById(task.getOrderId()).orElse(null));
    }

    /** 按任务查质检（M：一任务一条）。 */
    public QcView findByTask(UUID taskId) {
        QcRecordEntity qc = qcRecords.findByTaskId(taskId).orElse(null);
        if (qc == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "该任务未下发质检");
        }
        var task = tasks.findById(taskId).orElse(null);
        return toView(qc, task, task == null ? null : orders.findById(task.getOrderId()).orElse(null));
    }

    // ---------- 内部 ----------

    private QcView toView(QcRecordEntity e, ProductionTaskEntity task, OrderEntity order) {
        String status;
        if ("PASS".equals(e.getDecision())) {
            status = "PASSED";
        } else if (e.getInspectedQuantity() != null) {
            status = "RECORDED";
        } else {
            status = "PENDING_RECORD";
        }
        return new QcView(
                e.getId(), e.getTaskId(),
                task == null ? "-" : task.getTaskNo(),
                order == null ? null : order.getId(),
                order == null ? "-" : order.getOrderNo(),
                task == null ? null : task.getQuantity(),
                task == null ? null : feedbacks.sumQuantityByTaskId(e.getTaskId()),
                e.getInspectedQuantity(), e.getQualifiedQuantity(), e.getUnqualifiedQuantity(),
                e.getDecision(), e.getReleasedQuantity(), status,
                e.getDispatchedBy(), e.getDispatchedAt().toString(),
                e.getInspectedBy(), e.getInspectedAt() == null ? null : e.getInspectedAt().toString(),
                e.getDecidedBy(), e.getDecidedAt() == null ? null : e.getDecidedAt().toString(),
                e.getNote());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
