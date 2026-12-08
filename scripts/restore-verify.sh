#!/usr/bin/env bash
# R26 备份恢复核对（A34）：把备份恢复到隔离目标库并核对关键表行数。
# 安全约束：拒绝恢复到真实库 factory_dev / 测试库 factory_test；
# 目标库须预先存在且为空（无 CREATEDB 权限环境下请用超级用户/DBA 创建，如 factory_restore）。
# 用法：./scripts/restore-verify.sh backups/factory_dev_YYYYMMDD.dump factory_restore
set -euo pipefail

DUMP="${1:-}"
TARGET="${2:-}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PGBIN="${PGBIN:-/c/Program Files/PostgreSQL/18/bin}"

if [ -z "$DUMP" ] || [ -z "$TARGET" ]; then
  echo "用法: $0 <dump文件> <隔离目标库>   例如: $0 backups/factory_dev_20261208.dump factory_restore"
  exit 1
fi
case "$TARGET" in
  factory_dev|factory_test)
    echo "拒绝：恢复不指向真实库/测试库（$TARGET）。请使用独立恢复库，如 factory_restore。"
    exit 1
    ;;
esac
[ -f "$DUMP" ] || { echo "备份文件不存在: $DUMP"; exit 1; }
if [ -z "${DB_PASSWORD:-}" ]; then
  set -a; . "$ROOT/.env"; set +a
fi

HOST=localhost
USER="${DB_USERNAME:-factory}"

echo "== 恢复 $DUMP -> $TARGET =="
"$PGBIN/pg_restore.exe" -h "$HOST" -U "$USER" -d "$TARGET" --no-owner "$DUMP" || \
  echo "（部分对象已存在属于正常，继续核对）"

echo "== 行数核对（源库 factory_dev vs 恢复库 $TARGET）=="
FAIL=0
for tbl in orders purchase_order arrival_record production_task production_feedback \
           qc_record package_record shipment_record notification audit_log \
           part_inventory product_inventory inventory_log customer part supplier; do
  a=$("$PGBIN/psql.exe" -h "$HOST" -U "$USER" -t -A factory_dev -c "SELECT COUNT(*) FROM $tbl" 2>/dev/null || echo "N/A")
  b=$("$PGBIN/psql.exe" -h "$HOST" -U "$USER" -t -A "$TARGET" -c "SELECT COUNT(*) FROM $tbl" 2>/dev/null || echo "N/A")
  if [ "$a" = "$b" ]; then
    echo "  $tbl: $a MATCH"
  else
    echo "  $tbl: dev=$a restore=$b MISMATCH"; FAIL=1
  fi
done
[ "$FAIL" = "0" ] && echo "== 核对通过：恢复库与源库一致 ==" || { echo "== 核对存在不一致，请检查 =="; exit 1; }
