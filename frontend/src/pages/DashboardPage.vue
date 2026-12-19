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

const progressPct = computed(() => {
  if (!data.value || data.value.production.taskQuantity <= 0) return 0
  return Math.round(data.value.production.feedbackTotal / data.value.production.taskQuantity * 100)
})

const marginPct = computed(() => {
  if (!data.value) return null
  const sales = Number(data.value.profit.salesAmount)
  const cost = Number(data.value.profit.purchaseCost) + Number(data.value.profit.productionCost)
  if (!Number.isFinite(sales) || sales <= 0) return null
  return ((sales - cost) / sales * 100).toFixed(1)
})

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
      <button v-if="isAdmin" :disabled="loading" @click="refresh">{{ loading ? '刷新中…' : '刷新' }}</button>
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

      <div class="dash-cards">
        <div class="kpi-card">
          <p class="kpi-label">生产完成率 <span class="kpi-dot kpi-green"></span></p>
          <p class="kpi-value">{{ data.production.taskQuantity > 0
            ? Math.round(data.production.feedbackTotal / data.production.taskQuantity * 100) + '%'
            : '—' }}</p>
          <div class="kpi-bar"><div class="kpi-green" :style="{ width: progressPct + '%' }"></div></div>
          <p class="kpi-sub">{{ data.production.taskCount }} 个任务 · {{ data.production.feedbackTotal }}/{{ data.production.taskQuantity }} 件已反馈</p>
        </div>
        <div class="kpi-card">
          <p class="kpi-label">利润 <span class="kpi-dot kpi-amber"></span></p>
          <p class="kpi-value">¥{{ data.profit.profit }}</p>
          <div class="kpi-bar"><div class="kpi-amber" :style="{ width: marginPct + '%' }"></div></div>
          <p class="kpi-sub">{{ marginPct !== null ? `毛利率 ${marginPct}%` : '口径同 R15' }}</p>
        </div>
        <div class="kpi-card">
          <p class="kpi-label">销售额 / 成本 <span class="kpi-dot kpi-blue"></span></p>
          <p class="kpi-value" style="font-size: 16px; line-height: 1.7;">
            销售 ¥{{ data.profit.salesAmount }}<br />
            采购 ¥{{ data.profit.purchaseCost }} · 生产 ¥{{ data.profit.productionCost }}
          </p>
          <p class="kpi-sub">采购 + 生产 = 总成本</p>
        </div>
      </div>
    </template>
    <p class="hint" v-else-if="isAdmin && !loading">加载中…</p>
  </section>
</template>

<style scoped>
.status-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(140px, 1fr));
  gap: 10px;
  margin-bottom: 20px;
}
.status-cell {
  background: #fff;
  border: 1px solid #e3e7ee;
  border-radius: 12px;
  padding: 12px;
  text-align: center;
}

/* 窄卡内徽章只保留中文并允许换行，避免英文长码溢出 */
.status-cell :deep(.badge) {
  white-space: normal;
  justify-content: center;
  max-width: 100%;
}

.status-cell :deep(.badge .badge-en) {
  display: none;
}
.status-count {
  font-size: 24px;
  font-weight: 500;
  margin-top: 6px;
}
.dash-cards {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px;
}
@media (max-width: 900px) {
  .dash-cards {
    grid-template-columns: 1fr;
  }
}
</style>
