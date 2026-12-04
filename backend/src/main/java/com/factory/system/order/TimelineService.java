package com.factory.system.order;

import com.factory.system.arrival.ArrivalRecordEntity;
import com.factory.system.arrival.ArrivalRecordRepository;
import com.factory.system.auth.AdminUserEntity;
import com.factory.system.auth.AdminUserRepository;
import com.factory.system.production.ProductionFeedbackRepository;
import com.factory.system.production.ProductionTaskRepository;
import com.factory.system.purchase.PurchaseOrderRepository;
import com.factory.system.qc.QcRecordEntity;
import com.factory.system.qc.QcRecordRepository;
import com.factory.system.ship.PackageRecordRepository;
import com.factory.system.ship.ShipmentRecordRepository;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * R16 订单时间线：后端事件聚合（操作者/时间/数量），真实数据投影，不造数。
 * 口径（PRD A23）：
 * - 事件全部来源于落库记录（订单/采购/到货/生产/质检/包装/发货），只读；
 * - 包装下发/发货触发标记（orders.packaging_dispatched/shipping_triggered）无独立时间戳，
 *   不作为独立事件（前端状态列已有体现），时间线只展示有真实时间的动作；
 * - 订单完成由发货累计 ≥ 订单量推导（取最后一条发货时间），非客户端点亮；
 * - 状态推进禁用 PATCH（系统无通用 PATCH 端点，前端无点亮入口）。
 */
@Service
public class TimelineService {

    private final OrderRepository orders;
    private final PurchaseOrderRepository purchaseOrders;
    private final ArrivalRecordRepository arrivals;
    private final ProductionTaskRepository tasks;
    private final ProductionFeedbackRepository feedbacks;
    private final QcRecordRepository qcRecords;
    private final PackageRecordRepository packages;
    private final ShipmentRecordRepository shipments;
    private final AdminUserRepository users;

    private final Map<UUID, String> usernameCache = new ConcurrentHashMap<>();

    public TimelineService(OrderRepository orders,
                           PurchaseOrderRepository purchaseOrders,
                           ArrivalRecordRepository arrivals,
                           ProductionTaskRepository tasks,
                           ProductionFeedbackRepository feedbacks,
                           QcRecordRepository qcRecords,
                           PackageRecordRepository packages,
                           ShipmentRecordRepository shipments,
                           AdminUserRepository users) {
        this.orders = orders;
        this.purchaseOrders = purchaseOrders;
        this.arrivals = arrivals;
        this.tasks = tasks;
        this.feedbacks = feedbacks;
        this.qcRecords = qcRecords;
        this.packages = packages;
        this.shipments = shipments;
        this.users = users;
    }

    public record TimelineEvent(OffsetDateTime at, String actor, String event,
                                Integer quantity, String note) {
    }

    public Map<String, Object> timeline(UUID orderId) {
        OrderEntity order = orders.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("订单不存在"));

        List<TimelineEvent> events = new ArrayList<>();

        events.add(new TimelineEvent(order.getCreatedAt(), username(order.getCreatedBy()),
                "ORDER_CREATED", order.getQuantity(), order.getOrderNo()));

        purchaseOrders.findByOrderId(orderId).ifPresent(po -> {
            events.add(new TimelineEvent(po.getCreatedAt(), username(po.getCreatedBy()),
                    "PURCHASE_CREATED", po.getQuantity(), po.getPurchaseNo()));
            for (ArrivalRecordEntity a : arrivals.findByPurchaseOrderIdOrderByArrivedAtAscIdAsc(po.getId())) {
                events.add(new TimelineEvent(a.getArrivedAt(), username(a.getArrivedBy()),
                        "ARRIVAL_RECORDED", a.getQuantity(), null));
            }
        });

        tasks.findByOrderId(orderId).ifPresent(task -> {
            events.add(new TimelineEvent(task.getCreatedAt(), username(task.getCreatedBy()),
                    "PRODUCTION_DISPATCHED", task.getQuantity(), task.getProcess()));
            feedbacks.findByTaskIdOrderByProducedAtAscIdAsc(task.getId()).forEach(f ->
                    events.add(new TimelineEvent(f.getProducedAt(), username(f.getProducedBy()),
                            "PRODUCTION_FEEDBACK", f.getQuantity(), f.getNote())));
            qcRecords.findByTaskId(task.getId()).ifPresent(qc -> appendQcEvents(events, qc));
        });

        packages.findByOrderIdOrderByPackedAtAscIdAsc(orderId).forEach(p ->
                events.add(new TimelineEvent(p.getPackedAt(), username(p.getPackedBy()),
                        "PACKAGING_RECORDED", p.getQuantity(), p.getNote())));

        int shipped = 0;
        OffsetDateTime lastAt = null;
        String lastActor = null;
        for (var s : shipments.findByOrderIdOrderByShippedAtAscIdAsc(orderId)) {
            events.add(new TimelineEvent(s.getShippedAt(), username(s.getShippedBy()),
                    "SHIPMENT_RECORDED", s.getQuantity(), s.getNote()));
            shipped += s.getQuantity();
            lastAt = s.getShippedAt();
            lastActor = username(s.getShippedBy());
        }
        // 订单完成：由真实发货累计推导（A23：前端不可点亮流程）
        if (lastAt != null && shipped >= order.getQuantity()) {
            events.add(new TimelineEvent(lastAt, lastActor, "ORDER_COMPLETED",
                    shipped, "发货累计达订单量，自动完成"));
        }

        events.sort(Comparator.comparing(TimelineEvent::at));
        return Map.of("orderId", orderId, "orderNo", order.getOrderNo(),
                "orderStatus", order.getStatus(), "events", events);
    }

    private void appendQcEvents(List<TimelineEvent> events, QcRecordEntity qc) {
        if (qc.getDispatchedAt() != null) {
            events.add(new TimelineEvent(qc.getDispatchedAt(), username(qc.getDispatchedBy()),
                    "QC_DISPATCHED", null, null));
        }
        if (qc.getInspectedAt() != null) {
            events.add(new TimelineEvent(qc.getInspectedAt(), username(qc.getInspectedBy()),
                    "QC_RECORDED", qc.getInspectedQuantity(),
                    "合格 " + qc.getQualifiedQuantity() + " / 不合格 " + qc.getUnqualifiedQuantity()));
        }
        if (qc.getDecidedAt() != null) {
            events.add(new TimelineEvent(qc.getDecidedAt(), username(qc.getDecidedBy()),
                    "QC_" + qc.getDecision(), qc.getReleasedQuantity(), null));
        }
    }

    private String username(UUID userId) {
        if (userId == null) return "—";
        return usernameCache.computeIfAbsent(userId, id ->
                users.findById(id).map(AdminUserEntity::getUsername).orElse("—"));
    }
}
