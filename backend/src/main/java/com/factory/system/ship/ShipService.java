package com.factory.system.ship;

import com.factory.system.common.web.ApiException;
import com.factory.system.idempotency.IdempotencyRequestEntity;
import com.factory.system.idempotency.IdempotencyRequestRepository;
import com.factory.system.order.OrderEntity;
import com.factory.system.order.OrderRepository;
import com.factory.system.production.ProductionTaskEntity;
import com.factory.system.production.ProductionTaskRepository;
import com.factory.system.qc.QcRecordEntity;
import com.factory.system.qc.QcRecordRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.UUID;

/**
 * 包装与发货业务（R10/R11，T2.5）。
 *
 * 闸门公式（docs/state-and-quantity.md；08_业务规则参考.md §7）：
 * - 可包装剩余 = 有效放行合格量 − 有效包装累计量（新的未放行质检数量不增加可包装量）；
 * - 可发货剩余 = 有效包装累计量 − 有效发货累计量；
 * - 应交剩余   = 订单产品数量 − 有效发货累计量；
 * - 发货本次量 ≤ min(可发货剩余, 应交剩余)，发货累计达应交量 → 订单 COMPLETED。
 *
 * 幂等（A15 步骤 3）：发货登记沿用 R25 约定——作用域 actor+operation+key，
 * 同键同体重放原结果（已完成订单的最后一笔同键重试仍返回原记录，累计不变）；
 * 同键异体 409 IDEMPOTENCY_CONFLICT。
 * 幂等命中判断在业务守卫之前：已完成后的同键重试可重放，普通新发货被闸门拒绝。
 */
@Service
public class ShipService {

    /** 发货登记操作名（幂等作用域第二段）。 */
    public static final String OPERATION_SHIPMENT_REGISTER = "shipment.register";

    private final OrderRepository orders;
    private final ProductionTaskRepository tasks;
    private final QcRecordRepository qcRecords;
    private final PackageRecordRepository packages;
    private final ShipmentRecordRepository shipments;
    private final IdempotencyRequestRepository idempotency;

    private final com.factory.system.notification.NotificationService notificationService;

    public ShipService(OrderRepository orders, ProductionTaskRepository tasks,
                       QcRecordRepository qcRecords, PackageRecordRepository packages,
                       ShipmentRecordRepository shipments, IdempotencyRequestRepository idempotency,
                       com.factory.system.notification.NotificationService notificationService) {
        this.orders = orders;
        this.tasks = tasks;
        this.qcRecords = qcRecords;
        this.packages = packages;
        this.shipments = shipments;
        this.idempotency = idempotency;
        this.notificationService = notificationService;
    }

    // ---------- 视图 ----------

    public record PackageView(UUID id, UUID orderId, Integer quantity, UUID packedBy,
                              String packedAt, String note, boolean replayed) {
    }

    public record ShipmentView(UUID id, UUID orderId, Integer quantity, UUID shippedBy,
                               String shippedAt, String note, Integer shippedAccumulated,
                               Integer orderQuantity, String orderStatus, boolean replayed) {
    }

    /** 物流汇总（后台与现场显示同一口径）。 */
    public record LogisticsView(UUID orderId, String orderNo, String status,
                                Integer orderQuantity,
                                Integer releasedQuantity, Integer packagedAccumulated,
                                Integer shippedAccumulated,
                                Integer packageRemaining, Integer shipRemaining,
                                Integer owedRemaining,
                                boolean packagingDispatched, boolean shippingTriggered) {
    }

    // ---------- R10：下发包装（ADM） ----------

    @Transactional
    public LogisticsView dispatchPackaging(UUID orderId) {
        OrderEntity order = orders.findWithLockById(orderId).orElse(null);
        if (order == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "订单不存在");
        }
        if (order.isPackagingDispatched()) {
            throw new ApiException(HttpStatus.CONFLICT, "PACKAGING_ALREADY_DISPATCHED", "包装已下发，不能重复下发");
        }
        if (!"QC_DONE".equals(order.getStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ORDER_STATE",
                    "质检未放行完成，不能下发包装（当前订单状态 " + order.getStatus() + "）");
        }
        if (effectiveReleased(order.getId()) <= 0) {
            throw new ApiException(HttpStatus.CONFLICT, "NO_RELEASED_QUANTITY", "无有效放行合格量，不能下发包装");
        }
        order.setPackagingDispatched(true);
        order.setStatus("PACKING");
        return summary(orderId);
    }

    // ---------- R10：包装登记（PACKING 角色；闸门：≤ 可包装剩余） ----------

    @Transactional
    public PackageView registerPackaging(UUID orderId, Integer quantity, UUID actorId, String note) {
        if (quantity == null || quantity <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "包装数量必须为正整数");
        }
        OrderEntity order = orders.findWithLockById(orderId).orElse(null);
        if (order == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "订单不存在");
        }
        if (!order.isPackagingDispatched()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PACKAGING_NOT_DISPATCHED", "包装未下发，不能登记包装");
        }
        if ("COMPLETED".equals(order.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_COMPLETED", "订单已完成，拒绝新增包装");
        }
        int released = effectiveReleased(order.getId());
        int packaged = packages.sumQuantityByOrderId(order.getId());
        if (packaged + quantity > released) {
            throw new ApiException(HttpStatus.CONFLICT, "QUANTITY_EXCEEDS_RELEASE",
                    "包装累计将超过有效放行量（已包 " + packaged + "，放行 " + released + "）；未放行质检数量不增加可包装量");
        }

        var entity = new PackageRecordEntity();
        entity.setId(UUID.randomUUID());
        entity.setOrderId(order.getId());
        entity.setQuantity(quantity);
        entity.setPackedBy(actorId);
        entity.setPackedAt(OffsetDateTime.now());
        entity.setNote(blankToNull(note));
        packages.save(entity);
        return new PackageView(entity.getId(), entity.getOrderId(), entity.getQuantity(),
                entity.getPackedBy(), entity.getPackedAt().toString(), entity.getNote(), false);
    }

    // ---------- R11：触发发货（ADM） ----------

    @Transactional
    public LogisticsView triggerShipping(UUID orderId) {
        OrderEntity order = orders.findWithLockById(orderId).orElse(null);
        if (order == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "订单不存在");
        }
        if (order.isShippingTriggered()) {
            throw new ApiException(HttpStatus.CONFLICT, "SHIPPING_ALREADY_TRIGGERED", "发货已触发，不能重复触发");
        }
        if (!order.isPackagingDispatched() || !"PACKING".equals(order.getStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ORDER_STATE",
                    "包装阶段未完成，不能触发发货（当前订单状态 " + order.getStatus() + "）");
        }
        if (packages.sumQuantityByOrderId(order.getId()) <= 0) {
            throw new ApiException(HttpStatus.CONFLICT, "NOTHING_PACKAGED", "尚无有效包装量，不能触发发货");
        }
        order.setShippingTriggered(true);
        order.setStatus("SHIPPING");
        return summary(orderId);
    }

    // ---------- R11：发货登记（LOGISTICS；幂等 + 双闸门） ----------

    @Transactional
    public ShipmentView registerShipment(UUID orderId, Integer quantity, String idemKey,
                                         UUID actorId, String note) {
        if (idemKey == null || idemKey.isBlank() || idemKey.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "缺少有效的幂等键 Idempotency-Key");
        }
        String key = idemKey.trim();
        String hash = shipmentHash(orderId, quantity, note);

        // 1) 幂等命中先于业务守卫：已完成订单的最后一笔同键重试可重放原结果
        var existing = idempotency.findByActorIdAndOperationAndIdemKey(actorId, OPERATION_SHIPMENT_REGISTER, key);
        if (existing.isPresent()) {
            return handleExisting(existing.get(), hash);
        }

        ShipmentRecordEntity shipment = createShipment(orderId, quantity, actorId, note);

        // 2) 幂等记录终态一次写入（与业务同事务；非自增主键 save 走 merge，之后不得改原对象）
        var request = new IdempotencyRequestEntity();
        request.setId(UUID.randomUUID());
        request.setActorId(actorId);
        request.setOperation(OPERATION_SHIPMENT_REGISTER);
        request.setIdemKey(key);
        request.setRequestHash(hash);
        request.setResultId(shipment.getId());
        request.setStatus("COMPLETED");
        request.setCreatedAt(OffsetDateTime.now());
        idempotency.save(request);

        OrderEntity order = orders.findById(orderId).orElse(null);
        int shipped = shipments.sumQuantityByOrderId(orderId);
        return toShipmentView(shipment, order, shipped, false);
    }

    private ShipmentView handleExisting(IdempotencyRequestEntity existing, String hash) {
        if (!existing.getRequestHash().equals(hash)) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT",
                    "幂等键已被不同输入占用：同键必须同体，请更换幂等键或修正请求");
        }
        if (!"COMPLETED".equals(existing.getStatus()) || existing.getResultId() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_IN_PROGRESS",
                    "该幂等键的请求正在处理中，请稍后查询，勿重复发起新意图");
        }
        ShipmentRecordEntity shipment = shipments.findById(existing.getResultId()).orElse(null);
        if (shipment == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "幂等结果缺失");
        }
        OrderEntity order = orders.findById(shipment.getOrderId()).orElse(null);
        int shipped = shipments.sumQuantityByOrderId(shipment.getOrderId());
        return toShipmentView(shipment, order, shipped, true);
    }

    /** 发货登记业务：行锁订单 → 双闸门 → 落库 → 足量推进 COMPLETED。 */
    private ShipmentRecordEntity createShipment(UUID orderId, Integer quantity, UUID actorId, String note) {
        if (quantity == null || quantity <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "发货数量必须为正整数");
        }
        OrderEntity order = orderId == null ? null : orders.findWithLockById(orderId).orElse(null);
        if (order == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "订单不存在");
        }
        if (!order.isShippingTriggered()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SHIPPING_NOT_TRIGGERED", "发货未触发，不能登记发货");
        }
        if ("COMPLETED".equals(order.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_COMPLETED", "订单已完成，拒绝普通发货");
        }
        int shipped = shipments.sumQuantityByOrderId(order.getId());
        int packaged = packages.sumQuantityByOrderId(order.getId());
        int shipRemaining = packaged - shipped;
        int owedRemaining = order.getQuantity() - shipped;
        int allowed = Math.min(shipRemaining, owedRemaining);
        if (quantity > allowed) {
            throw new ApiException(HttpStatus.CONFLICT, "QUANTITY_EXCEEDS_GATE",
                    "发货量超过闸门：可发货剩余 " + shipRemaining + "，应交剩余 " + owedRemaining
                            + "，本次最多 " + Math.max(allowed, 0));
        }

        var entity = new ShipmentRecordEntity();
        entity.setId(UUID.randomUUID());
        entity.setOrderId(order.getId());
        entity.setQuantity(quantity);
        entity.setShippedBy(actorId);
        entity.setShippedAt(OffsetDateTime.now());
        entity.setNote(blankToNull(note));
        shipments.save(entity);

        if (shipped + quantity >= order.getQuantity()) {
            order.setStatus("COMPLETED");
            // R20：订单完成通知 ADMIN（与业务同事务；重放同键去重）
            notificationService.emit("ORDER_COMPLETED", "ORDER_COMPLETED:" + order.getId(),
                    "订单 " + order.getOrderNo() + " 发货足量，已完成");
        }
        return entity;
    }

    // ---------- 汇总 ----------

    public LogisticsView summary(UUID orderId) {
        OrderEntity order = orders.findById(orderId).orElse(null);
        if (order == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "订单不存在");
        }
        int released = effectiveReleased(orderId);
        int packaged = packages.sumQuantityByOrderId(orderId);
        int shipped = shipments.sumQuantityByOrderId(orderId);
        return new LogisticsView(order.getId(), order.getOrderNo(), order.getStatus(),
                order.getQuantity(), released, packaged, shipped,
                Math.max(released - packaged, 0),
                Math.max(packaged - shipped, 0),
                Math.max(order.getQuantity() - shipped, 0),
                order.isPackagingDispatched(), order.isShippingTriggered());
    }

    /** 有效放行合格量：订单生产任务的 PASS 质检放行量之和（未放行/未决策不计）。 */
    private int effectiveReleased(UUID orderId) {
        ProductionTaskEntity task = tasks.findByOrderId(orderId).orElse(null);
        if (task == null) {
            return 0;
        }
        QcRecordEntity qc = qcRecords.findByTaskId(task.getId()).orElse(null);
        if (qc == null || !"PASS".equals(qc.getDecision()) || qc.getReleasedQuantity() == null) {
            return 0;
        }
        return qc.getReleasedQuantity();
    }

    private ShipmentView toShipmentView(ShipmentRecordEntity e, OrderEntity order,
                                        int shipped, boolean replayed) {
        return new ShipmentView(e.getId(), e.getOrderId(), e.getQuantity(), e.getShippedBy(),
                e.getShippedAt().toString(), e.getNote(), shipped,
                order == null ? null : order.getQuantity(),
                order == null ? null : order.getStatus(), replayed);
    }

    private String shipmentHash(UUID orderId, Integer quantity, String note) {
        String canonical = orderId + "|" + quantity + "|" + (note == null ? "" : note.trim());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
