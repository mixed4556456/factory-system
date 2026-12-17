<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  me,
  Actor,
  listPartInventory,
  listProductInventory,
  listInventoryLogs,
  adjustPartInventory,
  adjustProductInventory,
  newIdempotencyKey,
  ApiClientError,
  InventoryItem,
  InventoryLog
} from '../lib/api'

// 库存页（R13/R14 M）。口径在服务端：delta≠0、原因必填、非负守卫、幂等键绑定资源与意图；
// 库存不随到货/投产/包装/发货自动增减（08_业务规则参考.md §8）。
const user = ref<Actor | null>(null)
const loading = ref(false)
const errorMsg = ref('')
const resultMsg = ref('')
const unknownResult = ref(false)

const keyword = ref('')
const partItems = ref<InventoryItem[]>([])
const productItems = ref<InventoryItem[]>([])
const logs = ref<InventoryLog[]>([])

const isAdmin = computed(() => user.value?.role === 'ADMIN')
// 分区可见性（体验层；接口读权限=登录即可，写权限仍由服务端 ADMIN 校验）
const role = computed(() => user.value?.role ?? null)
const showParts = computed(() => role.value === 'ADMIN' || role.value === 'PURCHASING')
const showProducts = computed(() => role.value === 'ADMIN' || role.value === 'LOGISTICS')
const showLogs = computed(() => role.value !== null)

// 配件调整表单（按 partId 存草稿）
const partDelta = ref<Record<string, string>>({})
const partReason = ref<Record<string, string>>({})
// 成品调整表单（新增/调整共用一行草稿）
const prodName = ref('')
const prodSpec = ref('')
const prodSource = ref('')
const prodDelta = ref('')
const prodReason = ref('')

async function refresh() {
  loading.value = true
  errorMsg.value = ''
  try {
    const [p, pr, l] = await Promise.all([
      listPartInventory(keyword.value),
      listProductInventory(keyword.value),
      listInventoryLogs(keyword.value, 30)
    ])
    partItems.value = p.items ?? []
    productItems.value = pr.items ?? []
    logs.value = l.logs ?? []
  } catch (err) {
    errorMsg.value = err instanceof ApiClientError ? err.message : '加载失败'
  } finally {
    loading.value = false
  }
}

async function run(confirmText: string, action: () => Promise<string>) {
  if (!window.confirm(confirmText)) return
  errorMsg.value = ''
  resultMsg.value = ''
  unknownResult.value = false
  try {
    resultMsg.value = await action()
    await refresh()
  } catch (err) {
    if (err instanceof ApiClientError && err.unknown) {
      // R24（A31）：结果未知——保留草稿与原幂等键（key 重试语义在 action 内处理），不得报成功
      unknownResult.value = true
    }
    errorMsg.value = err instanceof ApiClientError ? err.message : '操作失败'
  }
}

// ---------- R24 弱网：幂等键与结果未知语义 ----------
// 结果未知（网络中断）时保留同一幂等键供重试（同键重试 → 服务端重放或去重，不会重复扣减）；
// 明确成功或明确业务失败（4xx）后换新键。
const pendingPartKeys = ref<Record<string, string>>({})
const pendingProductKey = ref('')

function partKey(partId: string): string {
  if (!pendingPartKeys.value[partId]) pendingPartKeys.value[partId] = newIdempotencyKey()
  return pendingPartKeys.value[partId]
}
function releasePartKey(partId: string) {
  delete pendingPartKeys.value[partId]
}
function productKey(): string {
  if (!pendingProductKey.value) pendingProductKey.value = newIdempotencyKey()
  return pendingProductKey.value
}
function releaseProductKey() {
  pendingProductKey.value = ''
}

const doAdjustPart = (item: InventoryItem) => {
  const delta = Number(partDelta.value[item.partId!])
  const reason = (partReason.value[item.partId!] ?? '').trim()
  if (!item.inventoryId && delta <= 0) {
    errorMsg.value = '首次建账只能正数入库'
    return
  }
  if (!Number.isInteger(delta) || delta === 0) {
    errorMsg.value = '调整数量必须为非 0 整数'
    return
  }
  if (!reason) {
    errorMsg.value = '调整原因必填'
    return
  }
  return run(`确认调整配件「${item.displayName}」库存 ${delta > 0 ? '+' : ''}${delta}（原因：${reason}）？`, async () => {
    try {
      const res = await adjustPartInventory(item.partId!, partKey(item.partId!), delta, reason)
      releasePartKey(item.partId!) // 明确成功 → 键完成使命
      partDelta.value[item.partId!] = ''
      partReason.value[item.partId!] = ''
      return res.adjustment.replayed
        ? '重复请求已重放，余量未变'
        : `调整成功：${res.adjustment.beforeQuantity} → ${res.adjustment.afterQuantity}`
    } catch (err) {
      // R24：结果未知保留同键（重试同键）；明确业务失败换新键
      const unknown = err instanceof ApiClientError && err.unknown
      if (!unknown) releasePartKey(item.partId!)
      throw err
    }
  })
}

const doAdjustProduct = () => {
  const delta = Number(prodDelta.value)
  const reason = prodReason.value.trim()
  if (!prodName.value.trim()) {
    errorMsg.value = '成品名称必填'
    return
  }
  if (!Number.isInteger(delta) || delta === 0) {
    errorMsg.value = '调整数量必须为非 0 整数'
    return
  }
  if (!reason) {
    errorMsg.value = '调整原因必填'
    return
  }
  return run(`确认调整成品「${prodName.value.trim()}」库存 ${delta > 0 ? '+' : ''}${delta}（原因：${reason}）？`, async () => {
    try {
      const res = await adjustProductInventory(productKey(), {
        productName: prodName.value.trim(),
        spec: prodSpec.value.trim() || undefined,
        source: prodSource.value.trim() || undefined,
        delta,
        reason
      })
      releaseProductKey() // 明确成功 → 键完成使命
      prodDelta.value = ''
      prodReason.value = ''
      return res.adjustment.replayed
        ? '重复请求已重放，余量未变'
        : `调整成功：${res.adjustment.beforeQuantity} → ${res.adjustment.afterQuantity}`
    } catch (err) {
      const unknown = err instanceof ApiClientError && err.unknown
      if (!unknown) releaseProductKey()
      throw err
    }
  })
}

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
    <h2>库存（配件 / 成品）</h2>
    <p class="muted">
      库存仅手工调整（不随到货/投产/包装/发货自动增减）。调整需原因必填、数量非 0、余量不可为负；
      每笔调整绑定幂等键，重复提交不会重复累计。身份：配件按产品，成品按「名称+规格+来源」。
    </p>

    <div class="toolbar">
      <input v-model="keyword" type="text" placeholder="按名称/规格搜索" @keyup.enter="refresh" />
      <button :disabled="loading" @click="refresh">搜索</button>
    </div>

    <p v-if="unknownResult" class="warn">请求结果未知（网络中断）。草稿与原幂等键已保留：请先刷新核实库存，再点原按钮重试（同键重试不会重复扣减）。</p>
    <p v-if="!user" class="warn">尚未登录：库存数据与操作需要登录后可见。</p>
    <p v-if="errorMsg" class="error">{{ errorMsg }}</p>
    <p v-if="resultMsg" class="ok">{{ resultMsg }}</p>

    <template v-if="showParts">
      <h3>配件库存</h3>
    <table class="data-table">
      <thead>
        <tr>
          <th>名称</th>
          <th>规格</th>
          <th>当前余量</th>
          <th v-if="isAdmin">调整（数量 / 原因）</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="it in partItems" :key="it.partId ?? it.displayName">
          <td>{{ it.displayName }}</td>
          <td>{{ it.spec ?? '—' }}</td>
          <td>{{ it.quantity ?? '未建账' }}</td>
          <td v-if="isAdmin" class="actions">
            <span class="inline-form">
              <input v-model="partDelta[it.partId!]" type="number" placeholder="±数量" style="width:90px" />
              <input v-model="partReason[it.partId!]" type="text" placeholder="原因" style="width:140px" />
              <button :disabled="loading" @click="doAdjustPart(it)">调整</button>
            </span>
          </td>
        </tr>
      </tbody>
    </table>
    </template>

    <template v-if="showProducts">
      <h3>成品库存</h3>
    <table v-if="productItems.length" class="data-table">
      <thead>
        <tr>
          <th>名称</th>
          <th>规格</th>
          <th>来源</th>
          <th>当前余量</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="it in productItems" :key="it.productKey ?? it.displayName">
          <td>{{ it.displayName }}</td>
          <td>{{ it.spec ?? '—' }}</td>
          <td>{{ it.source ?? '—' }}</td>
          <td>{{ it.quantity }}</td>
        </tr>
      </tbody>
    </table>
    <p v-else class="muted">暂无成品库存身份（首次调整时自动建账）。</p>
    </template>

    <template v-if="isAdmin">
      <h3>成品调整</h3>
      <div class="toolbar">
        <input v-model="prodName" type="text" placeholder="成品名称*" />
        <input v-model="prodSpec" type="text" placeholder="规格" />
        <input v-model="prodSource" type="text" placeholder="来源（可选）" />
        <input v-model="prodDelta" type="number" placeholder="±数量" style="width:90px" />
        <input v-model="prodReason" type="text" placeholder="原因*" />
        <button :disabled="loading" @click="doAdjustProduct">调整</button>
      </div>
    </template>

    <template v-if="showLogs">
      <h3>库存流水</h3>
    <table v-if="logs.length" class="data-table">
      <thead>
        <tr>
          <th>类别</th>
          <th>名称</th>
          <th>调整</th>
          <th>变更前</th>
          <th>变更后</th>
          <th>原因</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="l in logs" :key="l.logId">
          <td>{{ l.inventoryType === 'PART' ? '配件' : '成品' }}</td>
          <td>{{ l.displayName }}</td>
          <td>{{ l.delta > 0 ? '+' : '' }}{{ l.delta }}</td>
          <td>{{ l.beforeQuantity }}</td>
          <td>{{ l.afterQuantity }}</td>
          <td>{{ l.reason }}</td>
        </tr>
      </tbody>
    </table>
    <p v-else class="muted">暂无流水。</p>
    </template>
  </section>
</template>
