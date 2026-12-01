<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  me,
  Actor,
  listOrders,
  OrderView,
  getLogistics,
  dispatchPackaging,
  registerPackaging,
  triggerShipping,
  registerShipment,
  newIdempotencyKey,
  ApiClientError
} from '../lib/api'

// 物流页（R10/R11 M）。闸门公式在服务端守卫：
// 可包装剩余 = 放行量 − 包装累计；可发货剩余 = 包装累计 − 发货累计；发货 ≤ min(可发货剩余, 应交剩余)。
const user = ref<Actor | null>(null)
const orders = ref<OrderView[]>([])
const loading = ref(false)
const errorMsg = ref('')
const resultMsg = ref('')
const unknownResult = ref(false)

const isAdmin = computed(() => user.value?.role === 'ADMIN')
const isPacking = computed(() => user.value?.role === 'PACKING')
const isLogistics = computed(() => user.value?.role === 'LOGISTICS')

const logistics = ref<Record<string, Awaited<ReturnType<typeof getLogistics>>['logistics']>>({})
const packQty = ref<Record<string, string>>({})
const shipQty = ref<Record<string, string>>({})
const busy = ref('')

async function refresh() {
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await listOrders('')
    orders.value = res.orders ?? []
    const loaded: typeof logistics.value = {}
    for (const o of orders.value) {
      try {
        loaded[o.id] = (await getLogistics(o.id)).logistics
      } catch {
        // 单个订单汇总失败不阻塞整页
      }
    }
    logistics.value = loaded
  } catch (err) {
    errorMsg.value = err instanceof ApiClientError ? err.message : '加载失败'
  } finally {
    loading.value = false
  }
}

async function run(orderId: string, action: () => Promise<string>) {
  busy.value = orderId
  errorMsg.value = ''
  resultMsg.value = ''
  unknownResult.value = false
  try {
    resultMsg.value = await action()
    await refresh()
  } catch (err) {
    if (err instanceof ApiClientError && err.unknown) {
      unknownResult.value = true
    }
    errorMsg.value = err instanceof ApiClientError ? err.message : '操作失败'
  } finally {
    busy.value = ''
  }
}

const dispatchPack = (o: string) => run(o, async () => {
  await dispatchPackaging(o)
  return '已下发包装'
})

const doPack = (o: string) => run(o, async () => {
  const qty = Number(packQty.value[o])
  if (!Number.isInteger(qty) || qty <= 0) throw new Error('包装数量必须为正整数')
  await registerPackaging(o, qty)
  packQty.value[o] = ''
  return `包装 ${qty} 已登记`
})

const doTriggerShip = (o: string) => run(o, async () => {
  await triggerShipping(o)
  return '已触发发货'
})

const doShip = (o: string) => run(o, async () => {
  const qty = Number(shipQty.value[o])
  if (!Number.isInteger(qty) || qty <= 0) throw new Error('发货数量必须为正整数')
  const res = await registerShipment(o, newIdempotencyKey(), qty)
  shipQty.value[o] = ''
  return res.shipment.replayed ? '重复请求已重放，累计未变' : `发货 ${qty} 已登记`
})

onMounted(async () => {
  try {
    user.value = (await me()).user
  } catch {
    // 未登录由路由守卫处理
  }
  await refresh()
})
</script>

<template>
  <section class="page">
    <h2>包装与发货（物流）</h2>
    <p class="muted">
      闸门：可包装剩余 = 放行量 − 包装累计；可发货剩余 = 包装累计 − 发货累计；发货 ≤ min(可发货剩余, 应交剩余)。
      发货登记携带幂等键，重复提交不会重复累计。
    </p>

    <p v-if="unknownResult" class="warn">请求结果未知（网络中断），请刷新页面核实后再操作。</p>
    <p v-if="errorMsg" class="error">{{ errorMsg }}</p>
    <p v-if="resultMsg" class="ok">{{ resultMsg }}</p>

    <table class="table">
      <thead>
        <tr>
          <th>订单号</th>
          <th>状态</th>
          <th>应交</th>
          <th>放行</th>
          <th>已包装</th>
          <th>已发货</th>
          <th>可包装剩余</th>
          <th>可发货剩余</th>
          <th>操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="o in orders" :key="o.id">
          <td>{{ o.orderNo }}</td>
          <td>{{ logistics[o.id]?.status ?? o.status }}</td>
          <td>{{ logistics[o.id]?.orderQuantity ?? o.quantity }}</td>
          <td>{{ logistics[o.id]?.releasedQuantity ?? '—' }}</td>
          <td>{{ logistics[o.id]?.packagedAccumulated ?? '—' }}</td>
          <td>{{ logistics[o.id]?.shippedAccumulated ?? '—' }}</td>
          <td>{{ logistics[o.id]?.packageRemaining ?? '—' }}</td>
          <td>{{ logistics[o.id]?.shipRemaining ?? '—' }}</td>
          <td class="actions">
            <template v-if="logistics[o.id]">
              <button
                v-if="isAdmin && logistics[o.id]!.status === 'QC_DONE'"
                :disabled="busy === o.id"
                @click="dispatchPack(o.id)"
              >下发包装</button>
              <span v-if="isPacking && logistics[o.id]!.packagingDispatched && logistics[o.id]!.packageRemaining > 0" class="inline-form">
                <input v-model="packQty[o.id]" type="number" min="1" placeholder="数量" />
                <button :disabled="busy === o.id" @click="doPack(o.id)">包装登记</button>
              </span>
              <button
                v-if="isAdmin && logistics[o.id]!.status === 'PACKING' && logistics[o.id]!.packagedAccumulated > 0 && !logistics[o.id]!.shippingTriggered"
                :disabled="busy === o.id"
                @click="doTriggerShip(o.id)"
              >触发发货</button>
              <span v-if="isLogistics && logistics[o.id]!.shippingTriggered && logistics[o.id]!.status !== 'COMPLETED'" class="inline-form">
                <input v-model="shipQty[o.id]" type="number" min="1" placeholder="数量" />
                <button :disabled="busy === o.id" @click="doShip(o.id)">发货登记</button>
              </span>
            </template>
            <span v-else class="muted">—</span>
          </td>
        </tr>
      </tbody>
    </table>
  </section>
</template>
