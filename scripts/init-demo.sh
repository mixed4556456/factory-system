#!/usr/bin/env bash
# R26 合成初始化（A33）：对隔离目标库执行 Flyway 迁移 + 内置演示种子。
# 安全约束：初始化不指向真实库——显式拒绝 factory_dev / factory_test；
# 目标库必须由使用者预先创建（如 factory_demo），本脚本不自动建库。
# 用法：./scripts/init-demo.sh factory_demo
set -euo pipefail

TARGET="${1:-}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"

if [ -z "$TARGET" ]; then
  echo "用法: $0 <目标库名>   例如: $0 factory_demo"
  exit 1
fi
case "$TARGET" in
  factory_dev|factory_test)
    echo "拒绝：初始化不指向真实库/测试库（$TARGET）。请使用独立的演示库，如 factory_demo。"
    exit 1
    ;;
esac
if [ -z "${DB_PASSWORD:-}" ]; then
  # 从仓库根 .env 注入口令（不入库）
  set -a; . "$ROOT/.env"; set +a
fi

echo "== 对 $TARGET 执行 Flyway 迁移（含 V1-V13 演示种子）=="
cd "$ROOT/backend"
DB_URL="jdbc:postgresql://localhost:5432/$TARGET" \
DB_USERNAME="${DB_USERNAME:-factory}" \
./mvnw -q flyway:migrate -Dflyway.url="jdbc:postgresql://localhost:5432/$TARGET" \
  -Dflyway.user="${DB_USERNAME:-factory}" -Dflyway.password="$DB_PASSWORD"

echo "== 完成。演示账号见 README《演示账号》表；该库与真实库 factory_dev 相互独立。=="
