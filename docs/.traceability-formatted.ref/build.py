# -*- coding: utf-8 -*-
"""traceability-formatted.xlsx 生成脚本（记录型明细表，无公式）"""
try:
    import openpyxl
except ImportError:
    import subprocess, sys
    subprocess.check_call([sys.executable, "-m", "pip", "install", "--quiet", "openpyxl>=3.1.0"])
    import openpyxl

import csv, os
from openpyxl.styles import Font, PatternFill, Alignment, Border, Side
from openpyxl.utils import get_column_letter

def xl_color(css_hex: str) -> str:
    value = css_hex.removeprefix("#").upper()
    if len(value) != 6:
        raise ValueError(f"Expected #RRGGBB, got: {css_hex}")
    return "FF" + value

BASE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(BASE, "source.csv")
OUT = r"C:\Users\LENOVO\Desktop\作业\工厂任务开发\factory-system\docs\traceability-formatted.xlsx"

# ---- 读素材数据 ----
with open(SRC, encoding="utf-8", newline="") as f:
    rows = list(csv.reader(f))
header, data = rows[0], rows[1:]
assert len(header) == 7, f"应为 7 列，实际 {len(header)}"
assert all(len(r) == 7 for r in data), [len(r) for r in data]

wb = openpyxl.Workbook()
wb.properties.title = "追溯矩阵"
ws = wb.active
ws.title = "追溯矩阵"

# ---- 配色（商务蓝） ----
XL_HEADER_BG = xl_color("#4472C4")
XL_HEADER_FG = xl_color("#FFFFFF")
XL_BORDER = xl_color("#BFBFBF")
thin = Side(style="thin", color=XL_BORDER)
border_all = Border(left=thin, right=thin, top=thin, bottom=thin)

# 锚点：第1行表头，第2~28行数据（27 条）
HEADER_ROW = 1
DATA_START = 2

# ---- 表头 ----
for c, name in enumerate(header, start=1):
    cell = ws.cell(row=HEADER_ROW, column=c, value=name)
    cell.font = Font(bold=True, color=XL_HEADER_FG)
    cell.fill = PatternFill("solid", fgColor=XL_HEADER_BG)
    cell.alignment = Alignment(horizontal="center", vertical="center", wrap_text=True)
    cell.border = border_all

# ---- 数据 ----
status_font = {
    "已实现待验收": Font(color="006100"),
    "部分实现": Font(color="9C6500"),
    "未实现": Font(color="9C0006", bold=True),
    "不适用(M)": Font(color="808080"),
}
for i, row in enumerate(data):
    r = DATA_START + i
    for c, val in enumerate(row, start=1):
        cell = ws.cell(row=r, column=c, value=val)
        cell.alignment = Alignment(vertical="center", wrap_text=True,
                                   horizontal="center" if c in (2, 5) else "left")
        cell.border = border_all
        if c == 7:
            for key, f in status_font.items():
                if val.startswith(key):
                    cell.font = f
                    break
    ws.row_dimensions[r].height = 22  # 用户要求的行间距
ws.row_dimensions[HEADER_ROW].height = 24

# ---- 列宽（按子代理分析的自适应建议） ----
widths = {"A": 18, "B": 6, "C": 60, "D": 42, "E": 12, "F": 52, "G": 16}
for col, w in widths.items():
    ws.column_dimensions[col].width = w

# ---- 冻结表头 + 筛选 ----
ws.freeze_panes = "A2"
ws.auto_filter.ref = f"A1:{get_column_letter(7)}{DATA_START + len(data) - 1}"

wb.save(OUT)
print("saved:", OUT, "rows:", len(data))
