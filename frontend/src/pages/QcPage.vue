<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import StatusBadge from '../components/StatusBadge.vue'
import { QC_STATUS } from '../lib/status'
import {
  me,
  Actor,
  listQcRecords,
  dispatchQc,
  recordQcInspection,
  decideQc,
  listProductionTasks,
  ProductionTask,
  QcRecord,
  ApiClientError
} from '../lib/api'

// 质检页（R09 M）。职责分离在服务端守卫：QC 保存 ≠ 放行，只有 ADM PASS 后的放行量可供给包装。
const records = ref<QcRecord[]>([])
const loading = ref(false)
const errorMsg = ref('')
const unknownResult = ref(false)
const resultMsg = ref('')
const user = ref<Actor | null>(null)

const isAdmin = computed(() => user.value?.role === 'ADMIN')
const isQc = computed(() => user.value?.role === 'QC')

// 下发质检（仅 ADM）：可选任务 = 已完成反馈且未下发质检
const showDispatch = ref(false)
const tasks = ref<ProductionTask[]>([])
const dispatchTaskId = ref('')
const dispatchNote = ref('')
const dispatchSubmitting = ref(false)

// 录入（仅 QC）
const inspectTarget = ref<QcRecord | null>(null)
const inspectedQty = ref('')
const qualifiedQty = ref('')
const unqualifiedQty = ref('')
const inspectSubmitting = ref(false)

async function refresh() {
  loading.value = true
  errorMsg.value = ''
  unknownResult.value = false
  try {
    const res = await listQcRecords()
    records.value = res.qcRecords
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

async function openDispatch() {
  errorMsg.value = ''
  resultMsg.value = ''
  showDispatch.value = true
  dispatchTaskId.value = ''
  dispatchNote.value = ''
  try {
    const res = await listProductionTasks()
    const dispatched = new Set(records.value.map(r => r.taskId))
    tasks.value = res.tasks.filter(t => t.status === 'FEEDBACK_DONE' && !dispatched.has(t.id))
  } catch (e) {
    handleApiError(e)
  }
}

async function submitDispatch() {
  errorMsg.value = ''
  unknownResult.value = false
  if (!dispatchTaskId.value) {
    errorMsg.value = '请选择生产任务'
    return
  }
  dispatchSubmitting.value = true
  try {
    const res = await dispatchQc(dispatchTaskId.value, dispatchNote.value.trim() || undefined)
    resultMsg.value = `已下发质检（任务 ${res.qcRecord.taskNo}），订单进入 PENDING_QC`
    showDispatch.value = false
    await refresh()
  } catch (e) {
    handleApiError(e)
  } finally {
    dispatchSubmitting.value = false
  }
}

function openInspect(r: QcRecord) {
  inspectTarget.value = r
  inspectedQty.value = String(r.producedQuantity ?? '')
  qualifiedQty.value = String(r.producedQuantity ?? '')
  unqualifiedQty.value = '0'
  resultMsg.value = ''
}

async function submitInspect() {
  errorMsg.value = ''
  unknownResult.value = false
  if (!inspectTarget.value) return
  const ins = Number(inspectedQty.value)
  const qual = Number(qualifiedQty.value)
  const unq = Number(unqualifiedQty.value)
  if (!Number.isInteger(ins) || ins <= 0) {
    errorMsg.value = '检验量必须为正整数'
    return
  }
  if (qual + unq !== ins) {
    errorMsg.value = '合格量 + 不合格量必须等于检验量'
    return
  }
  inspectSubmitting.value = true
  try {
    await recordQcInspection(inspectTarget.value.id, {
      inspectedQuantity: ins,
      qualifiedQuantity: qual,
      unqualifiedQuantity: unq
    })
    resultMsg.value = '检验结果已保存（待管理员决策，保存不等于放行）'
    inspectTarget.value = null
    await refresh()
  } catch (e) {
    handleApiError(e)
  } finally {
    inspectSubmitting.value = false
  }
}

async function submitPass(r: QcRecord) {
  errorMsg.value = ''
  unknownResult.value = false
  try {
    const res = await decideQc(r.id, 'PASS')
    resultMsg.value = `已 PASS 放行 ${res.qcRecord.releasedQuantity} 件，订单进入 QC_DONE`
    await refresh()
  } catch (e) {
    handleApiError(e)
  }
}

onMounted(async () => {
  try {
    const res = await me()
    user.value = res.user
  } catch {
    user.value = null
  }
  await refresh()
})
</script>

<template>
  <section>
    <div class="page-head">
      <h2>质检</h2>
      <button v-if="isAdmin" @click="openDispatch">下发质检</button>
    </div>

    <p v-if="errorMsg" class="error" :class="{ unknown: unknownResult }" role="alert">{{ errorMsg }}</p>
    <p v-if="resultMsg" class="hint" role="status">{{ resultMsg }}</p>

    <p v-if="loading" class="hint">加载中…</p>
    <p v-else-if="!records.length && !errorMsg" class="hint">暂无质检单。管理员在"生产任务完成反馈"后下发质检。</p>

    <table v-else class="data-table">
      <thead>
        <tr>
          <th>任务号</th>
          <th>订单</th>
          <th>任务量</th>
          <th>有效产量</th>
          <th>检验量</th>
          <th>合格</th>
          <th>不合格</th>
          <th>放行量</th>
          <th>状态</th>
          <th>操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="r in records" :key="r.id">
          <td>{{ r.taskNo }}</td>
          <td>{{ r.orderNo }}</td>
          <td>{{ r.taskQuantity }}</td>
          <td>{{ r.producedQuantity }}</td>
          <td>{{ r.inspectedQuantity ?? '—' }}</td>
          <td>{{ r.qualifiedQuantity ?? '—' }}</td>
          <td>{{ r.unqualifiedQuantity ?? '—' }}</td>
          <td>{{ r.releasedQuantity }}</td>
          <td><StatusBadge :value="r.status" :map="QC_STATUS" /></td>
          <td>
            <button v-if="isQc && r.status === 'PENDING_RECORD'" class="link-btn" @click="openInspect(r)">录入检验</button>
            <button v-if="isAdmin && r.status === 'RECORDED'" class="link-btn" @click="submitPass(r)">PASS 放行</button>
          </td>
        </tr>
      </tbody>
    </table>

    <div v-if="inspectTarget" class="modal-overlay" @click.self="inspectTarget = null">
      <div class="modal-card">
        <div class="modal-head">
      <h3>录入检验（{{ inspectTarget.taskNo }}，有效产量 {{ inspectTarget.producedQuantity }} 件）</h3>
          <button type="button" class="modal-close" @click="inspectTarget = null">×</button>
        </div>
      <p class="hint">M 阶段仅支持全合格录入；保存后仍需管理员 PASS 才放行（保存 ≠ 放行）。</p>
      <form @submit.prevent="submitInspect">
        <label>
          检验量（正整数，≤ 可检量）
          <input v-model="inspectedQty" type="number" min="1" step="1" />
        </label>
        <label>
          合格量
          <input v-model="qualifiedQty" type="number" min="0" step="1" />
        </label>
        <label>
          不合格量（M 阶段须为 0）
          <input v-model="unqualifiedQty" type="number" min="0" step="1" />
        </label>
        <div class="form-actions">
          <button type="submit" :disabled="inspectSubmitting">{{ inspectSubmitting ? '提交中…' : '保存' }}</button>
          <button type="button" class="secondary" @click="inspectTarget = null">取消</button>
        </div>
      </form>
          </div>
    </div>

    <div v-if="showDispatch" class="modal-overlay" @click.self="showDispatch = false">
      <div class="modal-card">
        <div class="modal-head">
      <h3>下发质检（每任务一次，前提：生产任务已完成反馈）</h3>
          <button type="button" class="modal-close" @click="showDispatch = false">×</button>
        </div>
      <p class="hint" v-if="!tasks.length">暂无可下发任务：需生产任务完成反馈且未下发过质检。</p>
      <form @submit.prevent="submitDispatch">
        <label>
          生产任务
          <select v-model="dispatchTaskId">
            <option value="" disabled>请选择任务</option>
            <option v-for="t in tasks" :key="t.id" :value="t.id">
              {{ t.taskNo }}（订单 {{ t.orderNo }}，完成 {{ t.feedbackAccumulated }}/{{ t.quantity }}）
            </option>
          </select>
        </label>
        <label>
          备注（可选）
          <input v-model="dispatchNote" type="text" maxlength="255" />
        </label>
        <div class="form-actions">
          <button type="submit" :disabled="dispatchSubmitting">{{ dispatchSubmitting ? '提交中…' : '下发' }}</button>
          <button type="button" class="secondary" @click="showDispatch = false">取消</button>
        </div>
      </form>
          </div>
    </div>
  </section>
</template>
