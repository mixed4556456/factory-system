package com.factory.system.order;

import com.factory.system.auth.Actor;
import com.factory.system.common.web.ApiException;
import com.factory.system.master.CustomerEntity;
import com.factory.system.master.CustomerRepository;
import com.factory.system.master.PartEntity;
import com.factory.system.master.PartRepository;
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
import java.util.List;
import java.util.UUID;

/**
 * 订单业务（R03，M：单产品）。
 *
 * 服务端守卫（docs/state-and-quantity.md）：
 * - 仅 ADMIN 可创建；客户与产品必须存在且启用；
 * - 数量必须为正整数；单价非负、两位小数；交期必填且为合法日期；
 * - 唯一系统号 sequence_counter 行级悲观锁生成，并发安全。
 */
@Service
public class OrderService {

    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int MAX_PAGE_SIZE = 100;

    private final OrderRepository orders;
    private final CustomerRepository customers;
    private final PartRepository parts;
    private final SequenceCounterRepository counters;

    public OrderService(OrderRepository orders, CustomerRepository customers,
                        PartRepository parts, SequenceCounterRepository counters) {
        this.orders = orders;
        this.customers = customers;
        this.parts = parts;
        this.counters = counters;
    }

    public record CreateOrderRequest(UUID customerId, UUID partId, Integer quantity,
                                     BigDecimal unitPrice, String spec, String dueDate, String note) {
    }

    public record OrderView(UUID id, String orderNo, UUID customerId, String customerName,
                            UUID partId, String partNo, String partName,
                            Integer quantity, BigDecimal unitPrice, BigDecimal totalAmount,
                            String spec, String dueDate, String note, String status,
                            UUID createdBy, String createdAt) {
    }

    @Transactional
    public OrderView create(CreateOrderRequest req, Actor actor) {
        // 数量守卫：正整数
        if (req.quantity() == null || req.quantity() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "数量必须为正整数");
        }
        // 价格守卫：非负，最多两位小数
        if (req.unitPrice() == null || req.unitPrice().compareTo(BigDecimal.ZERO) < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "单价必须为非负数");
        }
        if (req.unitPrice().stripTrailingZeros().scale() > 2) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "单价最多两位小数");
        }
        // 交期守卫：必填且合法
        if (req.dueDate() == null || req.dueDate().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "交期必填");
        }
        LocalDate dueDate;
        try {
            dueDate = LocalDate.parse(req.dueDate().trim());
        } catch (Exception e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "交期格式应为 YYYY-MM-DD");
        }
        // 客户守卫：存在且启用
        CustomerEntity customer = req.customerId() == null ? null : customers.findById(req.customerId()).orElse(null);
        if (customer == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "客户不存在");
        }
        if (!customer.isActive()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "客户已停用");
        }
        // 产品守卫：存在且启用（价格以建单时录入值作为快照）
        PartEntity part = req.partId() == null ? null : parts.findById(req.partId()).orElse(null);
        if (part == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "产品不存在");
        }
        if (!part.isActive()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "产品已停用");
        }

        var entity = new OrderEntity();
        entity.setId(UUID.randomUUID());
        entity.setOrderNo(nextOrderNo());
        entity.setCustomerId(customer.getId());
        entity.setPartId(part.getId());
        entity.setQuantity(req.quantity());
        entity.setUnitPrice(req.unitPrice());
        entity.setSpec(blankToNull(req.spec()));
        entity.setDueDate(dueDate);
        entity.setNote(blankToNull(req.note()));
        entity.setStatus("PENDING_PURCHASE");
        entity.setCreatedBy(actor.userId());
        entity.setCreatedAt(OffsetDateTime.now());
        orders.save(entity);
        return toView(entity, customer, part);
    }

    public Page<OrderView> list(String keyword, String status, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        var pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        Page<OrderEntity> result;
        if (keyword != null && !keyword.isBlank()) {
            result = orders.searchByOrderNoPrefix(keyword.trim(), pageable);
        } else if (status != null && !status.isBlank()) {
            result = orders.findByStatus(status, pageable);
        } else {
            result = orders.findAll(pageable);
        }
        return result.map(this::toView);
    }

    public OrderView detail(UUID id) {
        OrderEntity entity = orders.findById(id).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "订单不存在"));
        return toView(entity);
    }

    /** 唯一系统号：SO-yyyymmdd-0001；行级悲观锁串行取号。 */
    private String nextOrderNo() {
        var counter = counters.findWithLockByName("order_no")
                .orElseThrow(() -> new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL", "序列未初始化"));
        long next = counter.getCurrentValue() + 1;
        counter.setCurrentValue(next);
        counters.save(counter);
        return "SO-" + LocalDate.now(BIZ_ZONE).format(NO_DATE) + "-" + String.format("%04d", next);
    }

    private OrderView toView(OrderEntity e) {
        CustomerEntity customer = customers.findById(e.getCustomerId()).orElse(null);
        PartEntity part = parts.findById(e.getPartId()).orElse(null);
        return toView(e, customer, part);
    }

    private OrderView toView(OrderEntity e, CustomerEntity customer, PartEntity part) {
        BigDecimal total = e.getUnitPrice().multiply(BigDecimal.valueOf(e.getQuantity()));
        return new OrderView(
                e.getId(), e.getOrderNo(),
                e.getCustomerId(), customer == null ? "-" : customer.getName(),
                e.getPartId(), part == null ? "-" : part.getPartNo(), part == null ? "-" : part.getName(),
                e.getQuantity(), e.getUnitPrice(), total,
                e.getSpec(), e.getDueDate().toString(), e.getNote(), e.getStatus(),
                e.getCreatedBy(), e.getCreatedAt().toString());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
