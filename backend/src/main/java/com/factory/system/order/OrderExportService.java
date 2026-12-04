package com.factory.system.order;

import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * R19 订单导出：真实数据 xlsx（POI XSSF）。
 * 口径（PRD A26）：筛选条件与列表接口一致（keyword/status）；现场角色请求导出 403（控制器裁决）；
 * 只导真实落库数据，不造数；不含成本口径（利润属 R15 且仅 ADMIN 端点，导出列含成本不外泄风险，M 不含）。
 */
@Service
public class OrderExportService {

    private static final String[] HEADERS = {
            "展示号", "客户", "产品", "数量", "单价", "金额", "交期", "状态", "规格", "备注"
    };

    private final OrderService orders;

    public OrderExportService(OrderService orders) {
        this.orders = orders;
    }

    public void export(String keyword, String status, HttpServletResponse response) throws IOException {
        // 分页拉全量：导出场景取 size=100 逐页翻取，保持与列表同一排序口径
        Page<OrderService.OrderView> page = orders.list(keyword, status, 0, 100);
        int totalPages = page.getTotalPages();

        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            var sheet = wb.createSheet("订单");

            CellStyle headStyle = wb.createCellStyle();
            Font bold = wb.createFont();
            bold.setBold(true);
            headStyle.setFont(bold);
            headStyle.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            headStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Row head = sheet.createRow(0);
            for (int i = 0; i < HEADERS.length; i++) {
                Cell c = head.createCell(i);
                c.setCellValue(HEADERS[i]);
                c.setCellStyle(headStyle);
            }

            int r = 1;
            for (int p = 0; p < totalPages; p++) {
                Page<OrderService.OrderView> current = p == 0 ? page : orders.list(keyword, status, p, 100);
                for (OrderService.OrderView o : current.getContent()) {
                    Row row = sheet.createRow(r++);
                    row.createCell(0).setCellValue(o.orderNo());
                    row.createCell(1).setCellValue(o.customerName());
                    row.createCell(2).setCellValue(o.partNo() + " " + o.partName());
                    row.createCell(3).setCellValue(o.quantity());
                    row.createCell(4).setCellValue(o.unitPrice().doubleValue());
                    row.createCell(5).setCellValue(o.totalAmount().doubleValue());
                    row.createCell(6).setCellValue(o.dueDate());
                    row.createCell(7).setCellValue(o.status());
                    row.createCell(8).setCellValue(o.spec() == null ? "" : o.spec());
                    row.createCell(9).setCellValue(o.note() == null ? "" : o.note());
                }
            }
            for (int i = 0; i < HEADERS.length; i++) sheet.autoSizeColumn(i);

            String date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
            response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            response.setHeader("Content-Disposition", "attachment; filename=orders-" + date + ".xlsx");
            wb.write(response.getOutputStream());
        }
    }
}
