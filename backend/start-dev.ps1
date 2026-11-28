# 一键启动后端（开发环境，需先启动 PostgreSQL 服务）
# 用法：在 backend 目录下执行  .\start-dev.ps1
$env:DB_USERNAME = "factory"
$env:DB_PASSWORD = "Aa60598@"
$env:DB_URL = "jdbc:postgresql://localhost:5432/factory_dev"
Write-Host "Starting backend on http://localhost:8080 ..." -ForegroundColor Cyan
.\mvnw.cmd spring-boot:run
