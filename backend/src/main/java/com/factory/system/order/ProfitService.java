package com.factory.system.order;

import com.factory.system.production.ProductionTaskEntity;
import com.factory.system.production.ProductionTaskRepository;
import com.factory.system.purchase.PurchaseOrderEntity;
import com.factory.system.purchase.PurchaseOrderRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * R15 订单利润：销售额 − 采购成本 − 生产成本。
 * 口径（PRD A22）：
 * - 全程 BigDecimal（金额 NUMERIC(12,2)），禁止浮点；
 * - 采购成本 = 采购单（价格快照）数量×单价之和；生产成本 = 生产任务数量×工艺单价之和；
 * - 销售额为 0 时毛利率按 0（避免除零），负利润如实保留、不归零。
 * 成本数据对现场敏感（R08 单价隐藏），本口径仅 ADMIN 可见，可见性在控制器层裁决。
 */
@Service
public class ProfitService {

    private final OrderRepository orders;
    private final PurchaseOrderRepository purchaseOrders;
    private final ProductionTaskRepository productionTasks;

    public ProfitService(OrderRepository orders,
                         PurchaseOrderRepository purchaseOrders,
                         ProductionTaskRepository productionTasks) {
        this.orders = orders;
        this.purchaseOrders = purchaseOrders;
        this.productionTasks = productionTasks;
    }

    public record ProfitView(UUID orderId, String orderNo, String orderStatus,
                             BigDecimal salesAmount, BigDecimal purchaseCost,
                             BigDecimal productionCost, BigDecimal profit,
                             BigDecimal marginRate) {
    }

    public ProfitView profit(UUID orderId) {
        OrderEntity order = orders.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("订单不存在"));

        BigDecimal sales = order.getUnitPrice()
                .multiply(BigDecimal.valueOf(order.getQuantity()));

        BigDecimal purchaseCost = purchaseOrders.findByOrderId(orderId)
                .map(this::purchaseCostOf)
                .orElse(BigDecimal.ZERO);

        BigDecimal productionCost = productionTasks.findByOrderId(orderId)
                .map(this::productionCostOf)
                .orElse(BigDecimal.ZERO);

        BigDecimal profit = sales.subtract(purchaseCost).subtract(productionCost);
        BigDecimal margin = sales.signum() == 0
                ? BigDecimal.ZERO
                : profit.divide(sales, 4, RoundingMode.HALF_UP);

        return new ProfitView(order.getId(), order.getOrderNo(), order.getStatus(),
                sales.setScale(2, RoundingMode.HALF_UP),
                purchaseCost.setScale(2, RoundingMode.HALF_UP),
                productionCost.setScale(2, RoundingMode.HALF_UP),
                profit.setScale(2, RoundingMode.HALF_UP),
                margin);
    }

    private BigDecimal purchaseCostOf(PurchaseOrderEntity po) {
        return po.getUnitPrice().multiply(BigDecimal.valueOf(po.getQuantity()));
    }

    private BigDecimal productionCostOf(ProductionTaskEntity task) {
        return task.getUnitPrice().multiply(BigDecimal.valueOf(task.getQuantity()));
    }
}
