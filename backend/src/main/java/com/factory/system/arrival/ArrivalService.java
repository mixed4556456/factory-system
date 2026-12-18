package com.factory.system.arrival;

import com.factory.system.common.web.ApiException;
import com.factory.system.idempotency.IdempotencyRequestEntity;
import com.factory.system.idempotency.IdempotencyRequestRepository;
import com.factory.system.purchase.PurchaseOrderEntity;
import com.factory.system.purchase.PurchaseOrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * 到货业务（R05，M：一次有效到货；R25：全项目第一个幂等入口）。
 *
 * 幂等约定（docs/api-contract.md / 03 号规范）：
 * - 作用域 actor+operation+key（uk_idempotency 联合唯一）；
 * - 规范化请求摘要（采购单 ID + 数量 + 备注）绑定输入；
 * - 同键同体：重放原业务结果（原记录 ID 不变，不重复计累计）；
 * - 同键异体：409 IDEMPOTENCY_CONFLICT，不悄悄重放旧成功；
 * - 并发同键：数据库唯一约束兜底，只产生一次业务影响；
 * - 成功结果与业务同事务保存；业务校验失败全部回滚（同键可修正后重试）。
 *
 * 到货守卫（A07）：
 * - 仅 LOGISTICS 可登记（控制器守卫）；
 * - 数量正整数；累计 + 本次 ≤ 采购量（行锁读取采购单防并发超量）；
 * - 累计达到采购量时采购单状态 PENDING_ARRIVAL → ARRIVED。
 */
@Service
public class ArrivalService {

    /** 到货登记操作名（幂等作用域第二段）。 */
    public static final String OPERATION_ARRIVAL_REGISTER = "arrival.register";

    private final ArrivalRecordRepository arrivals;
    private final PurchaseOrderRepository purchases;
    private final IdempotencyRequestRepository idempotency;
    private final com.factory.system.order.OrderRepository orders;

    public ArrivalService(ArrivalRecordRepository arrivals, PurchaseOrderRepository purchases,
                          IdempotencyRequestRepository idempotency,
                          com.factory.system.order.OrderRepository orders) {
        this.arrivals = arrivals;
        this.purchases = purchases;
        this.idempotency = idempotency;
        this.orders = orders;
    }

    public record RegisterArrivalRequest(UUID purchaseOrderId, Integer quantity, String note) {
    }

    public record ArrivalView(UUID id, UUID purchaseOrderId, String purchaseNo,
                              Integer quantity, UUID arrivedBy, String arrivedAt, String note,
                              Integer arrivalAccumulated, Integer purchaseQuantity,
                              String purchaseStatus, boolean replayed) {
    }

    @Transactional
    public ArrivalView register(RegisterArrivalRequest req, String idemKey, UUID actorId) {
        // 幂等键由控制器强制；此处防御性校验
        if (idemKey == null || idemKey.isBlank() || idemKey.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "缺少有效的幂等键 Idempotency-Key");
        }
        String key = idemKey.trim();
        String hash = requestHash(req);

        // 1) 先查同键记录（同事务读，命中即不放行新业务）
        var existing = idempotency.findByActorIdAndOperationAndIdemKey(actorId, OPERATION_ARRIVAL_REGISTER, key);
        if (existing.isPresent()) {
            return handleExisting(existing.get(), hash);
        }

        // 2) 业务守卫（失败抛异常 → 整个事务回滚，幂等记录也不落库，同键可修正后重试）
        ArrivalRecordEntity arrival = createArrival(req, actorId);

        // 3) 登记幂等记录（业务守卫已通过；直接以终态写入，与业务同事务落库。
        //    注意：JPA 对非自增主键的 save() 走 merge()，save 之后再改原对象不会持久化！）
        var request = new IdempotencyRequestEntity();
        request.setId(UUID.randomUUID());
        request.setActorId(actorId);
        request.setOperation(OPERATION_ARRIVAL_REGISTER);
        request.setIdemKey(key);
        request.setRequestHash(hash);
        request.setResultId(arrival.getId());
        request.setStatus("COMPLETED");
        request.setCreatedAt(OffsetDateTime.now());
        idempotency.save(request);

        PurchaseOrderEntity purchase = purchases.findById(req.purchaseOrderId()).orElse(null);
        return toView(arrival, purchase, false);
    }

    /** 同键命中：同体重放原结果；异体 409；进行中 409。 */
    private ArrivalView handleExisting(IdempotencyRequestEntity existing, String hash) {
        if (!existing.getRequestHash().equals(hash)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                    "幂等键已被不同输入占用：同键必须同体，请更换幂等键或修正请求");
        }
        if (!"COMPLETED".equals(existing.getStatus()) || existing.getResultId() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS",
                    "该幂等键的请求正在处理中，请稍后查询，勿重复发起新意图");
        }
        ArrivalRecordEntity arrival = arrivals.findById(existing.getResultId()).orElse(null);
        if (arrival == null) {
            // 理论上同事务保存不会出现；防御性处理
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "幂等结果缺失");
        }
        PurchaseOrderEntity purchase = purchases.findById(arrival.getPurchaseOrderId()).orElse(null);
        return toView(arrival, purchase, true);
    }

    /** 到货登记业务：行锁采购单 → 守卫 → 落库 → 累计满推进 ARRIVED。 */
    private ArrivalRecordEntity createArrival(RegisterArrivalRequest req, UUID actorId) {
        if (req.quantity() == null || req.quantity() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "到货数量必须为正整数");
        }
        // 行级悲观锁读取采购单：防两个不同键的并发到货同时通过累计校验
        PurchaseOrderEntity purchase = req.purchaseOrderId() == null ? null
                : purchases.findWithLockById(req.purchaseOrderId()).orElse(null);
        if (purchase == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "采购单不存在");
        }
        if ("ARRIVED".equals(purchase.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "PURCHASE_ALREADY_ARRIVED", "该采购单已完成到货");
        }
        int accumulated = arrivals.sumQuantityByPurchaseOrderId(purchase.getId());
        if (accumulated + req.quantity() > purchase.getQuantity()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUANTITY_EXCEEDS_PURCHASE",
                    "到货累计将超过采购量（已到 " + accumulated + "，采购 " + purchase.getQuantity() + "）");
        }

        var entity = new ArrivalRecordEntity();
        entity.setId(UUID.randomUUID());
        entity.setPurchaseOrderId(purchase.getId());
        entity.setQuantity(req.quantity());
        entity.setArrivedBy(actorId);
        entity.setArrivedAt(OffsetDateTime.now());
        entity.setNote(blankToNull(req.note()));
        arrivals.save(entity);

        // 累计达到采购量 → 推进状态（M：一次有效到货即满；F 部分到货时保持待到货）
        if (accumulated + req.quantity() >= purchase.getQuantity()) {
            purchase.setStatus("ARRIVED");
            // 状态流转（2026-12-19 补齐）：全部到货后订单进入“待生产”
            orders.findById(purchase.getOrderId()).ifPresent(order -> {
                if ("PURCHASING".equals(order.getStatus())) {
                    order.setStatus("PENDING_PRODUCTION");
                    orders.save(order);
                }
            });
        }
        return entity;
    }

    public List<ArrivalRecordEntity> listByPurchase(UUID purchaseOrderId) {
        return arrivals.findAll(Sort.by(Sort.Direction.ASC, "arrivedAt")).stream()
                .filter(a -> a.getPurchaseOrderId().equals(purchaseOrderId))
                .toList();
    }

    public List<ArrivalRecordEntity> listAll() {
        return arrivals.findAll(Sort.by(Sort.Direction.DESC, "arrivedAt"));
    }

    /** 规范化请求摘要：绑定资源 ID 与业务字段（R25 输入绑定）。 */
    private static String requestHash(RegisterArrivalRequest req) {
        String normalized = OPERATION_ARRIVAL_REGISTER
                + "|" + (req.purchaseOrderId() == null ? "" : req.purchaseOrderId())
                + "|" + (req.quantity() == null ? "" : req.quantity())
                + "|" + (req.note() == null ? "" : req.note().trim());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private ArrivalView toView(ArrivalRecordEntity e, PurchaseOrderEntity purchase, boolean replayed) {
        int accumulated = arrivals.sumQuantityByPurchaseOrderId(e.getPurchaseOrderId());
        return new ArrivalView(
                e.getId(), e.getPurchaseOrderId(),
                purchase == null ? "-" : purchase.getPurchaseNo(),
                e.getQuantity(), e.getArrivedBy(), e.getArrivedAt().toString(), e.getNote(),
                accumulated,
                purchase == null ? null : purchase.getQuantity(),
                purchase == null ? null : purchase.getStatus(),
                replayed);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
