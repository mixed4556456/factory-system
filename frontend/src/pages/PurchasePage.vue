<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import StatusBadge from '../components/StatusBadge.vue'
import { PURCHASE_STATUS } from '../lib/status'
import {
  me,
  Actor,
  listOrders,
  listSuppliers,
  listParts,
  listPurchases,
  createPurchase,
  registerArrival,
  newIdempotencyKey,
  PurchaseView,
  Supplier,
  Part,
  ApiClientError
} from '../lib/api'

// 采购页（R04 M + R05 到货登记）。守卫与幂等在服务端；前端只负责复用幂等键。
// 2026-12-19：登记到货仅物流可见（A07：物流写、管理员可查）；新建采购仅管理员。
const user = ref<Actor | null>(null)
const isAdmin = computed(() => user.value?.role === 'ADMIN')
const isLogistics = computed(() => user.value?.role === 'LOGISTICS')
const purchases = ref<PurchaseView[]>([])
const totalElements = ref(0)
const keyword = ref('')
const loading = ref(false)
const errorMsg = ref('')
const unknownResult = ref(false)

const orders = ref<{ id: string; orderNo: string; quantity: number; partId: string; partName: string }[]>([])
const suppliers = ref<Supplier[]>([])
const parts = ref<Part[]>([])
const showForm = ref(false)

const formOrderId = ref('')
const formSupplierId = ref('')
const formPartId = ref('')
const formQuantity = ref('')
const formUnitPrice = ref('')
const submitting = ref(false)

// 到货登记（R05）：一次业务意图一个键，"结果未知"时保留键重试
const arrivalTarget = ref<PurchaseView | null>(null)
const arrivalQuantity = ref('')
const arrivalNote = ref('')
const arrivalKey = ref('')
const arrivalSubmitting = ref(false)
const arrivalResultMsg = ref('')
const arrivalDone = ref<number | null>(null)
const arrivalRemaining = computed(() =>
  arrivalTarget.value && arrivalDone.value != null
    ? Math.max(0, arrivalTarget.value.quantity - arrivalDone.value)
    : null)

async function refresh() {
  loading.value = true
  errorMsg.value = ''
  unknownResult.value = false
  try {
    const res = await listPurchases(keyword.value)
    purchases.value = res.purchases
    totalElements.value = res.totalElements
  } catch (e) {
    handleApiError(e)
  } finally {
    loading.value = false
  }
}

function handleApiError(e: unknown) {
  if (e instanceof ApiClientError) {
    errorMsg.value = e.message
    unknownResult.value = e.unknown
  } else {
    errorMsg.value = '发生未知错误'
    unknownResult.value = false
  }
}

async function loadFormData() {
  try {
    const [o, s, p] = await Promise.all([listOrders('', 0, 100), listSuppliers(), listParts()])
    // 只允许对尚无采购单的订单建采购（服务端仍有唯一性守卫）
    const purchased = new Set<string>()
    purchases.value.forEach(x => purchased.add(x.orderId))
    orders.value = o.orders.filter(x => !purchased.has(x.id)).map(x => ({ id: x.id, orderNo: x.orderNo, quantity: x.quantity, partId: x.partId, partName: x.partName }))
    suppliers.value = s.suppliers.filter(x => x.active)
    parts.value = p.parts.filter(x => x.active)
  } catch (e) {
    handleApiError(e)
  }
}

function openForm() {
  showForm.value = true
  loadFormData()
}

// 数量/产品类型锁定：选择订单后自动带出且不可修改（后端同样强校验）
const lockedOrder = computed(() => orders.value.find(o => o.id === formOrderId.value) ?? null)
watch(() => formOrderId.value, (id) => {
  const o = orders.value.find(x => x.id === id)
  formQuantity.value = o ? String(o.quantity) : ''
  formPartId.value = o ? o.partId : ''
})

function openArrival(p: PurchaseView) {
  arrivalTarget.value = p
  arrivalQuantity.value = ''
  arrivalNote.value = ''
  arrivalResultMsg.value = ''
  arrivalKey.value = newIdempotencyKey()
  // 拉取已到货累计，展示"还差多少"（多次到货场景）
  listArrivals(p.id).then(res => {
    const done = res.arrivals.reduce((s, a) => s + (a.quantity || 0), 0)
    arrivalDone.value = done
  }).catch(() => {
    arrivalDone.value = null
  })
}

async function submitArrival() {
  errorMsg.value = ''
  unknownResult.value = false
  arrivalResultMsg.value = ''
  if (!arrivalTarget.value) return
  const qty = Number(arrivalQuantity.value)
  if (!Number.isInteger(qty) || qty <= 0) {
    errorMsg.value = '到货数量必须为正整数'
    return
  }
  arrivalSubmitting.value = true
  try {
    const res = await registerArrival({
      purchaseOrderId: arrivalTarget.value.id,
      quantity: qty,
      note: arrivalNote.value.trim() || undefined
    }, arrivalKey.value)
    const a = res.arrival
    arrivalResultMsg.value = (a.replayed ? '（重试命中原记录，未重复计入）' : '')
      + `已登记：累计 ${a.arrivalAccumulated}/${a.purchaseQuantity}`
      + (a.purchaseStatus === 'ARRIVED' ? '，采购单已完成到货' : '')
    arrivalTarget.value = null
    await refresh()
  } catch (e) {
    handleApiError(e)
    // 结果未知时保留同一个幂等键，用户重试即重放同一业务意图；明确失败（如 400）换新键
    if (!(e instanceof ApiClientError) || !e.unknown) {
      arrivalKey.value = newIdempotencyKey()
    }
  } finally {
    arrivalSubmitting.value = false
  }
}

async function submitPurchase() {
  errorMsg.value = ''
  unknownResult.value = false
  if (!formOrderId.value || !formSupplierId.value || !formPartId.value) {
    errorMsg.value = '请选择订单、供应商与配件'
    return
  }
  const qty = Number(formQuantity.value)
  if (!Number.isInteger(qty) || qty <= 0) {
    errorMsg.value = '数量必须为正整数'
    return
  }
  const price = Number(formUnitPrice.value)
  if (Number.isNaN(price) || price < 0) {
    errorMsg.value = '单价必须为非负数'
    return
  }
  submitting.value = true
  try {
    await createPurchase({
      orderId: formOrderId.value,
      supplierId: formSupplierId.value,
      partId: formPartId.value,
      quantity: qty,
      unitPrice: price.toFixed(2)
    })
    showForm.value = false
    formOrderId.value = ''
    formSupplierId.value = ''
    formPartId.value = ''
    formQuantity.value = ''
    formUnitPrice.value = ''
    await refresh()
  } catch (e) {
    handleApiError(e)
  } finally {
    submitting.value = false
  }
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
  <section>
    <div class="page-head">
      <h2>采购单</h2>
      <button v-if="isAdmin" @click="openForm">新建采购</button>
    </div>
    <p class="hint">电镀：不适用（R06 未选做，页面按 .md 标明）</p>

    <div class="toolbar">
      <input
        v-model="keyword"
        type="search"
        placeholder="按采购单号检索（PO-20261106-0001）"
        @keyup.enter="refresh"
      />
      <button @click="refresh">查询</button>
    </div>

    <p v-if="errorMsg" class="error" :class="{ unknown: unknownResult }" role="alert">{{ errorMsg }}</p>

    <p v-if="loading" class="hint">加载中…</p>
    <p v-else-if="!purchases.length && !errorMsg" class="hint">暂无采购单。点击"新建采购"创建第一笔。</p>

    <table v-else class="data-table">
      <thead>
        <tr>
          <th>采购单号</th>
          <th>关联订单</th>
          <th>供应商</th>
          <th>配件</th>
          <th>数量</th>
          <th>单价</th>
          <th>采购成本</th>
          <th>状态</th>
          <th>操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="p in purchases" :key="p.id">
          <td>{{ p.purchaseNo }}</td>
          <td>{{ p.orderNo }}</td>
          <td>{{ p.supplierName }}</td>
          <td>{{ p.partNo }} {{ p.partName }}</td>
          <td>{{ p.quantity }}</td>
          <td>¥{{ p.unitPrice }}</td>
          <td>¥{{ p.totalAmount }}</td>
          <td><StatusBadge :value="p.status" :map="PURCHASE_STATUS" /></td>
          <td>
            <button v-if="isLogistics && p.status === 'PENDING_ARRIVAL'" class="link-btn" @click="openArrival(p)">登记到货</button>
          </td>
        </tr>
      </tbody>
    </table>
    <p class="hint" v-if="purchases.length">共 {{ totalElements }} 条</p>

    <div v-if="arrivalTarget" class="modal-overlay" @click.self="arrivalTarget = null">
      <div class="modal-card">
        <div class="modal-head">
      <h3>登记到货（{{ arrivalTarget.purchaseNo }}，采购 {{ arrivalTarget.quantity }} 件）</h3>
          <button type="button" class="modal-close" @click="arrivalTarget = null">×</button>
        </div>
      <p class="hint">
        网络异常时请勿重复提交新请求——直接重试，系统会复用同一次业务意图（幂等）。
        <template v-if="arrivalDone != null">
          已到 <strong>{{ arrivalDone }}</strong> / 采购 {{ arrivalTarget.quantity }} 件，还差 <strong>{{ arrivalRemaining }}</strong> 件。
        </template>
      </p>
      <form @submit.prevent="submitArrival">
        <label>
          本次到货数量（正整数{{ arrivalRemaining != null ? `，不超过 ${arrivalRemaining}` : '' }}）
          <input v-model="arrivalQuantity" type="number" min="1" step="1" />
        </label>
        <label>
          备注（可选）
          <input v-model="arrivalNote" type="text" maxlength="255" />
        </label>
        <div class="form-actions">
          <button type="submit" :disabled="arrivalSubmitting">{{ arrivalSubmitting ? '提交中…' : '登记' }}</button>
          <button type="button" class="secondary" @click="arrivalTarget = null">取消</button>
        </div>
      </form>
          </div>
    </div>

    <p v-if="arrivalResultMsg" class="hint" role="status">{{ arrivalResultMsg }}</p>

    <div v-if="showForm" class="modal-overlay" @click.self="showForm = false">
      <div class="modal-card">
        <div class="modal-head">
      <h3>新建采购（每张订单仅一张采购单）</h3>
          <button type="button" class="modal-close" @click="showForm = false">×</button>
        </div>
      <p class="hint" v-if="!orders.length">暂无可选订单：每张订单只能对应一张采购单，已有采购单的订单不再显示。</p>
      <form @submit.prevent="submitPurchase">
        <label>
          订单
          <select v-model="formOrderId">
            <option value="" disabled>请选择订单</option>
            <option v-for="o in orders" :key="o.id" :value="o.id">{{ o.orderNo }}</option>
          </select>
        </label>
        <label>
          供应商
          <select v-model="formSupplierId">
            <option value="" disabled>请选择供应商</option>
            <option v-for="s in suppliers" :key="s.id" :value="s.id">{{ s.name }}</option>
          </select>
        </label>
        <label>
          配件（锁定为订单配件）
          <select v-model="formPartId" :disabled="!!formOrderId">
            <option value="" disabled>请选择配件</option>
            <option v-for="p in parts" :key="p.id" :value="p.id">{{ p.partNo }} {{ p.name }}</option>
          </select>
          <span v-if="lockedOrder" class="hint">与订单一致：{{ lockedOrder.partName }}</span>
        </label>
        <label>
          数量（锁定为订单数量）
          <input v-model="formQuantity" type="number" min="1" step="1" disabled />
          <span v-if="lockedOrder" class="hint">与订单一致：{{ lockedOrder.quantity }} 件</span>
        </label>
        <label>
          单价（元，最多两位小数）
          <input v-model="formUnitPrice" type="number" min="0" step="0.01" />
        </label>
        <div class="form-actions">
          <button type="submit" :disabled="submitting">{{ submitting ? '提交中…' : '提交' }}</button>
          <button type="button" class="secondary" @click="showForm = false">取消</button>
        </div>
      </form>
          </div>
    </div>
  </section>
</template>
