<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import StatusBadge from '../components/StatusBadge.vue'
import { TASK_STATUS } from '../lib/status'
import {
  me,
  Actor,
  listOrders,
  listProductionTasks,
  createProductionTask,
  submitProductionFeedback,
  setPriceVisibility,
  listDepartments,
  listEmployees,
  Department,
  Employee,
  ProductionTask,
  ApiClientError
} from '../lib/api'

// 生产页（R07 下发/反馈 + R08 单价开关）。
// 权限、部门资源范围、单价字段裁剪全部在服务端；前端只按后端返回的字段渲染（unitPrice 为 null 即不显示）。
const tasks = ref<ProductionTask[]>([])
const loading = ref(false)
const errorMsg = ref('')
const unknownResult = ref(false)
const resultMsg = ref('')
const user = ref<Actor | null>(null)

const isAdmin = computed(() => user.value?.role === 'ADMIN')
const isProduction = computed(() => user.value?.role === 'PRODUCTION')

// 下发表单（仅 ADMIN）
const showForm = ref(false)
const formOrderId = ref('')
const formProcess = ref('')
const formDepartmentId = ref('')
const formEmployeeId = ref('')
const formQuantity = ref('')
const formUnitPrice = ref('')
const formDueDate = ref('')
const formPriceVisible = ref(false)
const orders = ref<{ id: string; orderNo: string; quantity: number }[]>([])
const departments = ref<Department[]>([])
const employees = ref<Employee[]>([])
const submitting = ref(false)

// 反馈（仅 PRODUCTION，本人部门任务）
const feedbackTarget = ref<ProductionTask | null>(null)
const feedbackQuantity = ref('')
const feedbackNote = ref('')
const feedbackSubmitting = ref(false)

async function refresh() {
  loading.value = true
  errorMsg.value = ''
  unknownResult.value = false
  try {
    const res = await listProductionTasks()
    tasks.value = res.tasks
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
    const [o, d, emp] = await Promise.all([listOrders('', 0, 100), listDepartments(), listEmployees()])
    // M：一订单一生产任务；且采购全部到货才能下发（服务端最终守卫）
    const tasked = new Set<string>(tasks.value.map(t => t.orderId))
    // 可下发订单：状态为待生产（采购已全部到货，服务端最终守卫）
    orders.value = o.orders
      .filter(x => x.status === 'PENDING_PRODUCTION' && !tasked.has(x.id))
      .map(x => ({ id: x.id, orderNo: x.orderNo, quantity: x.quantity }))
    departments.value = d.departments.filter(x => x.active)
    employees.value = emp.employees.filter(x => x.active)
  } catch (e) {
    handleApiError(e)
  }
}

function openForm() {
  showForm.value = true
  resultMsg.value = ''
  loadFormData()
}

// 数量锁定：生产数量与订单一一对应，选订单后自动带出且不可修改（后端强校验）
watch(() => formOrderId.value, (id) => {
  const o = orders.value.find(x => x.id === id)
  formQuantity.value = o ? String(o.quantity) : ''
})
}

function openFeedback(t: ProductionTask) {
  feedbackTarget.value = t
  feedbackQuantity.value = ''
  feedbackNote.value = ''
  resultMsg.value = ''
}

async function submitDispatch() {
  errorMsg.value = ''
  unknownResult.value = false
  if (!formOrderId.value || !formDepartmentId.value || !formEmployeeId.value) {
    errorMsg.value = '请选择订单、部门与员工'
    return
  }
  if (!formProcess.value.trim()) {
    errorMsg.value = '工艺不能为空'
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
  if (!formDueDate.value) {
    errorMsg.value = '请选择交期'
    return
  }
  submitting.value = true
  try {
    const res = await createProductionTask({
      orderId: formOrderId.value,
      process: formProcess.value.trim(),
      departmentId: formDepartmentId.value,
      employeeId: formEmployeeId.value,
      quantity: qty,
      unitPrice: price.toFixed(2),
      dueDate: formDueDate.value,
      priceVisible: formPriceVisible.value
    })
    resultMsg.value = `已下发生产任务 ${res.task.taskNo}，订单进入 IN_PRODUCTION`
    showForm.value = false
    formOrderId.value = ''
    formProcess.value = ''
    formDepartmentId.value = ''
    formEmployeeId.value = ''
    formQuantity.value = ''
    formUnitPrice.value = ''
    formDueDate.value = ''
    formPriceVisible.value = false
    await refresh()
  } catch (e) {
    handleApiError(e)
  } finally {
    submitting.value = false
  }
}

async function submitFeedback() {
  errorMsg.value = ''
  unknownResult.value = false
  if (!feedbackTarget.value) return
  const qty = Number(feedbackQuantity.value)
  if (!Number.isInteger(qty) || qty <= 0) {
    errorMsg.value = '反馈数量必须为正整数'
    return
  }
  feedbackSubmitting.value = true
  try {
    const res = await submitProductionFeedback(feedbackTarget.value.id, {
      quantity: qty,
      note: feedbackNote.value.trim() || undefined
    })
    const f = res.feedback
    resultMsg.value = `反馈成功：有效完成 ${f.feedbackAccumulated}/${f.taskQuantity}`
      + (f.taskStatus === 'FEEDBACK_DONE' ? '，任务已完成' : '')
    feedbackTarget.value = null
    await refresh()
  } catch (e) {
    handleApiError(e)
  } finally {
    feedbackSubmitting.value = false
  }
}

async function togglePrice(t: ProductionTask) {
  errorMsg.value = ''
  unknownResult.value = false
  try {
    await setPriceVisibility(t.id, !t.priceVisible)
    resultMsg.value = `任务 ${t.taskNo} 单价开关已${t.priceVisible ? '关闭' : '开启'}`
    if (!t.priceVisible) showPriceToast(t.taskNo)
    await refresh()
  } catch (e) {
    handleApiError(e)
  }
}

// R08 角落提醒：开启单价后固定在右下角提示，避免忘记关闭
const priceToast = ref('')
let priceToastTimer: ReturnType<typeof setTimeout> | undefined

function showPriceToast(taskNo: string) {
  priceToast.value = `任务 ${taskNo} 的单价已对生产部门可见，请记得在核对后关闭开关。`
  if (priceToastTimer) clearTimeout(priceToastTimer)
  priceToastTimer = setTimeout(() => (priceToast.value = ''), 12000)
}

function dismissPriceToast() {
  priceToast.value = ''
  if (priceToastTimer) clearTimeout(priceToastTimer)
}

function remaining(t: ProductionTask): number {
  return t.quantity - t.feedbackAccumulated
}

onMounted(async () => {
  try {
    const res = await me()
    user.value = res.user
  } catch {
    user.value = null
  }
  await refresh()
  // 进页时若已有任务单价处于开启状态，持久提醒（不自动消失）
  const onCount = tasks.value.filter(t => t.priceVisible).length
  if (onCount > 0 && isAdmin.value) {
    priceToast.value = `当前有 ${onCount} 个任务的单价处于开启状态，生产部门可见。`
  }
})
</script>

<template>
  <section>
    <div class="page-head">
      <h2>生产任务</h2>
      <button v-if="isAdmin" @click="openForm">下发生产</button>
    </div>

    <p v-if="errorMsg" class="error" :class="{ unknown: unknownResult }" role="alert">{{ errorMsg }}</p>
    <p v-if="resultMsg" class="hint" role="status">{{ resultMsg }}</p>

    <p v-if="loading" class="hint">加载中…</p>
    <p v-else-if="!tasks.length && !errorMsg" class="hint">暂无生产任务。</p>

    <table v-else class="data-table">
      <thead>
        <tr>
          <th>任务号</th>
          <th>关联订单</th>
          <th>配件</th>
          <th>工艺</th>
          <th>部门</th>
          <th>负责人</th>
          <th>任务量</th>
          <th>有效完成</th>
          <th>单价</th>
          <th>状态</th>
          <th>操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="t in tasks" :key="t.id">
          <td>{{ t.taskNo }}</td>
          <td>{{ t.orderNo }}</td>
          <td>{{ t.partNo }} {{ t.partName }}</td>
          <td>{{ t.process }}</td>
          <td>{{ t.departmentName }}</td>
          <td>{{ t.employeeName }}</td>
          <td>{{ t.quantity }}</td>
          <td>{{ t.feedbackAccumulated }}</td>
          <!-- R08：unitPrice 为 null 表示服务端未下发单价（不靠前端隐藏） -->
          <td>{{ t.unitPrice === null ? '—' : `¥${t.unitPrice}` }}</td>
          <td><StatusBadge :value="t.status" :map="TASK_STATUS" /></td>
          <td>
            <button
              v-if="isProduction && t.status === 'PENDING_FEEDBACK' && remaining(t) > 0"
              class="link-btn"
              @click="openFeedback(t)"
            >生产反馈</button>
            <button v-if="isAdmin" class="link-btn" @click="togglePrice(t)">
              {{ t.priceVisible ? '关闭单价' : '开启单价' }}
            </button>
          </td>
        </tr>
      </tbody>
    </table>

    <!-- 生产反馈弹窗（居中显示，替代长表格下方面板） -->
    <div v-if="feedbackTarget" class="modal-overlay" @click.self="feedbackTarget = null">
      <div class="modal-card">
        <div class="modal-head">
          <h3>生产反馈（{{ feedbackTarget.taskNo }}，任务 {{ feedbackTarget.quantity }} 件，剩余可反馈 {{ remaining(feedbackTarget) }} 件）</h3>
          <button type="button" class="modal-close" @click="feedbackTarget = null">×</button>
        </div>
        <p class="hint">一次反馈表示本次工艺完成量；累计不能超过任务量，超出将被服务端拒绝。</p>
        <form @submit.prevent="submitFeedback">
          <label>
            本次完成数量（正整数）
            <input v-model="feedbackQuantity" type="number" min="1" :max="remaining(feedbackTarget)" step="1" />
          </label>
          <label>
            备注（可选）
            <input v-model="feedbackNote" type="text" maxlength="255" />
          </label>
          <div class="form-actions">
            <button type="submit" :disabled="feedbackSubmitting">{{ feedbackSubmitting ? '提交中…' : '提交反馈' }}</button>
            <button type="button" class="secondary" @click="feedbackTarget = null">取消</button>
          </div>
        </form>
      </div>
    </div>

    <!-- 下发任务弹窗（居中显示） -->
    <div v-if="showForm" class="modal-overlay" @click.self="showForm = false">
      <div class="modal-card">
        <div class="modal-head">
          <h3>下发生产任务（每张订单仅一个任务，前提：采购全部到货）</h3>
          <button type="button" class="modal-close" @click="showForm = false">×</button>
        </div>
        <p class="hint" v-if="!orders.length">暂无可下发订单：需状态为"待生产"（采购全部到货）且尚无生产任务。</p>
        <form @submit.prevent="submitDispatch">
        <label>
          订单
          <select v-model="formOrderId">
            <option value="" disabled>请选择订单</option>
            <option v-for="o in orders" :key="o.id" :value="o.id">{{ o.orderNo }}</option>
          </select>
        </label>
        <label>
          工艺
          <input v-model="formProcess" type="text" maxlength="128" placeholder="如：注塑" />
        </label>
        <label>
          部门
          <select v-model="formDepartmentId">
            <option value="" disabled>请选择部门</option>
            <option v-for="d in departments" :key="d.id" :value="d.id">{{ d.name }}（{{ d.code }}）</option>
          </select>
        </label>
        <label>
          员工（须属于所选部门，服务端校验）
          <select v-model="formEmployeeId">
            <option value="" disabled>请选择员工</option>
            <option v-for="emp in employees.filter(e => e.departmentId === formDepartmentId)" :key="emp.id" :value="emp.id">
              {{ emp.name }}（{{ emp.username }}）
            </option>
          </select>
        </label>
        <label>
          数量（锁定为订单数量）
          <input v-model="formQuantity" type="number" min="1" step="1" disabled />
        </label>
        <label>
          工艺单价（元，最多两位小数）
          <input v-model="formUnitPrice" type="number" min="0" step="0.01" />
        </label>
        <label>
          交期
          <input v-model="formDueDate" type="date" />
        </label>
        <label class="checkbox-label">
          <input v-model="formPriceVisible" type="checkbox" />
          对该部门可见工艺单价（R08 单价开关，默认关闭）
        </label>
        <div class="form-actions">
          <button type="submit" :disabled="submitting">{{ submitting ? '提交中…' : '下发' }}</button>
          <button type="button" class="secondary" @click="showForm = false">取消</button>
        </div>
        </form>
      </div>
    </div>

    <!-- 单价开启提醒（右下角 toast） -->
    <transition name="toast">
      <div v-if="priceToast" class="corner-toast" role="alert">
        <span>{{ priceToast }}</span>
        <button type="button" class="toast-close" @click="dismissPriceToast">×关闭</button>
      </div>
    </transition>
  </section>
</template>
