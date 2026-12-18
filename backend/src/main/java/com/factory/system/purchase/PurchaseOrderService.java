package com.factory.system.purchase;

import com.factory.system.common.web.ApiException;
import com.factory.system.master.PartEntity;
import com.factory.system.master.PartRepository;
import com.factory.system.master.SupplierEntity;
import com.factory.system.master.SupplierRepository;
import com.factory.system.order.OrderEntity;
import com.factory.system.order.OrderRepository;
import com.factory.system.order.SequenceCounterEntity;
import com.factory.system.order.SequenceCounterRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * 采购业务（R04，M：一订单一采购单、单配件、手选供应商、无电镀）。
 *
 * 服务端守卫（docs/state-and-quantity.md）：
 * - 仅 ADMIN 可创建（A06）；订单、供应商、配件必须存在；
 * - 订单不得已有采购单（一单一采购单，uk 约束兜底并发）；
 * - 数量正整数；单价非负、最多两位小数；
 * - 采购单号 sequence_counter 行级悲观锁生成，并发安全。
 * 状态机：PENDING_ARRIVAL →（R05 到货）ARRIVED。
 */
@Service
public class PurchaseOrderService {

    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int MAX_PAGE_SIZE = 100;

    private final PurchaseOrderRepository purchases;
    private final OrderRepository orders;
    private final SupplierRepository suppliers;
    private final PartRepository parts;
    private final SequenceCounterRepository counters;

    public PurchaseOrderService(PurchaseOrderRepository purchases, OrderRepository orders,
                                SupplierRepository suppliers, PartRepository parts,
                                SequenceCounterRepository counters) {
        this.purchases = purchases;
        this.orders = orders;
        this.suppliers = suppliers;
        this.parts = parts;
        this.counters = counters;
    }

    public record CreatePurchaseRequest(UUID orderId, UUID supplierId, UUID partId,
                                        Integer quantity, BigDecimal unitPrice, String note) {
    }

    public record PurchaseView(UUID id, String purchaseNo, UUID orderId, String orderNo,
                               UUID supplierId, String supplierName,
                               UUID partId, String partNo, String partName,
                               Integer quantity, BigDecimal unitPrice, BigDecimal totalAmount,
                               String note, String status, UUID createdBy, String createdAt) {
    }

    @Transactional
    public PurchaseView create(CreatePurchaseRequest req, UUID actorId) {
        // 数量守卫：正整数
        if (req.quantity() == null || req.quantity() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "数量必须为正整数");
        }
        // 价格守卫：非负、最多两位小数
        if (req.unitPrice() == null || req.unitPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "单价必须为非负数");
        }
        if (req.unitPrice().stripTrailingZeros().scale() > 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "单价最多两位小数");
        }
        // 订单守卫：存在
        OrderEntity order = req.orderId() == null ? null : orders.findById(req.orderId()).orElse(null);
        if (order == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "订单不存在");
        }
        // 一订单一采购单（M）：已有关联采购单则拒绝
        if (purchases.findByOrderId(order.getId()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_ALREADY_PURCHASED", "该订单已存在采购单");
        }
        // 数量锁定（2026-12-19）：采购数量必须与订单数量一一对应，不给修改
        if (!req.quantity().equals(order.getQuantity())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUANTITY_MISMATCH",
                    "采购数量必须与订单数量一致（订单 " + order.getQuantity() + " 件），不允许修改");
        }
        // 产品类型锁定（2026-12-19）：采购配件必须与订单配件一致，不给修改
        if (!req.partId().equals(order.getPartId())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PART_MISMATCH",
                    "采购配件必须与订单配件一致，不允许修改");
        }
        // 供应商守卫：存在且启用
        SupplierEntity supplier = req.supplierId() == null ? null : suppliers.findById(req.supplierId()).orElse(null);
        if (supplier == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "供应商不存在");
        }
        if (!supplier.isActive()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "供应商已停用");
        }
        // 配件守卫：存在且启用
        PartEntity part = req.partId() == null ? null : parts.findById(req.partId()).orElse(null);
        if (part == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "配件不存在");
        }
        if (!part.isActive()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "配件已停用");
        }

        var entity = new PurchaseOrderEntity();
        entity.setId(UUID.randomUUID());
        entity.setPurchaseNo(nextPurchaseNo());
        entity.setOrderId(order.getId());
        entity.setSupplierId(supplier.getId());
        entity.setPartId(part.getId());
        entity.setQuantity(req.quantity());
        entity.setUnitPrice(req.unitPrice());
        entity.setNote(blankToNull(req.note()));
        entity.setStatus("PENDING_ARRIVAL");
        entity.setCreatedBy(actorId);
        entity.setCreatedAt(OffsetDateTime.now());
        purchases.save(entity);
        // 状态流转：建单后订单进入采购中（2026-12-19 补齐，此前一直停留在待采购）
        if ("PENDING_PURCHASE".equals(order.getStatus())) {
            order.setStatus("PURCHASING");
            orders.save(order);
        }
        return toView(entity, order, supplier, part);
    }

    public Page<PurchaseView> list(String keyword, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        var pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<PurchaseOrderEntity> result;
        if (keyword != null && !keyword.isBlank()) {
            result = purchases.searchByPurchaseNoPrefix(keyword.trim(), pageable);
        } else {
            result = purchases.findAll(pageable);
        }
        return result.map(this::toView);
    }

    public PurchaseView detail(UUID id) {
        PurchaseOrderEntity entity = purchases.findById(id).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "采购单不存在"));
        return toView(entity);
    }

    /** 唯一采购单号：PO-yyyymmdd-0001；行级悲观锁串行取号（与订单同模式）。 */
    private String nextPurchaseNo() {
        var counter = counters.findWithLockByName("purchase_no")
                .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "序列未初始化"));
        long next = counter.getCurrentValue() + 1;
        counter.setCurrentValue(next);
        counters.save(counter);
        return "PO-" + LocalDate.now(BIZ_ZONE).format(NO_DATE) + "-" + String.format("%04d", next);
    }

    private PurchaseView toView(PurchaseOrderEntity e) {
        OrderEntity order = orders.findById(e.getOrderId()).orElse(null);
        SupplierEntity supplier = suppliers.findById(e.getSupplierId()).orElse(null);
        PartEntity part = parts.findById(e.getPartId()).orElse(null);
        return toView(e, order, supplier, part);
    }

    private PurchaseView toView(PurchaseOrderEntity e, OrderEntity order,
                                SupplierEntity supplier, PartEntity part) {
        BigDecimal total = e.getUnitPrice().multiply(BigDecimal.valueOf(e.getQuantity()));
        return new PurchaseView(
                e.getId(), e.getPurchaseNo(),
                e.getOrderId(), order == null ? "-" : order.getOrderNo(),
                e.getSupplierId(), supplier == null ? "-" : supplier.getName(),
                e.getPartId(), part == null ? "-" : part.getPartNo(), part == null ? "-" : part.getName(),
                e.getQuantity(), e.getUnitPrice(), total,
                e.getNote(), e.getStatus(), e.getCreatedBy(), e.getCreatedAt().toString());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
