<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  me,
  listAuditLogs,
  Actor,
  AuditLogView,
  ApiClientError
} from '../lib/api'
import StatusBadge from '../components/StatusBadge.vue'
import { AUDIT_RESULT } from '../lib/status'

// 审计查询页（R23 M，仅 ADMIN）。审计只读；无改删入口（服务端也没有对应路由）。
const user = ref<Actor | null>(null)
const loading = ref(false)
const errorMsg = ref('')
const logs = ref<AuditLogView[]>([])
const totalElements = ref(0)
const page = ref(0)
const actorFilter = ref('')
const pathFilter = ref('')

const isAdmin = computed(() => user.value?.role === 'ADMIN')

async function refresh(p = 0) {
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await listAuditLogs({ actor: actorFilter.value, path: pathFilter.value, page: p })
    logs.value = res.logs ?? []
    totalElements.value = res.totalElements ?? 0
    page.value = p
  } catch (err) {
    errorMsg.value = err instanceof ApiClientError ? err.message : '加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    const res = await me()
    user.value = res.user
  } catch {
    user.value = null
  }
  if (isAdmin.value) await refresh()
})
</script>

<template>
  <section class="page">
    <div class="page-head">
      <h2>审计日志</h2>
      <button v-if="isAdmin" :disabled="loading" @click="refresh()">{{ loading ? '刷新中…' : '刷新' }}</button>
    </div>
    <p class="hint" v-if="user && !isAdmin">审计仅管理员可见。</p>
    <p class="hint" v-if="!user">请先以管理员登录。</p>

    <form v-if="isAdmin" class="filters" @submit.prevent="refresh()">
      <input v-model="actorFilter" placeholder="按操作者过滤" />
      <input v-model="pathFilter" placeholder="按路径过滤（如 /orders）" />
      <button type="submit">查询</button>
    </form>

    <p class="error" v-if="errorMsg">{{ errorMsg }}</p>

    <table v-if="isAdmin && logs.length" class="data-table">
      <thead>
        <tr>
          <th>时间</th>
          <th>Request-Id</th>
          <th>操作者</th>
          <th>角色</th>
          <th>方法</th>
          <th>路径</th>
          <th>状态码</th>
          <th>结果</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="l in logs" :key="l.id">
          <td>{{ l.at.slice(0, 19).replace('T', ' ') }}</td>
          <td class="mono">{{ l.requestId.slice(0, 8) }}…</td>
          <td>{{ l.actorUsername }}</td>
          <td>{{ l.actorRole }}</td>
          <td>{{ l.method }}</td>
          <td class="mono">{{ l.path }}</td>
          <td>{{ l.statusCode }}</td>
          <td><StatusBadge :value="l.result" :map="AUDIT_RESULT" /></td>
        </tr>
      </tbody>
    </table>
    <p class="hint" v-else-if="isAdmin && !loading">暂无记录</p>

    <div v-if="isAdmin && totalElements > logs.length" class="pager">
      <button :disabled="page === 0" @click="refresh(page - 1)">上一页</button>
      <span>第 {{ page + 1 }} 页 / 共 {{ totalElements }} 条</span>
      <button :disabled="(page + 1) * 20 >= totalElements" @click="refresh(page + 1)">下一页</button>
    </div>
  </section>
</template>

<style scoped>
.filters {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.mono {
  font-family: monospace;
}
.result.ok-text {
  color: #2e7d32;
}
.result.err-text {
  color: #c62828;
}
.pager {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-top: 10px;
}
</style>
