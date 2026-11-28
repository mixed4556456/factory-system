#!/usr/bin/env bash
# 一键启动后端（Git Bash）：从仓库根 .env 读取数据库配置，不在脚本中硬编码口令
# 用法：cd backend && ./start-dev.sh
cd "$(dirname "$0")" || exit 1
if [ ! -f ../.env ]; then
  echo "缺少仓库根 .env（参考 .env.example 复制并填写 DB_URL/DB_USERNAME/DB_PASSWORD）" >&2
  exit 1
fi
set -a
. ../.env
set +a
export SERVER_PORT="${SERVER_PORT:-8080}"
echo "Starting backend on http://localhost:${SERVER_PORT} ..."
exec ./mvnw spring-boot:run
