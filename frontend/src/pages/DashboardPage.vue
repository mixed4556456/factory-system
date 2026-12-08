<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import StatusBadge from '../components/StatusBadge.vue'
import { ORDER_STATUS } from '../lib/status'
import {
  me,
  getDashboard,
  Actor,
  DashboardView,
  ApiClientError
} from '../lib/api'

// 管理员看板（R21 M）：状态计数/生产进度/利润汇总。空数据显 0、不造数（服务端保证）。
const user = ref<Actor | null>(null)
const loading = ref(false)
const errorMsg = ref('')
const data = ref<DashboardView | null>(null)

const isAdmin = computed(() => user.value?.role === 'ADMIN')

async function refresh() {
  loading.value = true
  errorMsg.value = ''
  try {
    data.value = await getDashboard()
  } catch (err) {
    errorMsg.value = err instanceof ApiClientError ? err.message : '加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    user.value = (await me()).user
  } catch {
    user.value = null
  }
  if (isAdmin.value) await refresh()
})
</script>

<template>
  <section class="page">
    <div class="page-head">
      <h2>管理员看板</h2>
      <button v-if="isAdmin" @click="refresh">刷新</button>
    </div>
    <p class="hint" v-if="user && !isAdmin">看板仅管理员可见。</p>
    <p class="hint" v-if="!user">请先以管理员登录。</p>
    <p class="error" v-if="errorMsg">{{ errorMsg }}</p>

    <template v-if="isAdmin && data">
      <h3>订单状态计数</h3>
      <div class="status-grid">
        <div v-for="c in data.orderStatusCounts" :key="c.status" class="status-cell">
          <StatusBadge :value="c.status" :map="ORDER_STATUS" />
          <div class="status-count">{{ c.count }}</div>
        </div>
      </div>

      <h3>生产进度</h3>
      <table>
        <thead>
          <tr><th>任务数</th><th>任务量合计</th><th>反馈累计</th><th>完成率</th></tr>
        </thead>
        <tbody>
          <tr>
            <td>{{ data.production.taskCount }}</td>
            <td>{{ data.production.taskQuantity }}</td>
            <td>{{ data.production.feedbackTotal }}</td>
            <td>{{ data.production.taskQuantity > 0
              ? Math.round(data.production.feedbackTotal / data.production.taskQuantity * 100) + '%'
              : '—' }}</td>
          </tr>
        </tbody>
      </table>

      <h3>利润汇总（口径同 R15）</h3>
      <table>
        <thead>
          <tr><th>销售额</th><th>采购成本</th><th>生产成本</th><th>利润</th></tr>
        </thead>
        <tbody>
          <tr>
            <td>¥{{ data.profit.salesAmount }}</td>
            <td>¥{{ data.profit.purchaseCost }}</td>
            <td>¥{{ data.profit.productionCost }}</td>
            <td :class="Number(data.profit.profit) < 0 ? 'neg' : 'pos'">¥{{ data.profit.profit }}</td>
          </tr>
        </tbody>
      </table>
    </template>
    <p class="hint" v-else-if="isAdmin && !loading">加载中…</p>
  </section>
</template>

<style scoped>
.status-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(160px, 1fr));
  gap: 10px;
  margin-bottom: 16px;
}
.status-cell {
  border: 1px solid #e0e0e0;
  border-radius: 8px;
  padding: 10px;
  text-align: center;
}
.status-count {
  font-size: 22px;
  font-weight: 600;
  margin-top: 6px;
}
.neg {
  color: #2e7d32;
}
.pos {
  color: inherit;
}
</style>
