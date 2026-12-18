<script setup lang="ts">
import { onMounted, ref } from 'vue'
import StatusBadge from '../components/StatusBadge.vue'
import { ORDER_STATUS, timelineEventLabel } from '../lib/status'
import {
  listCustomers,
  listParts,
  listOrders,
  createOrder,
  orderProfit,
  orderTimeline,
  exportOrders,
  me,
  listAttachments,
  uploadAttachment,
  attachmentDownloadUrl,
  AttachmentView,
  Customer,
  Part,
  OrderView,
  ProfitView,
  TimelineEvent,
  ApiClientError
} from '../lib/api'

// 订单页（R03 M）：列表检索 + 建单。守卫在服务端；此页仅消费 operation-summary 语义。
// R15：利润口径（销售额−采购−生产成本）仅管理员可见，字段裁剪在服务端（R08 一致）。
const orders = ref<OrderView[]>([])
const totalElements = ref(0)
const keyword = ref('')
const loading = ref(false)
const errorMsg = ref('')
const unknownResult = ref(false)
const isAdmin = ref(false)

// 主列表分页（10/20/50 切换）
const page = ref(0)
const pageSize = ref(20)
const totalPages = ref(0)
const pageSizes = [10, 20, 50]

function goPage(p: number) {
  if (p < 0 || (totalPages.value > 0 && p >= totalPages.value)) return
  page.value = p
  refresh()
}

function changeSize() {
  page.value = 0
  refresh()
}

function searchNow() {
  page.value = 0
  refresh()
}

async function checkRole() {
  try {
    const res = await me()
    isAdmin.value = res.user.role === 'ADMIN'
  } catch {
    isAdmin.value = false
  }
}

// 统一详情弹窗（时间线/附件/利润 三个标签页，避免行内多按钮混淆）
const detailTarget = ref<OrderView | null>(null)
const detailTab = ref<'timeline' | 'attachments' | 'profit'>('timeline')
const detailLoading = ref(false)
const detailOrderNo = ref('')
const detailEvents = ref<TimelineEvent[]>([])
const detailAttachments = ref<AttachmentView[]>([])
const detailProfit = ref<ProfitView | null>(null)

async function openDetail(o: OrderView, tab: 'timeline' | 'attachments' | 'profit' = 'timeline') {
  detailTarget.value = o
  detailTab.value = tab
  detailLoading.value = true
  detailEvents.value = []
  detailAttachments.value = []
  detailProfit.value = null
  try {
    const tl = await orderTimeline(o.id)
    detailEvents.value = tl.events
    detailOrderNo.value = tl.orderNo
  } catch (e) {
    handleApiError(e)
    detailTarget.value = null
    detailLoading.value = false
    return
  }
  try {
    const at = await listAttachments(o.id)
    detailAttachments.value = at.attachments ?? []
  } catch {
    // 附件加载失败不阻塞详情
  }
  detailLoading.value = false
  if (isAdmin.value) {
    await loadProfitTab(o.id)
  }
}

async function switchDetailTab(tab: 'timeline' | 'attachments' | 'profit') {
  if (!detailTarget.value) return
  detailTab.value = tab
  if (tab === 'profit' && isAdmin.value && detailProfit.value === null && !detailLoading.value) {
    detailLoading.value = true
    await loadProfitTab(detailTarget.value.id)
    detailLoading.value = false
  }
}

async function loadProfitTab(orderId: string) {
  try {
    const res = await orderProfit(orderId)
    detailProfit.value = res.profit
  } catch {
    // 利润失败不阻塞其他标签
    detailProfit.value = null
  }
}

// 附件上传（仅 ADMIN；PDF ≤5MB，失败可重试）
const attachFile = ref<File | null>(null)
const attachUploading = ref(false)

async function submitAttachment() {
  if (!detailTarget.value || !attachFile.value) return
  attachUploading.value = true
  try {
    await uploadAttachment(detailTarget.value.id, attachFile.value)
    attachFile.value = null
    detailLoading.value = true
    const at = await listAttachments(detailTarget.value.id)
    detailAttachments.value = at.attachments ?? []
  } catch (e) {
    errorMsg.value = e instanceof ApiClientError ? e.message : '上传失败'
  } finally {
    attachUploading.value = false
    detailLoading.value = false
  }
}

// R19 导出（仅 ADMIN，后端 403 兜底）
const exporting = ref(false)

async function doExport() {
  exporting.value = true
  errorMsg.value = ''
  unknownResult.value = false
  try {
    await exportOrders(keyword.value)
  } catch (e) {
    handleApiError(e)
  } finally {
    exporting.value = false
  }
}

function fmtTime(at: string): string {
  return new Date(at).toLocaleString('zh-CN', { hour12: false })
}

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
    const res = await listOrders(keyword.value, page.value, pageSize.value)
    orders.value = res.orders
    totalElements.value = res.totalElements
    totalPages.value = Math.max(1, Math.ceil(res.totalElements / pageSize.value))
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
  checkRole()
})
</script>

<template>
  <section>
    <div class="page-head">
      <h2>业务订单</h2>
      <div style="display: flex; gap: 8px">
        <button v-if="isAdmin" @click="doExport" :disabled="exporting">
          {{ exporting ? '导出中…' : '导出 xlsx' }}
        </button>
        <button @click="openForm">新建订单</button>
      </div>
    </div>

    <div class="toolbar">
      <input
        v-model="keyword"
        type="search"
        placeholder="按展示号检索（SO-20261105-0001）"
        @keyup.enter="searchNow"
      />
      <button @click="searchNow">查询</button>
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
          <th>详情</th>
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
          <td><button class="link-btn" @click="openDetail(o)">查看</button></td>
        </tr>
      </tbody>
    </table>
    <p class="hint" v-if="orders.length">共 {{ totalElements }} 条 · 第 {{ page + 1 }} / {{ totalPages }} 页</p>
    <div class="pager" v-if="orders.length">
      <label>
        每页
        <select v-model.number="pageSize" @change="changeSize">
          <option v-for="s in pageSizes" :key="s" :value="s">{{ s }}</option>
        </select>
        条
      </label>
      <button class="secondary" :disabled="page === 0" @click="goPage(page - 1)">上一页</button>
      <button class="secondary" :disabled="page + 1 >= totalPages" @click="goPage(page + 1)">下一页</button>
    </div>

    <!-- 统一详情弹窗：时间线 / 附件 / 利润（利润仅 ADMIN）三个标签页 -->
    <div v-if="detailTarget" class="modal-overlay" @click.self="detailTarget = null" @keydown.esc="detailTarget = null">
      <div class="modal-card" role="dialog" aria-modal="true">
        <div class="modal-head">
          <h3>订单详情 · {{ detailOrderNo || detailTarget.orderNo }}</h3>
          <button type="button" class="modal-close" @click="detailTarget = null">×</button>
        </div>
        <div class="detail-tabs">
          <button
            type="button"
            class="tab-btn"
            :class="{ active: detailTab === 'timeline' }"
            @click="switchDetailTab('timeline')"
          >时间线</button>
          <button
            type="button"
            class="tab-btn"
            :class="{ active: detailTab === 'attachments' }"
            @click="switchDetailTab('attachments')"
          >附件（{{ detailAttachments.length }}）</button>
          <button
            v-if="isAdmin"
            type="button"
            class="tab-btn"
            :class="{ active: detailTab === 'profit' }"
            @click="switchDetailTab('profit')"
          >利润</button>
        </div>

        <!-- 时间线 -->
        <template v-if="detailTab === 'timeline'">
          <p v-if="detailLoading" class="hint">加载中…</p>
          <table v-else class="data-table">
            <thead>
              <tr>
                <th>时间</th>
                <th>事件</th>
                <th>操作者</th>
                <th>数量</th>
                <th>备注</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(e, i) in detailEvents" :key="i">
                <td>{{ fmtTime(e.at) }}</td>
                <td>{{ timelineEventLabel(e.event) }}</td>
                <td>{{ e.actor }}</td>
                <td>{{ e.quantity ?? '—' }}</td>
                <td>{{ e.note ?? '' }}</td>
              </tr>
              <tr class="stage-na">
                <td>—</td>
                <td>电镀：不适用</td>
                <td>—</td>
                <td>—</td>
                <td>—</td>
              </tr>
            </tbody>
          </table>
        </template>

        <!-- 附件 -->
        <template v-else-if="detailTab === 'attachments'">
          <form v-if="isAdmin" @submit.prevent="submitAttachment">
            <label>
              上传 PDF（≤5MB）
              <input
                type="file"
                accept="application/pdf,.pdf"
                @change="(e: Event) => { attachFile = (e.target as HTMLInputElement).files?.[0] ?? null }"
              />
            </label>
            <div class="form-actions">
              <button type="submit" :disabled="attachUploading || !attachFile">
                {{ attachUploading ? '上传中…' : '上传' }}
              </button>
            </div>
          </form>
          <p v-if="!detailAttachments.length" class="hint">暂无附件。</p>
          <table v-else class="data-table">
            <thead>
              <tr><th>文件名</th><th>大小</th><th>上传人</th><th>时间</th><th>操作</th></tr>
            </thead>
            <tbody>
              <tr v-for="a in detailAttachments" :key="a.id">
                <td>{{ a.fileName }}</td>
                <td>{{ (a.sizeBytes / 1024).toFixed(1) }} KB</td>
                <td>{{ a.uploadedByUsername }}</td>
                <td>{{ a.createdAt.slice(0, 19).replace('T', ' ') }}</td>
                <td><a class="link-btn" :href="attachmentDownloadUrl(a.id)" target="_blank">下载</a></td>
              </tr>
            </tbody>
          </table>
        </template>

        <!-- 利润（仅 ADMIN，服务端兜底 403） -->
        <template v-else-if="detailTab === 'profit'">
          <p v-if="detailLoading" class="hint">计算中…</p>
          <table v-else-if="detailProfit" class="data-table">
            <tbody>
              <tr><th>展示号</th><td>{{ detailProfit.orderNo }}</td></tr>
              <tr><th>销售额</th><td>¥{{ detailProfit.salesAmount }}</td></tr>
              <tr><th>采购成本</th><td>¥{{ detailProfit.purchaseCost }}</td></tr>
              <tr><th>生产成本</th><td>¥{{ detailProfit.productionCost }}</td></tr>
              <tr><th>利润</th><td>¥{{ detailProfit.profit }}</td></tr>
              <tr><th>毛利率</th><td>{{ (Number(detailProfit.marginRate) * 100).toFixed(2) }}%</td></tr>
            </tbody>
          </table>
          <p v-else class="hint">利润数据加载失败。</p>
        </template>

        <div class="form-actions">
          <button type="button" class="secondary" @click="detailTarget = null">关闭</button>
        </div>
      </div>
    </div>

    <div v-if="showForm" class="modal-overlay" @click.self="showForm = false">
      <div class="modal-card">
        <div class="modal-head">
      <h3>新建订单</h3>
          <button type="button" class="modal-close" @click="showForm = false">×</button>
        </div>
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
          规格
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
    </div>
  </section>
</template>
