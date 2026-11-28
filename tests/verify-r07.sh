#!/usr/bin/env bash
# R07/R08 生产真实环境验证脚本（A10 + A02：
# ADM 下发 → PRO-A 反馈满 → 超量拒绝 → PRO-B 跨部门 403 → 单价服务端裁剪）
set -e
B=http://127.0.0.1:8091/api/v1
JA=/tmp/pa.txt   # admin
JP=/tmp/ppa.txt  # prod_a（DEPT-A）
JB=/tmp/ppb.txt  # prod_b（DEPT-B）
JL=/tmp/ppl.txt  # logistics
curlx() { curl -s --noproxy "*" "$@"; }
PSQL="/c/Program Files/PostgreSQL/18/bin/psql"
TS=$(date +%s)
export PGPASSWORD=$(grep '^DB_PASSWORD=' "C:/Users/LENOVO/Desktop/作业/工厂任务开发/factory-system/.env" | sed "s/^DB_PASSWORD=//; s/^'//; s/'\$//")

echo "== 1. 登录（admin / prod_a / prod_b / logistics-r2）=="
curlx -c $JA -o /dev/null -w "admin: %{http_code}\n" -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"admin","password":"Admin@2026!"}'
curlx -c $JP -o /dev/null -w "prod_a: %{http_code}\n" -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"prod_a","password":"Admin@2026!"}'
curlx -c $JB -o /dev/null -w "prod_b: %{http_code}\n" -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"prod_b","password":"Admin@2026!"}'
HASH='$2b$10$JCKjlRzp.wOH6WWHejeeZ.TI0qbQAiKYSln1bfChGw0z2DCDKSOQO'
"$PSQL" -U factory -h localhost -d factory_dev -c "INSERT INTO admin_user (id,username,password_hash,role,active,created_at) SELECT gen_random_uuid(),'logistics-r2','$HASH','LOGISTICS',TRUE,now() WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username='logistics-r2');" -q
curlx -c $JL -o /dev/null -w "logistics: %{http_code}\n" -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"logistics-r2","password":"Admin@2026!"}'

echo "== 2. 建订单 + 采购 100 + 到货 100（订单达到可生产前提）=="
ORDER=$(curlx -b $JA -X POST $B/orders -H "Content-Type: application/json" \
  -d '{"customerId":"22222222-2222-2222-2222-222222222222","partId":"33333333-3333-3333-3333-333333333301","quantity":100,"unitPrice":"100.00","dueDate":"2027-05-01"}')
OID=$(echo "$ORDER" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
PUR=$(curlx -b $JA -X POST $B/purchase-orders -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"supplierId\":\"44444444-4444-4444-4444-444444444401\",\"partId\":\"33333333-3333-3333-3333-333333333301\",\"quantity\":100,\"unitPrice\":\"50.00\"}")
PID=$(echo "$PUR" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
curlx -b $JL -o /dev/null -w "arrival: %{http_code}\n" -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-prod-e2e-$TS" \
  -d "{\"purchaseOrderId\":\"$PID\",\"quantity\":100}"

echo "== 2b. 未到货订单直接下发（应 400 ORDER_NOT_ARRIVED）=="
ORDER2=$(curlx -b $JA -X POST $B/orders -H "Content-Type: application/json" \
  -d '{"customerId":"22222222-2222-2222-2222-222222222222","partId":"33333333-3333-3333-3333-333333333301","quantity":10,"unitPrice":"100.00","dueDate":"2027-05-01"}')
OID2=$(echo "$ORDER2" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
PUR2=$(curlx -b $JA -X POST $B/purchase-orders -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID2\",\"supplierId\":\"44444444-4444-4444-4444-444444444401\",\"partId\":\"33333333-3333-3333-3333-333333333301\",\"quantity\":10,\"unitPrice\":\"50.00\"}")
PID2=$(echo "$PUR2" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
curlx -b $JL -o /dev/null -w "arrival2: %{http_code}\n" -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-prod-e2e-b-$TS" \
  -d "{\"purchaseOrderId\":\"$PID2\",\"quantity\":10}"
curlx -b $JA -w "\n[%{http_code}]\n" -X POST $B/production-tasks -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID2\",\"process\":\"注塑\",\"departmentId\":\"55555555-5555-5555-5555-555555555501\",\"employeeId\":\"66666666-6666-6666-6666-666666666601\",\"quantity\":10,\"unitPrice\":\"5.00\",\"dueDate\":\"2027-06-01\"}" | head -c 300

echo "== 3. ADM 下发（开关关闭，单价 12.50）=="
TASK=$(curlx -b $JA -X POST $B/production-tasks -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"process\":\"注塑\",\"departmentId\":\"55555555-5555-5555-5555-555555555501\",\"employeeId\":\"66666666-6666-6666-6666-666666666601\",\"quantity\":100,\"unitPrice\":\"12.50\",\"dueDate\":\"2027-06-01\",\"priceVisible\":false}")
TID=$(echo "$TASK" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
echo "$TASK" | head -c 400; echo
echo "taskId=$TID"

echo "== 3b. 同订单再下发（应 409 PRODUCTION_TASK_EXISTS）=="
curlx -b $JA -w "\n[%{http_code}]\n" -X POST $B/production-tasks -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"process\":\"注塑\",\"departmentId\":\"55555555-5555-5555-5555-555555555501\",\"employeeId\":\"66666666-6666-6666-6666-666666666601\",\"quantity\":100,\"unitPrice\":\"12.50\",\"dueDate\":\"2027-06-01\"}" | head -c 300

echo "== 3c. 员工部门不匹配（EMP_B 属 DEPT-B，目标 DEPT-A，应 400）=="
curlx -b $JA -w "\n[%{http_code}]\n" -X POST $B/production-tasks -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID2\",\"process\":\"注塑\",\"departmentId\":\"55555555-5555-5555-5555-555555555501\",\"employeeId\":\"66666666-6666-6666-6666-666666666602\",\"quantity\":10,\"unitPrice\":\"5.00\",\"dueDate\":\"2027-06-01\"}" | head -c 300

echo "== 4. R08：PRO-A 读任务（开关关 → unitPrice 应缺失/null）=="
curlx -b $JP -w "\n[%{http_code}]\n" $B/production-tasks/$TID | head -c 500
echo "== 4b. LOG 读任务（任何情况无单价）=="
curlx -b $JL $B/production-tasks/$TID | head -c 200; echo

echo "== 5. PRO-B 反馈 DEPT-A 任务（应 403）+ PRO-B 列表（应为空）=="
curlx -b $JB -w "\n[%{http_code}]\n" -X POST $B/production-tasks/$TID/feedback -H "Content-Type: application/json" -d '{"quantity":10}' | head -c 300
curlx -b $JB $B/production-tasks | head -c 200; echo

echo "== 6. PRO-A 反馈 60 → 再 50（应 409 QUANTITY_EXCEEDS_TASK）→ 再 40（满）=="
curlx -b $JP -w "\n[%{http_code}]\n" -X POST $B/production-tasks/$TID/feedback -H "Content-Type: application/json" -d '{"quantity":60}' | head -c 400
curlx -b $JP -w "\n[%{http_code}]\n" -X POST $B/production-tasks/$TID/feedback -H "Content-Type: application/json" -d '{"quantity":50}' | head -c 300
curlx -b $JP -w "\n[%{http_code}]\n" -X POST $B/production-tasks/$TID/feedback -H "Content-Type: application/json" -d '{"quantity":40}' | head -c 400

echo "== 7. ADM 开启单价开关 → PRO-A 应见 12.5，LOG 仍无 =="
curlx -b $JA -o /dev/null -w "toggle: %{http_code}\n" -X POST $B/production-tasks/$TID/price-visibility -H "Content-Type: application/json" -d '{"visible":true}'
curlx -b $JP $B/production-tasks/$TID | grep -o '"unitPrice":[^,]*'
curlx -b $JL $B/production-tasks/$TID | grep -o '"unitPrice":[^,]*' || echo "LOG 无单价字段（预期）"

echo "== 8. PRO-A 反馈数量 0（应 400）与任务已完成再反馈（应 409）=="
curlx -b $JP -w "\n[%{http_code}]\n" -X POST $B/production-tasks/$TID/feedback -H "Content-Type: application/json" -d '{"quantity":0}' | head -c 200
curlx -b $JP -w "\n[%{http_code}]\n" -X POST $B/production-tasks/$TID/feedback -H "Content-Type: application/json" -d '{"quantity":1}' | head -c 300

echo "== 9. 数据库核对：反馈记录数 / 订单状态 / 任务号 =="
"$PSQL" -U factory -h localhost -d factory_dev -t -c "SELECT 'feedback rows='||count(*) FROM production_feedback WHERE task_id='$TID'; SELECT 'order status='||status FROM orders WHERE id='$OID'; SELECT 'task='||task_no||' status='||status FROM production_task WHERE id='$TID';"
