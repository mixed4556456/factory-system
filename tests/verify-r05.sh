#!/usr/bin/env bash
# R05 到货真实环境验证脚本（A07 全流程：幂等键 K 登记 → 同键重试 → 无权拒绝 → 非法数量）
set -e
B=http://127.0.0.1:8090/api/v1
JA=/tmp/va.txt   # admin
JL=/tmp/vl.txt   # logistics
JP=/tmp/vp.txt   # production（需先造一个）
curlx() { curl -s --noproxy "*" "$@"; }

echo "== 1. 登录 admin =="
curlx -c $JA -o /dev/null -w "admin login: %{http_code}\n" -X POST $B/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"Admin@2026!"}'

echo "== 2. 建订单 + 采购单（采购 100 件）=="
ORDER=$(curlx -b $JA -X POST $B/orders -H "Content-Type: application/json" \
  -d '{"customerId":"22222222-2222-2222-2222-222222222222","partId":"33333333-3333-3333-3333-333333333301","quantity":100,"unitPrice":"100.00","dueDate":"2027-05-01"}')
OID=$(echo "$ORDER" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
PUR=$(curlx -b $JA -X POST $B/purchase-orders -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"supplierId\":\"44444444-4444-4444-4444-444444444401\",\"partId\":\"33333333-3333-3333-3333-333333333301\",\"quantity\":100,\"unitPrice\":\"50.00\"}")
PID=$(echo "$PUR" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
echo "purchaseId=$PID"

echo "== 3. 造 LOGISTICS / PRODUCTION 测试用户 =="
HASH='$2b$10$JCKjlRzp.wOH6WWHejeeZ.TI0qbQAiKYSln1bfChGw0z2DCDKSOQO'
PSQL="/c/Program Files/PostgreSQL/18/bin/psql"
export PGPASSWORD=$(grep '^DB_PASSWORD=' "C:/Users/LENOVO/Desktop/作业/工厂任务开发/factory-system/.env" | sed "s/^DB_PASSWORD=//; s/^'//; s/'\$//")
"$PSQL" -U factory -h localhost -d factory_dev -c "INSERT INTO admin_user (id,username,password_hash,role,active,created_at) SELECT gen_random_uuid(),'logistics-r1','$HASH','LOGISTICS',TRUE,now() WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username='logistics-r1');" -q
"$PSQL" -U factory -h localhost -d factory_dev -c "INSERT INTO admin_user (id,username,password_hash,role,active,created_at) SELECT gen_random_uuid(),'pro-r1','$HASH','PRODUCTION',TRUE,now() WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username='pro-r1');" -q
echo "users created"

echo "== 4. LOGISTICS 登录并以键 K 登记 100 件 =="
curlx -c $JL -o /dev/null -w "logistics login: %{http_code}\n" -X POST $B/auth/login \
  -H "Content-Type: application/json" -d '{"username":"logistics-r1","password":"Admin@2026!"}'
curlx -b $JL -w "\n[HTTP %{http_code}]\n" -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-e2e-003" \
  -d "{\"purchaseOrderId\":\"$PID\",\"quantity\":100}" | head -c 500

echo "== 5. 同键同体重试（应 200 replayed=true 原记录）=="
curlx -b $JL -w "\n[HTTP %{http_code}]\n" -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-e2e-003" \
  -d "{\"purchaseOrderId\":\"$PID\",\"quantity\":100}" | head -c 400

echo "== 6. 同键异体（应 409 IDEMPOTENCY_CONFLICT）=="
curlx -b $JL -w "\n[HTTP %{http_code}]\n" -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-e2e-003" \
  -d "{\"purchaseOrderId\":\"$PID\",\"quantity\":99}" | head -c 300

echo "== 7. PRODUCTION 登记（应 403）=="
curlx -c $JP -o /dev/null -w "pro login: %{http_code}\n" -X POST $B/auth/login \
  -H "Content-Type: application/json" -d '{"username":"pro-r1","password":"Admin@2026!"}'
curlx -b $JP -w "\n[HTTP %{http_code}]\n" -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-pro" \
  -d "{\"purchaseOrderId\":\"$PID\",\"quantity\":10}" | head -c 300

echo "== 8. 数量 0 / -1（应 400）=="
curlx -b $JL -w "\n[%{http_code}] " -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-zero" \
  -d "{\"purchaseOrderId\":\"$PID\",\"quantity\":0}" | head -c 200
echo
curlx -b $JL -w "\n[%{http_code}] " -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-neg" \
  -d "{\"purchaseOrderId\":\"$PID\",\"quantity\":-1}" | head -c 200
echo
echo "== 9. 数据库核对：到货记录数与幂等记录数 =="
"$PSQL" -U factory -h localhost -d factory_dev -t -c "SELECT 'arrival rows='||count(*) FROM arrival_record WHERE purchase_order_id='$PID'; SELECT 'idem rows='||count(*) FROM idempotency_request WHERE idem_key='K-e2e-003';"
