package com.factory.system.dashboard;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R21 管理员看板（A28）：状态计数 / 生产进度 / 利润汇总。
 * 空数据显 0、不造数；利润口径与 R15 一致（销售额−采购快照−生产任务成本）。
 */
@Service
public class DashboardService {

    /** 订单状态全集（docs/state-and-quantity.md 状态机），计数零填充。 */
    private static final List<String> ORDER_STATUSES = List.of(
            "PENDING_PURCHASE", "PURCHASING", "PENDING_PRODUCTION", "IN_PRODUCTION", "PENDING_QC",
            "QC_DONE", "PACKING", "SHIPPING", "COMPLETED");

    private final JdbcTemplate jdbc;

    public DashboardService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> overview() {
        // 1) 订单状态计数（零填充全集）
        Map<String, Integer> statusCounts = new LinkedHashMap<>();
        for (String s : ORDER_STATUSES) statusCounts.put(s, 0);
        jdbc.query("SELECT status, COUNT(*) AS cnt FROM orders GROUP BY status", rs -> {
            statusCounts.put(rs.getString("status"), rs.getInt("cnt"));
        });

        // 2) 生产进度（任务数 / 任务量 / 反馈累计）
        Integer taskCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM production_task", Integer.class);
        Integer taskQuantity = nz(jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM production_task", Integer.class));
        Integer feedbackTotal = nz(jdbc.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM production_feedback", Integer.class));

        // 3) 利润汇总（与 R15 口径一致）
        BigDecimal sales = jdbc.queryForObject(
                "SELECT COALESCE(SUM(unit_price * quantity), 0) FROM orders", BigDecimal.class);
        BigDecimal purchase = jdbc.queryForObject(
                "SELECT COALESCE(SUM(unit_price * quantity), 0) FROM purchase_order", BigDecimal.class);
        BigDecimal production = jdbc.queryForObject(
                "SELECT COALESCE(SUM(unit_price * quantity), 0) FROM production_task", BigDecimal.class);
        BigDecimal profit = sales.subtract(purchase).subtract(production);

        List<Map<String, Object>> statusList = new ArrayList<>();
        statusCounts.forEach((k, v) -> statusList.add(Map.of("status", k, "count", v)));

        return Map.of(
                "orderStatusCounts", statusList,
                "production", Map.of("taskCount", taskCount == null ? 0 : taskCount,
                        "taskQuantity", taskQuantity, "feedbackTotal", feedbackTotal),
                "profit", Map.of("salesAmount", sales, "purchaseCost", purchase,
                        "productionCost", production, "profit", profit));
    }

    private int nz(Integer v) {
        return v == null ? 0 : v;
    }
}
