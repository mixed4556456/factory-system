#!/usr/bin/env bash
# R13/R14 库存真实环境验证（A18/A19/A20）。用法：bash verify-r13.sh [base_url]
set -u
B="${1:-http://127.0.0.1:8091/api/v1}"
PSQL="/c/Program Files/PostgreSQL/18/bin/psql"
TS=$(date +%s)
cd "$(dirname "$0")/.." || exit 1
export PGPASSWORD=$(grep '^DB_PASSWORD=' .env | sed 's/^DB_PASSWORD=//; s/^'\''//; s/'\''$//')

curlx() { curl -s --noproxy '*' "$@"; }
codeof() { curlx -o /dev/null -w '%{http_code}' "$@"; }
jget() { python -c "import sys,json;d=json.load(sys.stdin);print(eval('d'+sys.argv[1]))" "$1" 2>/dev/null; }

echo "== 1) 登录 =="
JA=/tmp/v11a_$TS.txt
curlx -c $JA -o /dev/null -X POST $B/auth/login -H "Content-Type: application/json" -d '{"username":"admin","password":"Admin@2026!"}'
echo "admin ready; LOG 角色应被拒绝：$(codeof -c /tmp/v11l_$TS.txt -o /dev/null -X POST $B/auth/login -H 'Content-Type: application/json' -d '{"username":"log_a","password":"Admin@2026!"}' -b /tmp/v11l_$TS.txt -X POST $B/inventory/parts/33333333-3333-3333-3333-333333333301/adjust -H 'Content-Type: application/json' -H "Idempotency-Key: K-v11-log-$TS" -d '{"delta":1,"reason":"x"}')"

echo "== 2) A18 手工调整与守卫（配件 P-001）=="
PART=33333333-3333-3333-3333-333333333301
ADJ="$B/inventory/parts/$PART/adjust"
R1=$(curlx -b $JA -X POST $ADJ -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-plus-$TS" -d '{"delta":10,"reason":"盘点补录"}')
echo "+10 → after=$(echo "$R1" | jget "['adjustment']['afterQuantity']")"
R2=$(curlx -b $JA -X POST $ADJ -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-minus-$TS" -d '{"delta":-3,"reason":"领用"}')
R2AFTER=$(echo "$R2" | jget "['adjustment']['afterQuantity']")
echo "-3 → before=$(echo "$R2" | jget "['adjustment']['beforeQuantity']") after=$R2AFTER（应 = before−3）"
OVER=$((R2AFTER + 1))
echo "-$OVER 超量（expect 400）: $(codeof -b $JA -X POST $ADJ -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-over-$TS" -d "{\"delta\":-$OVER,\"reason\":\"超领\"}")"
echo "delta=0 (expect 400): $(codeof -b $JA -X POST $ADJ -H 'Content-Type: application/json' -H "Idempotency-Key: K-v11-zero-$TS" -d '{"delta":0,"reason":"x"}')"
echo "reason 空 (expect 400): $(codeof -b $JA -X POST $ADJ -H 'Content-Type: application/json' -H "Idempotency-Key: K-v11-nr-$TS" -d '{"delta":1,"reason":""}')"

echo "== 3) A19 幂等绑定资源与意图 =="
K="K-v11-idem-$TS"
RID=$(curlx -b $JA -X POST $ADJ -H "Content-Type: application/json" -H "Idempotency-Key: $K" -d '{"delta":-2,"reason":"领用"}' | jget "['adjustment']['logId']")
RID2=$(curlx -b $JA -X POST $ADJ -H "Content-Type: application/json" -H "Idempotency-Key: $K" -d '{"delta":-2,"reason":"领用"}' | jget "['adjustment']['logId']")
echo "同键同体重试：sameId=$([ "$RID" = "$RID2" ] && echo true || echo false)"
echo "同键换 delta (expect 409): $(codeof -b $JA -X POST $ADJ -H 'Content-Type: application/json' -H "Idempotency-Key: $K" -d '{"delta":-3,"reason":"领用"}')"
echo "同键换资源-成品 (expect 409): $(codeof -b $JA -X POST $B/inventory/products/adjust -H 'Content-Type: application/json' -H "Idempotency-Key: $K" -d '{"productName":"电机座","delta":-2,"reason":"领用"}')"
echo "搜索伺服命中（应 1）: $(curlx -b $JA "$B/inventory/parts?keyword=%E4%BC%BA%E6%9C%8D" | python -c 'import sys,json;print(len(json.load(sys.stdin)["items"]))')"

echo "== 4) R14 成品身份 =="
PR=$(curlx -b $JA -X POST $B/inventory/products/adjust -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-p1-$TS" -d '{"productName":"电机座","spec":"A型","delta":5,"reason":"入库"}')
echo "成品 +5 → after=$(echo "$PR" | jget "['adjustment']['afterQuantity']")"
PR2=$(curlx -b $JA -X POST $B/inventory/products/adjust -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-p2-$TS" -d '{"productName":"电机座","spec":"a型","delta":-3,"reason":"出库"}')
echo "规范化同身份 -3 → after=$(echo "$PR2" | jget "['adjustment']['afterQuantity']") (应 2)"

echo "== 5) A20 真并发（两请求同时 -7，余 10 应恰好一成一败）=="
T0=$(date -u +%Y-%m-%dT%H:%M:%S)
# 把余量调到 10：两个并发 -7，若锁失效会出现双双成功或终值异常；正确行为=一 200 一 400、终值 3、一笔有效流水。
CUR=$(curlx -b $JA "$B/inventory/parts" | python -c "import sys,json;print([i['quantity'] for i in json.load(sys.stdin)['items'] if i['partId']=='$PART'][0])")
SEED=$((10-CUR))
curlx -b $JA -o /dev/null -X POST $ADJ -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-seed-$TS" -d "{\"delta\":$SEED,\"reason\":\"并发测试准备\"}"
NOW=$(curlx -b $JA "$B/inventory/parts" | python -c "import sys,json;print([i['quantity'] for i in json.load(sys.stdin)['items'] if i['partId']=='$PART'][0])")
echo "准备后余量: $NOW (应 10)"
curlx -b $JA -o /tmp/c1_$TS.json -w "%{http_code}\n" -X POST $ADJ -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-c1-$TS" -d '{"delta":-7,"reason":"并发1"}' > /tmp/c1code_$TS.txt &
curlx -b $JA -o /tmp/c2_$TS.json -w "%{http_code}\n" -X POST $ADJ -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-c2-$TS" -d '{"delta":-7,"reason":"并发2"}' > /tmp/c2code_$TS.txt &
wait
C1=$(cat /tmp/c1code_$TS.txt); C2=$(cat /tmp/c2code_$TS.txt)
echo "并发结果：c1=$C1 c2=$C2（应恰好一个 200 一个 400）"
FINAL=$(curlx -b $JA "$B/inventory/parts" | python -c "import sys,json;print([i['quantity'] for i in json.load(sys.stdin)['items'] if i['partId']=='$PART'][0])")
echo "最终余量: $FINAL（应 3 = 10-7）"
OKLOGS=$(curlx -b $JA "$B/inventory/logs?limit=200" | T0="$T0" python -c "
import sys,json,os
t0=os.environ['T0']
logs=json.load(sys.stdin)['logs']
print(len([l for l in logs if l['inventoryType']=='PART' and l['resourceKey']=='$PART' and l['delta']==-7 and l['afterQuantity']==3 and l['operatedAt'][:19]>=t0]))")
echo "本时段有效扣减流水数: $OKLOGS（应 1）"

echo "== 6) A20 步骤5 成品首建并发（两个并发 +1 同一新身份）=="
PKEY_NAME="并发身份$TS"
curlx -b $JA -o /dev/null -w "c1=%{http_code}\n" -X POST $B/inventory/products/adjust -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-pc1-$TS" -d "{\"productName\":\"$PKEY_NAME\",\"delta\":1,\"reason\":\"并发首建1\"}" &
curlx -b $JA -o /dev/null -w "c2=%{http_code}\n" -X POST $B/inventory/products/adjust -H "Content-Type: application/json" -H "Idempotency-Key: K-v11-pc2-$TS" -d "{\"productName\":\"$PKEY_NAME\",\"delta\":1,\"reason\":\"并发首建2\"}" &
wait
curlx -b $JA "$B/inventory/products?keyword=%E5%B9%B6%E5%8F%91%E8%BA%AB%E4%BB%BD$TS" | python -c "
import sys,json
items=json.load(sys.stdin)['items']
print('并发首建: identities=%d qty=%d（应 1 / 2）' % (len(items), sum(i['quantity'] for i in items)))"

echo "== 7) 包装/发货不自动增减库存（无挂钩口径核对：发货已完成订单后配件/成品流水无业务自动写入）=="
curlx -b $JA "$B/inventory/logs?limit=200" | python -c "
import sys,json
logs=json.load(sys.stdin)['logs']
print('空原因流水（应 0）:', len([l for l in logs if not (l['reason'] or '').strip()]))"
echo "DONE TS=$TS"
