package com.factory.system.production;

import com.factory.system.auth.Actor;
import com.factory.system.common.web.ApiException;
import com.factory.system.master.DepartmentEntity;
import com.factory.system.master.DepartmentRepository;
import com.factory.system.master.EmployeeEntity;
import com.factory.system.master.EmployeeRepository;
import com.factory.system.master.PartEntity;
import com.factory.system.master.PartRepository;
import com.factory.system.order.OrderEntity;
import com.factory.system.order.OrderRepository;
import com.factory.system.order.SequenceCounterEntity;
import com.factory.system.order.SequenceCounterRepository;
import com.factory.system.purchase.PurchaseOrderRepository;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * 生产业务（R07 生产下发与反馈 + R08 单价开关，M：单部门任务、一订单一任务、累计反馈受限）。
 *
 * 服务端守卫（docs/state-and-quantity.md / A10 / A02）：
 * - 下发仅 ADMIN；前提 = 订单采购全部到货（order.status == ARRIVED）；
 * - 员工必须属于目标部门且有效；M 一订单一生产任务（uk 兜底并发）；
 * - 反馈仅 PRODUCTION 本人部门；超出任务量 409；任务号 sequence_counter 行锁发号；
 * - R08 单价字段裁剪在服务端：ADM 恒可见；PRODUCTION 仅当该任务 price_visible 开启；
 *   LOG/QC/PACK 等其他角色任何响应均不含生产单价（成本不泄露）。
 */
@Service
public class ProductionService {

    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Shanghai");

    private final ProductionTaskRepository tasks;
    private final ProductionFeedbackRepository feedbacks;
    private final OrderRepository orders;
    private final PurchaseOrderRepository purchases;
    private final PartRepository parts;
    private final DepartmentRepository departments;
    private final EmployeeRepository employees;
    private final SequenceCounterRepository counters;

    public ProductionService(ProductionTaskRepository tasks, ProductionFeedbackRepository feedbacks,
                             OrderRepository orders, PurchaseOrderRepository purchases, PartRepository parts,
                             DepartmentRepository departments, EmployeeRepository employees,
                             SequenceCounterRepository counters) {
        this.tasks = tasks;
        this.feedbacks = feedbacks;
        this.orders = orders;
        this.purchases = purchases;
        this.parts = parts;
        this.departments = departments;
        this.employees = employees;
        this.counters = counters;
    }

    public record CreateTaskRequest(UUID orderId, String process, UUID departmentId, UUID employeeId,
                                    Integer quantity, BigDecimal unitPrice, LocalDate dueDate,
                                    Boolean priceVisible) {
    }

    public record FeedbackRequest(Integer quantity, String note) {
    }

    /**
     * 任务视图。unitPrice 为可空字段：按 R08 规则对无权角色置 null（服务端裁剪，前端仅做展示）。
     */
    public record TaskView(UUID id, String taskNo, UUID orderId, String orderNo,
                           UUID partId, String partNo, String partName,
                           String process, UUID departmentId, String departmentName,
                           UUID employeeId, String employeeName,
                           Integer quantity, BigDecimal unitPrice, Boolean priceVisible,
                           LocalDate dueDate, String status,
                           Integer feedbackAccumulated, UUID createdBy, String createdAt) {
    }

    public record FeedbackView(UUID id, UUID taskId, Integer quantity, UUID producedBy,
                               String producedAt, String note,
                               Integer feedbackAccumulated, Integer taskQuantity, String taskStatus) {
    }

    // ---------- 下发（A10 步骤 1：ADM 下发；前提采购全部到货） ----------

    @Transactional
    public TaskView create(CreateTaskRequest req, UUID actorId) {
        if (req.process() == null || req.process().isBlank() || req.process().trim().length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "工艺不能为空且不超过 128 字");
        }
        if (req.quantity() == null || req.quantity() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "数量必须为正整数");
        }
        if (req.unitPrice() == null || req.unitPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "单价必须为非负数");
        }
        if (req.unitPrice().stripTrailingZeros().scale() > 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "单价最多两位小数");
        }
        if (req.dueDate() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "交期不能为空");
        }
        // 订单守卫：存在 + 采购全部到货（M：不要求部分到货开工）。
        // 注意口径：订单状态在下发前仍为 PURCHASING；"采购全部到货"以采购单状态 ARRIVED 判定
        // （docs/state-and-quantity.md：PURCHASING → IN_PRODUCTION 的必要条件）。
        OrderEntity order = req.orderId() == null ? null : orders.findById(req.orderId()).orElse(null);
        if (order == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "订单不存在");
        }
        var purchase = purchases.findByOrderId(order.getId()).orElse(null);
        if (purchase == null || !"ARRIVED".equals(purchase.getStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ORDER_NOT_ARRIVED",
                    "采购未全部到货，不能下发生产");
        }
        // 数量锁定（2026-12-19）：生产数量必须与订单数量一一对应
        if (!req.quantity().equals(order.getQuantity())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUANTITY_MISMATCH",
                    "生产数量必须与订单数量一致（订单 " + order.getQuantity() + " 件），不允许修改");
        }
        // M：一订单一生产任务
        if (tasks.findByOrderId(order.getId()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "PRODUCTION_TASK_EXISTS", "该订单已存在生产任务");
        }
        // 部门守卫：存在且启用
        DepartmentEntity department = req.departmentId() == null ? null
                : departments.findById(req.departmentId()).orElse(null);
        if (department == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "部门不存在");
        }
        if (!department.isActive()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "部门已停用");
        }
        // 员工守卫：存在、启用、属于目标部门（R07：员工属于目标部门且有效）
        EmployeeEntity employee = req.employeeId() == null ? null
                : employees.findById(req.employeeId()).orElse(null);
        if (employee == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "员工不存在");
        }
        if (!employee.isActive()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "员工已停用");
        }
        if (!employee.getDepartmentId().equals(department.getId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPLOYEE_DEPARTMENT_MISMATCH",
                    "员工不属于目标部门");
        }

        var entity = new ProductionTaskEntity();
        entity.setId(UUID.randomUUID());
        entity.setTaskNo(nextTaskNo());
        entity.setOrderId(order.getId());
        entity.setPartId(order.getPartId());
        entity.setProcess(req.process().trim());
        entity.setDepartmentId(department.getId());
        entity.setEmployeeId(employee.getId());
        entity.setQuantity(req.quantity());
        entity.setUnitPrice(req.unitPrice());
        entity.setPriceVisible(req.priceVisible() != null && req.priceVisible());
        entity.setDueDate(req.dueDate());
        entity.setStatus("PENDING_FEEDBACK");
        entity.setCreatedBy(actorId);
        entity.setCreatedAt(OffsetDateTime.now());
        tasks.save(entity);

        // 状态机：ARRIVED → IN_PRODUCTION（由动作推导，无通用 PATCH）
        order.setStatus("IN_PRODUCTION");
        orders.save(order);

        return toView(entity, "ADMIN", null);
    }

    // ---------- 反馈（A10：本部门反馈，累计 ≤ 任务量） ----------

    @Transactional
    public FeedbackView feedback(UUID taskId, FeedbackRequest req, Actor actor) {
        if (req.quantity() == null || req.quantity() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "反馈数量必须为正整数");
        }
        // 生产角色部门归属：来自服务端员工档案（A02：不用 body 冒充）
        EmployeeEntity employee = employees.findByAdminUserId(actor.userId()).orElse(null);
        if (employee == null || !employee.isActive()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "当前账号未绑定有效员工档案，无生产反馈权限");
        }
        // 行级悲观锁：防两个反馈并发通过累计校验
        ProductionTaskEntity task = tasks.findWithLockById(taskId).orElse(null);
        if (task == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "生产任务不存在");
        }
        // 跨部门 403（A02 步骤 1：PRO-B 反馈任务 A）
        if (!employee.getDepartmentId().equals(task.getDepartmentId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "该任务不属于本部门");
        }
        if ("FEEDBACK_DONE".equals(task.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "TASK_ALREADY_COMPLETED", "该生产任务已完成反馈");
        }
        int accumulated = feedbacks.sumQuantityByTaskId(task.getId());
        if (accumulated + req.quantity() > task.getQuantity()) {
            // M：超出任务量直接拒绝（F 才有管理员授权超产）
            throw new ApiException(HttpStatus.CONFLICT, "QUANTITY_EXCEEDS_TASK",
                    "反馈累计将超过任务量（已完成 " + accumulated + "，任务 " + task.getQuantity() + "）");
        }

        var entity = new ProductionFeedbackEntity();
        entity.setId(UUID.randomUUID());
        entity.setTaskId(task.getId());
        entity.setQuantity(req.quantity());
        entity.setProducedBy(actor.userId());
        entity.setProducedAt(OffsetDateTime.now());
        entity.setNote(blankToNull(req.note()));
        feedbacks.save(entity);

        if (accumulated + req.quantity() >= task.getQuantity()) {
            task.setStatus("FEEDBACK_DONE");
        }
        return new FeedbackView(entity.getId(), task.getId(), entity.getQuantity(),
                entity.getProducedBy(), entity.getProducedAt().toString(), entity.getNote(),
                accumulated + req.quantity(), task.getQuantity(), task.getStatus());
    }

    // ---------- R08 单价开关（A02 步骤 3：ADM 开启后仅出现获准工艺价） ----------

    @Transactional
    public TaskView setPriceVisible(UUID taskId, boolean visible, Actor actor) {
        ProductionTaskEntity task = tasks.findById(taskId).orElse(null);
        if (task == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "生产任务不存在");
        }
        task.setPriceVisible(visible);
        tasks.save(task);
        return toView(task, actor.role(), departmentIdOf(actor));
    }

    // ---------- 查询（R08 字段裁剪 + PRODUCTION 部门资源范围） ----------

    public TaskView detail(UUID taskId, Actor actor) {
        ProductionTaskEntity task = tasks.findById(taskId).orElse(null);
        if (task == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "生产任务不存在");
        }
        UUID actorDept = departmentIdOf(actor);
        if ("PRODUCTION".equals(actor.role())) {
            if (actorDept == null || !actorDept.equals(task.getDepartmentId())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "该任务不属于本部门");
            }
        }
        return toView(task, actor.role(), actorDept);
    }

    public List<TaskView> list(Actor actor) {
        UUID actorDept = departmentIdOf(actor);
        var all = tasks.findAll(Sort.by(Sort.Direction.DESC, "createdAt"));
        return all.stream()
                .filter(t -> !"PRODUCTION".equals(actor.role())
                        || (actorDept != null && actorDept.equals(t.getDepartmentId())))
                .map(t -> toView(t, actor.role(), actorDept))
                .toList();
    }

    public List<FeedbackView> listFeedbacks(UUID taskId, Actor actor) {
        ProductionTaskEntity task = tasks.findById(taskId).orElse(null);
        if (task == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "生产任务不存在");
        }
        if ("PRODUCTION".equals(actor.role())) {
            UUID actorDept = departmentIdOf(actor);
            if (actorDept == null || !actorDept.equals(task.getDepartmentId())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "该任务不属于本部门");
            }
        }
        return feedbacks.findAll(Sort.by(Sort.Direction.ASC, "producedAt")).stream()
                .filter(f -> f.getTaskId().equals(taskId))
                .map(f -> new FeedbackView(f.getId(), f.getTaskId(), f.getQuantity(),
                        f.getProducedBy(), f.getProducedAt().toString(), f.getNote(),
                        feedbacks.sumQuantityByTaskId(taskId), task.getQuantity(), task.getStatus()))
                .toList();
    }

    // ---------- 内部 ----------

    private UUID departmentIdOf(Actor actor) {
        if (!"PRODUCTION".equals(actor.role())) {
            return null;
        }
        return employees.findByAdminUserId(actor.userId())
                .filter(EmployeeEntity::isActive)
                .map(EmployeeEntity::getDepartmentId)
                .orElse(null);
    }

    /** R08 单价裁剪：ADM 恒可见；PRODUCTION 仅当任务开关开启；其他角色永不见。 */
    private BigDecimal priceFor(String role, UUID actorDept, ProductionTaskEntity task) {
        if ("ADMIN".equals(role)) {
            return task.getUnitPrice();
        }
        if ("PRODUCTION".equals(role) && actorDept != null && actorDept.equals(task.getDepartmentId())
                && task.isPriceVisible()) {
            return task.getUnitPrice();
        }
        return null;
    }

    private TaskView toView(ProductionTaskEntity e, String role, UUID actorDept) {
        OrderEntity order = orders.findById(e.getOrderId()).orElse(null);
        PartEntity part = parts.findById(e.getPartId()).orElse(null);
        DepartmentEntity department = departments.findById(e.getDepartmentId()).orElse(null);
        EmployeeEntity employee = employees.findById(e.getEmployeeId()).orElse(null);
        return new TaskView(
                e.getId(), e.getTaskNo(),
                e.getOrderId(), order == null ? "-" : order.getOrderNo(),
                e.getPartId(), part == null ? "-" : part.getPartNo(), part == null ? "-" : part.getName(),
                e.getProcess(),
                e.getDepartmentId(), department == null ? "-" : department.getName(),
                e.getEmployeeId(), employee == null ? "-" : employee.getName(),
                e.getQuantity(), priceFor(role, actorDept, e), e.isPriceVisible(),
                e.getDueDate(), e.getStatus(),
                feedbacks.sumQuantityByTaskId(e.getId()),
                e.getCreatedBy(), e.getCreatedAt().toString());
    }

    /** 唯一任务号：PT-yyyymmdd-0001；行级悲观锁串行取号（与订单/采购同模式）。 */
    private String nextTaskNo() {
        var counter = counters.findWithLockByName("production_no")
                .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "序列未初始化"));
        long next = counter.getCurrentValue() + 1;
        counter.setCurrentValue(next);
        counters.save(counter);
        return "PT-" + LocalDate.now(BIZ_ZONE).format(NO_DATE) + "-" + String.format("%04d", next);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
