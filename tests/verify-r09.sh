#!/usr/bin/env bash
# R09 质检真实环境验证脚本（A12：
# ADM 下发质检 → QC 录入（保存≠放行）→ ADM PASS 放行 → 重复 PASS 不累加 → 各守卫拒绝）
set -e
B=http://127.0.0.1:8091/api/v1
JA=/tmp/qa.txt   # admin
JQ=/tmp/qq.txt   # qc
JP=/tmp/qp.txt   # prod_a
JL=/tmp/ql.txt   # logistics
JB=/tmp/qb.txt   # prod_b（无权用例）
curlx() { curl -s --noproxy "*" "$@"; }
PSQL="/c/Program Files/PostgreSQL/18/bin/psql"
export PGPASSWORD=$(grep '^DB_PASSWORD=' "C:/Users/LENOVO/Desktop/作业/工厂任务开发/factory-system/.env" | sed "s/^DB_PASSWORD=//; s/^'//; s/'\$//")
TS=$(date +%s)

echo "== 1. 登录（admin / qc-t / prod_a / logistics-r3 / prod_b）=="
curlx -c $JA -o /dev/null -w "admin: %{http_code}\n" -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"admin","password":"Admin@2026!"}'
HASH='$2b$10$JCKjlRzp.wOH6WWHejeeZ.TI0qbQAiKYSln1bfChGw0z2DCDKSOQO'
"$PSQL" -U factory -h localhost -d factory_dev -c "INSERT INTO admin_user (id,username,password_hash,role,active,created_at) SELECT gen_random_uuid(),'qc-r3','$HASH','QC',TRUE,now() WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username='qc-r3');" -q
"$PSQL" -U factory -h localhost -d factory_dev -c "INSERT INTO admin_user (id,username,password_hash,role,active,created_at) SELECT gen_random_uuid(),'logistics-r3','$HASH','LOGISTICS',TRUE,now() WHERE NOT EXISTS (SELECT 1 FROM admin_user WHERE username='logistics-r3');" -q
curlx -c $JQ -o /dev/null -w "qc: %{http_code}\n" -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"qc-r3","password":"Admin@2026!"}'
curlx -c $JP -o /dev/null -w "prod_a: %{http_code}\n" -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"prod_a","password":"Admin@2026!"}'
curlx -c $JB -o /dev/null -w "prod_b: %{http_code}\n" -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"prod_b","password":"Admin@2026!"}'
curlx -c $JL -o /dev/null -w "logistics: %{http_code}\n" -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"logistics-r3","password":"Admin@2026!"}'

echo "== 2. 造前置：建单100 → 采购100 → 到货100 → 下发生产 → 反馈100 =="
ORDER=$(curlx -b $JA -X POST $B/orders -H "Content-Type: application/json" \
  -d '{"customerId":"22222222-2222-2222-2222-222222222222","partId":"33333333-3333-3333-3333-333333333301","quantity":100,"unitPrice":"100.00","dueDate":"2027-05-01"}')
OID=$(echo "$ORDER" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
PID=$(curlx -b $JA -X POST $B/purchase-orders -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"supplierId\":\"44444444-4444-4444-4444-444444444401\",\"partId\":\"33333333-3333-3333-3333-333333333301\",\"quantity\":100,\"unitPrice\":\"50.00\"}" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
curlx -b $JL -o /dev/null -w "arrival: %{http_code}\n" -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-qc-e2e-$TS" -d "{\"purchaseOrderId\":\"$PID\",\"quantity\":100}"
TASK=$(curlx -b $JA -X POST $B/production-tasks -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"process\":\"注塑\",\"departmentId\":\"55555555-5555-5555-5555-555555555501\",\"employeeId\":\"66666666-6666-6666-6666-666666666601\",\"quantity\":100,\"unitPrice\":\"12.50\",\"dueDate\":\"2027-06-01\"}")
TID=$(echo "$TASK" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
curlx -b $JP -o /dev/null -w "feedback: %{http_code}\n" -X POST $B/production-tasks/$TID/feedback -H "Content-Type: application/json" -d '{"quantity":100}'

echo "== 2b. 反馈未完成前下发质检（用另一张单验证 TASK_NOT_COMPLETED 400）=="
O2=$(curlx -b $JA -X POST $B/orders -H "Content-Type: application/json" \
  -d '{"customerId":"22222222-2222-2222-2222-222222222222","partId":"33333333-3333-3333-3333-333333333301","quantity":10,"unitPrice":"100.00","dueDate":"2027-05-01"}' | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
P2=$(curlx -b $JA -X POST $B/purchase-orders -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$O2\",\"supplierId\":\"44444444-4444-4444-4444-444444444401\",\"partId\":\"33333333-3333-3333-3333-333333333301\",\"quantity\":10,\"unitPrice\":\"50.00\"}" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
curlx -b $JL -o /dev/null -X POST $B/arrivals -H "Content-Type: application/json" -H "Idempotency-Key: K-qc-e2e-b-$TS" -d "{\"purchaseOrderId\":\"$P2\",\"quantity\":10}"
T2=$(curlx -b $JA -X POST $B/production-tasks -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$O2\",\"process\":\"注塑\",\"departmentId\":\"55555555-5555-5555-5555-555555555501\",\"employeeId\":\"66666666-6666-6666-6666-666666666601\",\"quantity\":10,\"unitPrice\":\"5.00\",\"dueDate\":\"2027-06-01\"}" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
curlx -b $JA -w "[%{http_code}]\n" -X POST $B/qc-records -H "Content-Type: application/json" -d "{\"taskId\":\"$T2\"}" | head -c 200

echo "== 3. ADM 下发质检（应 200 PENDING_RECORD，订单 PENDING_QC）=="
QC=$(curlx -b $JA -X POST $B/qc-records -H "Content-Type: application/json" -d "{\"taskId\":\"$TID\"}")
QID=$(echo "$QC" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
echo "$QC" | head -c 300; echo
echo "qcId=$QID"
echo "== 3b. 重复下发（应 409 QC_ALREADY_DISPATCHED）=="
curlx -b $JA -w "\n[%{http_code}]\n" -X POST $B/qc-records -H "Content-Type: application/json" -d "{\"taskId\":\"$TID\"}" | head -c 200

echo "== 4. 录入守卫（QC 会话）=="
echo "-- 4a 未录入前 ADM 决策（应 400 QC_NOT_RECORDED）:"
curlx -b $JA -w " [%{http_code}]\n" -X POST $B/qc-records/$QID/decision -H "Content-Type: application/json" -d '{"decision":"PASS"}' | head -c 200
echo "-- 4b 恒等式不成立 100=80+30（应 400）:"
curlx -b $JQ -w " [%{http_code}]\n" -X POST $B/qc-records/$QID/inspection -H "Content-Type: application/json" -d '{"inspectedQuantity":100,"qualifiedQuantity":80,"unqualifiedQuantity":30}' | head -c 200
echo "-- 4c M 部分合格 100=95+5（应 400 QC_PARTIAL_NOT_SUPPORTED）:"
curlx -b $JQ -w " [%{http_code}]\n" -X POST $B/qc-records/$QID/inspection -H "Content-Type: application/json" -d '{"inspectedQuantity":100,"qualifiedQuantity":95,"unqualifiedQuantity":5}' | head -c 200
echo "-- 4d 超可检量 150>100（应 400 QUANTITY_EXCEEDS_TASK）:"
curlx -b $JQ -w " [%{http_code}]\n" -X POST $B/qc-records/$QID/inspection -H "Content-Type: application/json" -d '{"inspectedQuantity":150,"qualifiedQuantity":150,"unqualifiedQuantity":0}' | head -c 200
echo "-- 4e 非 QC 录入 prod_a（应 403）:"
curlx -b $JP -w " [%{http_code}]\n" -X POST $B/qc-records/$QID/inspection -H "Content-Type: application/json" -d '{"inspectedQuantity":100,"qualifiedQuantity":100,"unqualifiedQuantity":0}' | head -c 200

echo "== 5. QC 正常录入 100/100/0（应 200 RECORDED，放行量仍 0）=="
curlx -b $JQ -w "\n[%{http_code}]\n" -X POST $B/qc-records/$QID/inspection -H "Content-Type: application/json" \
  -d '{"inspectedQuantity":100,"qualifiedQuantity":100,"unqualifiedQuantity":0}' | head -c 400

echo "== 6. ADM PASS（应 200 放行量 100，订单 QC_DONE）=="
curlx -b $JA -w "\n[%{http_code}]\n" -X POST $B/qc-records/$QID/decision -H "Content-Type: application/json" -d '{"decision":"PASS"}' | head -c 400
echo "== 6b. 重复 PASS（应 409 QC_ALREADY_DECIDED 且放行量不变）=="
curlx -b $JA -w "\n[%{http_code}]\n" -X POST $B/qc-records/$QID/decision -H "Content-Type: application/json" -d '{"decision":"PASS"}' | head -c 200
curlx -b $JA $B/qc-records/$QID | grep -o '"releasedQuantity":[0-9]*'
echo "== 6c. QC 无权决策（应 403）=="
curlx -b $JQ -o /dev/null -w "qc decision: %{http_code}\n" -X POST $B/qc-records/$QID/decision -H "Content-Type: application/json" -d '{"decision":"PASS"}'
echo "== 6d. 未下发质检即录入（随机 ID，应 409 QC_NOT_DISPATCHED）=="
curlx -b $JQ -w " [%{http_code}]\n" -X POST $B/qc-records/00000000-0000-0000-0000-000000000000/inspection -H "Content-Type: application/json" -d '{"inspectedQuantity":10,"qualifiedQuantity":10,"unqualifiedQuantity":0}' | head -c 200

echo "== 7. 数据库核对：qc 行 / 订单状态 / 放行量 =="
"$PSQL" -U factory -h localhost -d factory_dev -t -c "SELECT 'qc='||count(*)||' decision='||decision||' released='||released_quantity||' inspected='||inspected_quantity FROM qc_record WHERE task_id='$TID'; SELECT 'order='||status FROM orders WHERE id='$OID';"
