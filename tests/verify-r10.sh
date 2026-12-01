#!/usr/bin/env bash
# R10/R11 包装与发货真实环境验证（A14/A15 全链路）。用法：bash verify-r10.sh
set -u
B="${B:-http://127.0.0.1:8080/api/v1}"
PSQL="/c/Program Files/PostgreSQL/18/bin/psql"
TS=$(date +%s)
if [ -f "../.env" ]; then
  export PGPASSWORD=$(grep '^DB_PASSWORD=' ../.env | sed 's/^DB_PASSWORD=//; s/^'\''//; s/'\''$//')
elif [ -f "../../.env" ]; then
  export PGPASSWORD=$(grep '^DB_PASSWORD=' ../../.env | sed 's/^DB_PASSWORD=//; s/^'\''//; s/'\''$//')
fi

curlx() { curl -s --noproxy '*' "$@"; }
codeof() { curlx -o /dev/null -w '%{http_code}' "$@"; }
jget() { python -c "import sys,json;d=json.load(sys.stdin);print(eval('d'+sys.argv[1]))" "$1" 2>/dev/null; }

echo "== 1) 登录 =="
JA=/tmp/v10a_$TS.txt; JL=/tmp/v10l_$TS.txt; JP=/tmp/v10p_$TS.txt; JPR=/tmp/v10pr_$TS.txt; JQ=/tmp/v10q_$TS.txt
curlx -c $JA -o /dev/null -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"admin","password":"Admin@2026!"}'
curlx -c $JL -o /dev/null -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"log_a","password":"Admin@2026!"}'
curlx -c $JP -o /dev/null -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"pack_a","password":"Admin@2026!"}'
curlx -c $JPR -o /dev/null -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"prod_a","password":"Admin@2026!"}'
curlx -c $JQ -o /dev/null -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"qc_a","password":"Admin@2026!"}'
echo "admin=$(codeof -b $JA $B/auth/me -o /dev/null -w '%{http_code}') log_a=$(codeof -b $JL -o /dev/null $B/auth/me) pack_a=$(codeof -b $JP -o /dev/null $B/auth/me)"

echo "== 2) 建单→采购→到货→生产→反馈→质检→PASS（复用既有接口） =="
OID=$(curlx -b $JA -X POST $B/orders -H "Content-Type: application/json" \
  -d '{"customerId":"22222222-2222-2222-2222-222222222222","partId":"33333333-3333-3333-3333-333333333301","quantity":100,"unitPrice":"100.00","dueDate":"2027-06-01"}' | jget "['order']['id']")
PID=$(curlx -b $JA -X POST $B/purchase-orders -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"supplierId\":\"44444444-4444-4444-4444-444444444401\",\"partId\":\"33333333-3333-3333-3333-333333333301\",\"quantity\":100,\"unitPrice\":\"50.00\"}" | jget "['purchase']['id']")
echo "arrival: $(curlx -b $JL -o /dev/null -w '%{http_code}' -X POST $B/arrivals -H 'Content-Type: application/json' -H "Idempotency-Key: K-v10-arr-$TS" -d "{\"purchaseOrderId\":\"$PID\",\"quantity\":100}")"
TID=$(curlx -b $JA -X POST $B/production-tasks -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"process\":\"注塑\",\"departmentId\":\"55555555-5555-5555-5555-555555555501\",\"employeeId\":\"66666666-6666-6666-6666-666666666601\",\"quantity\":100,\"unitPrice\":\"12.50\",\"dueDate\":\"2027-07-01\"}" | jget "['task']['id']")
echo "feedback: $(curlx -b $JPR -o /dev/null -w '%{http_code}' -X POST $B/production-tasks/$TID/feedback -H 'Content-Type: application/json' -d '{"quantity":100}')"
QID=$(curlx -b $JA -X POST $B/qc-records -H "Content-Type: application/json" -d "{\"taskId\":\"$TID\"}" | jget "['qcRecord']['id']")
echo "inspection: $(curlx -b $JQ -o /dev/null -w '%{http_code}' -X POST $B/qc-records/$QID/inspection -H 'Content-Type: application/json' -d '{"inspectedQuantity":100,"qualifiedQuantity":100,"unqualifiedQuantity":0}')"
echo "pass: $(curlx -b $JA -o /dev/null -w '%{http_code}' -X POST $B/qc-records/$QID/decision -H 'Content-Type: application/json' -d '{"decision":"PASS"}')"

echo "== 3) A14 包装闸门 =="
echo "pack before dispatch (expect 403): $(codeof -b $JP -X POST $B/orders/$OID/packaging -H 'Content-Type: application/json' -d '{"quantity":100}')"
echo "dispatch packaging: $(curlx -b $JA -o /dev/null -w '%{http_code}' -X POST $B/orders/$OID/packaging-dispatch)"
echo "re-dispatch (expect 409): $(codeof -b $JA -X POST $B/orders/$OID/packaging-dispatch)"
echo "log_a packs (expect 403): $(codeof -b $JL -X POST $B/orders/$OID/packaging -H 'Content-Type: application/json' -d '{"quantity":1}')"
echo "pack 100: $(curlx -b $JP -o /dev/null -w '%{http_code}' -X POST $B/orders/$OID/packaging -H 'Content-Type: application/json' -d '{"quantity":100}')"
echo "pack 1 again (expect 409): $(codeof -b $JP -X POST $B/orders/$OID/packaging -H 'Content-Type: application/json' -d '{"quantity":1}')"

echo "== 4) A15 发货闸门 =="
echo "ship before trigger (expect 403): $(codeof -b $JL -X POST $B/orders/$OID/shipments -H 'Content-Type: application/json' -H "Idempotency-Key: K-v10-early-$TS" -d '{"quantity":100}')"
echo "trigger shipping: $(curlx -b $JA -o /dev/null -w '%{http_code}' -X POST $B/orders/$OID/shipping-trigger)"
echo "ship 101 (expect 409): $(codeof -b $JL -X POST $B/orders/$OID/shipments -H 'Content-Type: application/json' -H "Idempotency-Key: K-v10-over-$TS" -d '{"quantity":101}')"
SHIP_BODY=$(curlx -b $JL -X POST $B/orders/$OID/shipments -H "Content-Type: application/json" -H "Idempotency-Key: K-v10-ship-$TS" -d '{"quantity":100}')
echo "ship 100: shipped=$(echo "$SHIP_BODY" | jget "['shipment']['shippedAccumulated']") orderStatus=$(echo "$SHIP_BODY" | jget "['shipment']['orderStatus']")"
SID=$(echo "$SHIP_BODY" | jget "['shipment']['id']")
RETRY=$(curlx -b $JL -X POST $B/orders/$OID/shipments -H "Content-Type: application/json" -H "Idempotency-Key: K-v10-ship-$TS" -d '{"quantity":100}')
RID=$(echo "$RETRY" | jget "['shipment']['id']")
echo "same-key retry: sameId=$([ "$SID" = "$RID" ] && echo true || echo false) replayed=$(echo "$RETRY" | jget "['shipment']['replayed']")"
echo "extra ship new key (expect 409): $(codeof -b $JL -X POST $B/orders/$OID/shipments -H 'Content-Type: application/json' -H "Idempotency-Key: K-v10-extra-$TS" -d '{"quantity":1}')"
echo "logistics summary: $(curlx -b $JA $B/orders/$OID/logistics)"

echo "== 5) DB 核对 =="
"$PSQL" -U factory -h localhost -d factory_dev -t -c "SELECT 'pkg='||count(*)||' ship='||count(*) FROM package_record, shipment_record WHERE package_record.order_id='$OID' AND shipment_record.order_id='$OID'; SELECT 'order='||status FROM orders WHERE id='$OID';" 2>/dev/null || echo "(psql 核对跳过)"
echo "DONE orderId=$OID"
