#!/usr/bin/env bash
# R04 真实环境验证脚本（本地开发用，口令为本地种子口令，不入库）
set -e
BASE=http://127.0.0.1:8080/api/v1
J=/tmp/c4.txt
CURL="curl -s --noproxy *"

rm -f $J
echo "== 1. 登录 =="
$CURL -c $J -o /dev/null -w "login: %{http_code}\n" -X POST $BASE/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"admin","password":"Admin@2026!"}'

echo "== 2. 演示供应商（V6 seed）=="
$CURL -b $J $BASE/suppliers | head -c 300; echo

echo "== 3. 建订单 =="
ORDER=$($CURL -b $J -X POST $BASE/orders -H "Content-Type: application/json" \
  -d '{"customerId":"22222222-2222-2222-2222-222222222222","partId":"33333333-3333-3333-3333-333333333301","quantity":80,"unitPrice":"2000.00","dueDate":"2027-02-01"}')
echo "$ORDER" | head -c 400; echo
OID=$(echo "$ORDER" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
echo "orderId=$OID"

echo "== 4. 建采购单（应 200，成本 880.25*90=79222.50）=="
$CURL -b $J -w "\n[HTTP %{http_code}]\n" -X POST $BASE/purchase-orders \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"supplierId\":\"44444444-4444-4444-4444-444444444401\",\"partId\":\"33333333-3333-3333-3333-333333333301\",\"quantity\":90,\"unitPrice\":\"880.25\"}"

echo "== 5. 同订单再建采购（应 409）=="
$CURL -b $J -w "\n[HTTP %{http_code}]\n" -X POST $BASE/purchase-orders \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID\",\"supplierId\":\"44444444-4444-4444-4444-444444444401\",\"partId\":\"33333333-3333-3333-3333-333333333301\",\"quantity\":1,\"unitPrice\":\"1\"}"

echo "== 6. 采购列表 =="
$CURL -b $J "$BASE/purchase-orders?size=5" | head -c 700; echo

echo "== 7. 非法数量（应 400）=="
ORDER2=$($CURL -b $J -X POST $BASE/orders -H "Content-Type: application/json" \
  -d '{"customerId":"22222222-2222-2222-2222-222222222222","partId":"33333333-3333-3333-3333-333333333302","quantity":5,"unitPrice":"500","dueDate":"2027-02-10"}')
OID2=$(echo "$ORDER2" | grep -o '"id": *"[^"]*"' | head -1 | sed 's/.*"id": *"\([^"]*\)".*/\1/')
$CURL -b $J -w "\n[HTTP %{http_code}]\n" -X POST $BASE/purchase-orders \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":\"$OID2\",\"supplierId\":\"44444444-4444-4444-4444-444444444401\",\"partId\":\"33333333-3333-3333-3333-333333333301\",\"quantity\":0,\"unitPrice\":\"10\"}"

echo "== 8. 前端代理可达性 =="
$CURL -o /dev/null -w "前端 5173: %{http_code}\n" http://127.0.0.1:5173/
