<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import StatusBadge from '../components/StatusBadge.vue'
import { EXCEPTION_STATUS } from '../lib/status'
import {
  me,
  listExceptions,
  createExceptionReport,
  replyException,
  listProductionTasks,
  ProductionTask,
  Actor,
  ExceptionReportView,
  ApiClientError
} from '../lib/api'

// 异常上报页（R22 M + R22-S 管理员回复）。资源归属与员工档案校验在服务端；异常记录不改任何业务数量。
const user = ref<Actor | null>(null)
const loading = ref(false)
const errorMsg = ref('')
const resultMsg = ref('')
const reports = ref<ExceptionReportView[]>([])

const resourceId = ref('')
const description = ref('')
const submitting = ref(false)

// 上报资源改为下拉选任务：不再让现场人员手抄 UUID
const myTasks = ref<ProductionTask[]>([])

// 管理员回复（已阅并给建议）
const replyTarget = ref<ExceptionReportView | null>(null)
const replyText = ref('')
const replySubmitting = ref(false)

const isAdmin = computed(() => user.value?.role === 'ADMIN')

// 资源列显示：任务编号优先（现场角色有任务列表时），否则短 UUID
const taskLabel = (id: string) => {
  const t = myTasks.value.find(x => x.id === id)
  return t ? t.taskNo : id.slice(0, 8) + '…'
}

function openReply(r: ExceptionReportView) {
  replyTarget.value = r
  replyText.value = ''
}

async function submitReply() {
  if (!replyTarget.value) return
  if (!replyText.value.trim()) {
    errorMsg.value = '回复内容必填'
    return
  }
  replySubmitting.value = true
  errorMsg.value = ''
  try {
    await replyException(replyTarget.value.id, replyText.value.trim())
    resultMsg.value = '已回复并关闭该异常上报'
    replyTarget.value = null
    await refresh()
  } catch (err) {
    errorMsg.value = err instanceof ApiClientError ? err.message : '回复失败'
  } finally {
    replySubmitting.value = false
  }
}

async function refresh() {
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await listExceptions()
    reports.value = res.exceptionReports ?? []
  } catch (err) {
    errorMsg.value = err instanceof ApiClientError ? err.message : '加载失败'
  } finally {
    loading.value = false
  }
}

async function submit() {
  if (!resourceId.value.trim() || !description.value.trim()) {
    errorMsg.value = '资源 ID 与问题描述必填'
    return
  }
  submitting.value = true
  errorMsg.value = ''
  resultMsg.value = ''
  try {
    const res = await createExceptionReport({
      resourceType: 'PRODUCTION_TASK',
      resourceId: resourceId.value.trim(),
      description: description.value.trim()
    })
    resultMsg.value = '上报成功，状态：' + (res.exceptionReport.status === 'OPEN' ? '待处理' : res.exceptionReport.status)
    resourceId.value = ''
    description.value = ''
    await refresh()
  } catch (err) {
    errorMsg.value = err instanceof ApiClientError ? err.message : '上报失败'
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  try {
    const res = await me()
    user.value = res.user
  } catch {
    user.value = null
  }
  if (user.value && user.value.role !== 'ADMIN') {
    try {
      const res = await listProductionTasks()
      myTasks.value = res.tasks ?? []
    } catch {
      myTasks.value = []
    }
  }
  await refresh()
})
</script>

<template>
  <section class="page">
    <div class="page-head">
      <h2>异常上报</h2>
    </div>
    <p class="hint">生产任务（PRODUCTION_TASK）异常只读引用，不影响业务数量；只能上报本部门资源。</p>
    <p class="hint" v-if="!user">请先登录后上报。</p>

    <form v-if="user && !isAdmin" class="report-form" @submit.prevent="submit">
      <label>生产任务
        <select v-model="resourceId">
          <option value="" disabled>请选择本部门的任务</option>
          <option v-for="t in myTasks" :key="t.id" :value="t.id">
            {{ t.taskNo }}（{{ t.orderNo }} · {{ t.process }}）
          </option>
        </select>
        <span v-if="!myTasks.length" class="hint">暂无可选任务</span>
      </label>
      <label>问题描述
        <textarea v-model="description" rows="3" maxlength="500" placeholder="≤500 字"></textarea>
      </label>
      <button type="submit" :disabled="submitting || !resourceId">提交上报</button>
    </form>

    <p class="error" v-if="errorMsg">{{ errorMsg }}</p>
    <p class="ok" v-if="resultMsg">{{ resultMsg }}</p>

    <h3>上报记录（{{ isAdmin ? '全部部门' : '本部门' }}）</h3>
    <table v-if="reports.length" class="data-table">
      <thead>
        <tr>
          <th>上报人</th>
          <th>部门</th>
          <th>资源类型</th>
          <th>资源</th>
          <th>描述</th>
          <th>状态</th>
          <th>时间</th>
          <th v-if="isAdmin">操作</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="r in reports" :key="r.id">
          <td>{{ r.reportedByUsername }}</td>
          <td>{{ r.departmentName }}</td>
          <td>{{ r.resourceType }}</td>
          <td class="mono">{{ taskLabel(r.resourceId) }}</td>
          <td>
            {{ r.description }}
            <div v-if="r.adminReply" class="reply-box">
              <strong>{{ r.adminReplyByUsername }}</strong> 回复：{{ r.adminReply }}
              <span class="reply-time">{{ r.adminReplyAt?.slice(0, 19).replace('T', ' ') }}</span>
            </div>
          </td>
          <td><StatusBadge :value="r.status" :map="EXCEPTION_STATUS" /></td>
          <td>{{ r.createdAt.slice(0, 19).replace('T', ' ') }}</td>
          <td v-if="isAdmin">
            <button v-if="r.status === 'OPEN'" class="link-btn" @click="openReply(r)">已阅并回复</button>
          </td>
        </tr>
      </tbody>
    </table>
    <p class="hint" v-else-if="!loading">暂无记录</p>

    <div v-if="replyTarget" class="modal-overlay" @click.self="replyTarget = null">
      <div class="modal-card">
        <div class="modal-head">
          <h3>已阅并回复（{{ replyTarget.reportedByUsername }}）</h3>
          <button type="button" class="modal-close" @click="replyTarget = null">×</button>
        </div>
        <p class="hint">原上报：{{ replyTarget.description }}</p>
        <form @submit.prevent="submitReply">
          <label>
            管理员建议（≤500 字，回复后该上报转为已处理）
            <textarea v-model="replyText" rows="4" maxlength="500" placeholder="如：已知悉，安排检修；请暂停该任务操作"></textarea>
          </label>
          <div class="form-actions">
            <button type="submit" :disabled="replySubmitting">{{ replySubmitting ? '提交中…' : '提交回复' }}</button>
            <button type="button" class="secondary" @click="replyTarget = null">取消</button>
          </div>
        </form>
      </div>
    </div>
  </section>
</template>

<style scoped>
.report-form {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-width: 520px;
}
.mono {
  font-family: monospace;
}
.reply-box {
  margin-top: 6px;
  padding: 6px 8px;
  border-left: 3px solid var(--accent, #2563eb);
  background: var(--surface-2, rgba(37, 99, 235, 0.08));
  border-radius: 4px;
  font-size: 12px;
}
.reply-time {
  margin-left: 8px;
  opacity: 0.6;
}
</style>
