<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import StatusBadge from '../components/StatusBadge.vue'
import { EXCEPTION_STATUS } from '../lib/status'
import {
  me,
  listExceptions,
  createExceptionReport,
  Actor,
  ExceptionReportView,
  ApiClientError
} from '../lib/api'

// 异常上报页（R22 M）。资源归属与员工档案校验在服务端；异常记录不改任何业务数量。
const user = ref<Actor | null>(null)
const loading = ref(false)
const errorMsg = ref('')
const resultMsg = ref('')
const reports = ref<ExceptionReportView[]>([])

const resourceId = ref('')
const description = ref('')
const submitting = ref(false)

const isAdmin = computed(() => user.value?.role === 'ADMIN')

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
      <label>生产任务 ID
        <input v-model="resourceId" placeholder="任务 UUID（见生产页任务详情）" />
      </label>
      <label>问题描述
        <textarea v-model="description" rows="3" maxlength="500" placeholder="≤500 字"></textarea>
      </label>
      <button type="submit" :disabled="submitting">提交上报</button>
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
        </tr>
      </thead>
      <tbody>
        <tr v-for="r in reports" :key="r.id">
          <td>{{ r.reportedByUsername }}</td>
          <td>{{ r.departmentName }}</td>
          <td>{{ r.resourceType }}</td>
          <td class="mono">{{ r.resourceId.slice(0, 8) }}…</td>
          <td>{{ r.description }}</td>
          <td><StatusBadge :value="r.status" :map="EXCEPTION_STATUS" /></td>
          <td>{{ r.createdAt.slice(0, 19).replace('T', ' ') }}</td>
        </tr>
      </tbody>
    </table>
    <p class="hint" v-else-if="!loading">暂无记录</p>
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
</style>
