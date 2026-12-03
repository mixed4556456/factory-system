<script setup lang="ts">
import { onMounted, ref } from 'vue'
import StatusBadge from '../components/StatusBadge.vue'
import { ORDER_STATUS } from '../lib/status'
import {
  listCustomers,
  listParts,
  listOrders,
  createOrder,
  Customer,
  Part,
  OrderView,
  ApiClientError
} from '../lib/api'

// 订单页（R03 M）：列表检索 + 建单。守卫在服务端；此页仅消费 operation-summary 语义。
const orders = ref<OrderView[]>([])
const totalElements = ref(0)
const keyword = ref('')
const loading = ref(false)
const errorMsg = ref('')
const unknownResult = ref(false)

const customers = ref<Customer[]>([])
const parts = ref<Part[]>([])
const showForm = ref(false)

const formCustomerId = ref('')
const formPartId = ref('')
const formQuantity = ref('')
const formUnitPrice = ref('')
const formSpec = ref('')
const formDueDate = ref('')
const submitting = ref(false)

async function refresh() {
  loading.value = true
  errorMsg.value = ''
  unknownResult.value = false
  try {
    const res = await listOrders(keyword.value)
    orders.value = res.orders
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

async function loadMasterData() {
  try {
    const [c, p] = await Promise.all([listCustomers(), listParts()])
    customers.value = c.customers.filter(x => x.active)
    parts.value = p.parts.filter(x => x.active)
  } catch (e) {
    // 主数据加载失败只提示，不阻塞列表
    handleApiError(e)
  }
}

function openForm() {
  showForm.value = true
  if (!customers.value.length || !parts.value.length) {
    loadMasterData()
  }
}

async function submitOrder() {
  errorMsg.value = ''
  unknownResult.value = false
  const qty = Number(formQuantity.value)
  if (!formCustomerId.value || !formPartId.value) {
    errorMsg.value = '请选择客户与产品'
    return
  }
  if (!Number.isInteger(qty) || qty <= 0) {
    errorMsg.value = '数量必须为正整数'
    return
  }
  const price = Number(formUnitPrice.value)
  if (Number.isNaN(price) || price < 0) {
    errorMsg.value = '单价必须为非负数'
    return
  }
  if (!formDueDate.value) {
    errorMsg.value = '请选择交期'
    return
  }
  submitting.value = true
  try {
    await createOrder({
      customerId: formCustomerId.value,
      partId: formPartId.value,
      quantity: qty,
      unitPrice: price.toFixed(2),
      spec: formSpec.value.trim() || undefined,
      dueDate: formDueDate.value
    })
    showForm.value = false
    formCustomerId.value = ''
    formPartId.value = ''
    formQuantity.value = ''
    formUnitPrice.value = ''
    formSpec.value = ''
    formDueDate.value = ''
    await refresh()
  } catch (e) {
    handleApiError(e)
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  refresh()
  loadMasterData()
})
</script>

<template>
  <section>
    <div class="page-head">
      <h2>业务订单</h2>
      <button @click="openForm">新建订单</button>
    </div>

    <div class="toolbar">
      <input
        v-model="keyword"
        type="search"
        placeholder="按展示号检索（SO-20261105-0001）"
        @keyup.enter="refresh"
      />
      <button @click="refresh">查询</button>
    </div>

    <p v-if="errorMsg" class="error" :class="{ unknown: unknownResult }" role="alert">{{ errorMsg }}</p>

    <p v-if="loading" class="hint">加载中…</p>
    <p v-else-if="!orders.length && !errorMsg" class="hint">暂无订单。点击"新建订单"创建第一笔。</p>

    <table v-else class="data-table">
      <thead>
        <tr>
          <th>展示号</th>
          <th>客户</th>
          <th>产品</th>
          <th>数量</th>
          <th>单价</th>
          <th>金额</th>
          <th>交期</th>
          <th>状态</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="o in orders" :key="o.id">
          <td>{{ o.orderNo }}</td>
          <td>{{ o.customerName }}</td>
          <td>{{ o.partNo }} {{ o.partName }}</td>
          <td>{{ o.quantity }}</td>
          <td>¥{{ o.unitPrice }}</td>
          <td>¥{{ o.totalAmount }}</td>
          <td>{{ o.dueDate }}</td>
          <td><StatusBadge :value="o.status" :map="ORDER_STATUS" /></td>
        </tr>
      </tbody>
    </table>
    <p class="hint" v-if="orders.length">共 {{ totalElements }} 条</p>

    <div v-if="showForm" class="order-form">
      <h3>新建订单</h3>
      <form @submit.prevent="submitOrder">
        <label>
          客户
          <select v-model="formCustomerId">
            <option value="" disabled>请选择客户</option>
            <option v-for="c in customers" :key="c.id" :value="c.id">{{ c.name }}</option>
          </select>
        </label>
        <label>
          产品
          <select v-model="formPartId">
            <option value="" disabled>请选择产品</option>
            <option v-for="p in parts" :key="p.id" :value="p.id">{{ p.partNo }} {{ p.name }}</option>
          </select>
        </label>
        <label>
          数量（正整数）
          <input v-model="formQuantity" type="number" min="1" step="1" />
        </label>
        <label>
          单价（元，最多两位小数）
          <input v-model="formUnitPrice" type="number" min="0" step="0.01" />
        </label>
        <label>
          规格（可选）
          <input v-model="formSpec" type="text" maxlength="255" />
        </label>
        <label>
          交期
          <input v-model="formDueDate" type="date" />
        </label>
        <div class="form-actions">
          <button type="submit" :disabled="submitting">{{ submitting ? '提交中…' : '提交' }}</button>
          <button type="button" class="secondary" @click="showForm = false">取消</button>
        </div>
      </form>
    </div>
  </section>
</template>
