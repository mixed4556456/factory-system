<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { listOrders, getDashboard, listExceptions, listPartInventory, listProductInventory, OrderView } from '../lib/api'
import { user, inventoryTotal, setInventoryTotal, INVENTORY_BASELINE } from '../app/session'
import { menusFor } from '../lib/access'
import { ORDER_STATUS } from '../lib/status'
import StatusBadge from '../components/StatusBadge.vue'

// 总览页（方案 B）：问候语 + KPI 卡（ADMIN 用看板口径）+ 最近订单卡片流 + 快捷入口。
// 权限仍在服务端：非 ADMIN 请求 /dashboard 会 403，这里按角色分支不发起该请求。
const orders = ref<OrderView[]>([])
const kpi = ref<{
  total: number
  running: number
  profit: string | null
  marginRate: string | null
} | null>(null)

// 待办提醒（ADMIN）：待质检 / 待发货 / 未处理异常 / 库存基线 / 各部门未处理异常，均来自真实接口数据
const todos = ref<{
  qc: number
  ship: number
  exception: number
  deptExceptions: { dept: string; count: number }[]
} | null>(null)

const inventoryLow = computed(() => inventoryTotal.value != null && inventoryTotal.value < INVENTORY_BASELINE)

const role = computed(() => user.value?.role ?? null)
const isAdmin = computed(() => role.value === 'ADMIN')

const quickLinks = computed(() => menusFor(role.value).filter((m) => m.to !== '/'))

const greeting = computed(() => {
  const h = new Date().getHours()
  const word = h < 6 ? '凌晨好' : h < 12 ? '早上好' : h < 18 ? '下午好' : '晚上好'
  return `${word}，${user.value ? user.value.username : '访客'}`
})

const pendingHint = computed(() => {
  if (!kpi.value) return '欢迎回到工厂协同系统'
  return `当前在产任务 ${kpi.value.running} 个，共 ${kpi.value.total} 笔订单在途`
})

function fmtMoney(v: string | null): string {
  if (!v) return '—'
  const n = Number(v)
  if (!Number.isFinite(n)) return '—'
  return n >= 10000 ? `¥${(n / 10000).toFixed(1)}万` : `¥${Math.round(n)}`
}

const avatarColors = ['#185fa5', '#1a7f37', '#d9a400', '#cf5c4e', '#7c5cbf']
function avatarColor(seed: string): string {
  let sum = 0
  for (const ch of seed) sum += ch.charCodeAt(0)
  return avatarColors[sum % avatarColors.length] ?? '#185fa5'
}

onMounted(async () => {
  try {
    if (isAdmin.value) {
      const d = await getDashboard()
      const total = d.orderStatusCounts.reduce((s, c) => s + c.count, 0)
      const running = (d.orderStatusCounts.find((c) => c.status === 'IN_PRODUCTION')?.count ?? 0)
      const p = d.profit
      const sales = Number(p.salesAmount)
      const cost = Number(p.purchaseCost) + Number(p.productionCost)
      const margin = sales > 0 ? (sales - cost) / sales : null
      kpi.value = { total, running, profit: p.profit, marginRate: margin === null ? null : margin.toFixed(4) }
      const count = (s: string) => d.orderStatusCounts.find((c) => c.status === s)?.count ?? 0
      let exception = 0
      const deptMap = new Map<string, number>()
      try {
        const ex = await listExceptions()
        const open = ex.exceptionReports.filter((e) => e.status === 'OPEN')
        exception = open.length
        open.forEach((e) => {
          deptMap.set(e.departmentName, (deptMap.get(e.departmentName) ?? 0) + 1)
        })
      } catch {
        // 异常列表失败不阻塞其余待办
      }
      // 库存基线（配件+成品总量，基线 100）
      try {
        const [parts, products] = await Promise.all([listPartInventory(), listProductInventory()])
        const sum = (items: { quantity: number | null }[]) =>
          items.reduce((s, i) => s + (i.quantity ?? 0), 0)
        setInventoryTotal(sum(parts.items) + sum(products.items))
      } catch {
        setInventoryTotal(null)
      }
      todos.value = {
        qc: count('PENDING_QC'),
        ship: count('PACKING') + count('SHIPPING'),
        exception,
        deptExceptions: [...deptMap.entries()].map(([dept, c]) => ({ dept, count: c }))
      }
    }
    const res = await listOrders('', 0, 5)
    orders.value = res.orders
  } catch {
    // 列表/看板失败时总览仍展示健康状态与快捷入口
  }
})
</script>

<template>
  <section>
    <!-- 主栏 Hero：旋转立方体 + 系统标题（访客与登录用户均可见） -->
    <div class="hero-banner">
      <span class="hero-cube" aria-hidden="true">
        <span class="hero-cube-inner">
          <i class="hf hf1"></i><i class="hf hf2"></i><i class="hf hf3"></i><i class="hf hf4"></i><i class="hf hf5"></i><i class="hf hf6"></i>
        </span>
      </span>
      <div class="hero-banner-text">
        <p class="hero-banner-title">工业业务协同管理系统</p>
        <p class="hero-banner-sub">{{ user ? `${greeting}，${user.username} · ${pendingHint}` : '登录后进入您的角色工作台' }}</p>
      </div>
      <span class="hero-tag">DIGITAL TWIN · LIVE SYNC</span>
    </div>

    <template v-if="user">
      <div v-if="isAdmin && kpi" class="kpi-grid">
        <div class="kpi-card">
          <p class="kpi-label">订单总数 <span class="kpi-dot kpi-blue"></span></p>
          <p class="kpi-value">{{ kpi.total }}</p>
          <div class="kpi-bar"><div class="kpi-blue" style="width: 70%"></div></div>
          <p class="kpi-sub">全状态累计</p>
        </div>
        <div class="kpi-card">
          <p class="kpi-label">生产中订单 <span class="kpi-dot kpi-green"></span></p>
          <p class="kpi-value">{{ kpi.running }}</p>
          <div class="kpi-bar"><div class="kpi-green" style="width: 62%"></div></div>
          <p class="kpi-sub">IN_PRODUCTION 状态</p>
        </div>
        <div class="kpi-card">
          <p class="kpi-label">累计利润 <span class="kpi-dot kpi-amber"></span></p>
          <p class="kpi-value">{{ fmtMoney(kpi.profit) }}</p>
          <div class="kpi-bar"><div class="kpi-amber" style="width: 37%"></div></div>
          <p class="kpi-sub">{{ kpi.marginRate ? `毛利率 ${(Number(kpi.marginRate) * 100).toFixed(1)}%` : '口径同 R15' }}</p>
        </div>
        <div class="kpi-card">
          <p class="kpi-label">待办提醒 <span class="kpi-dot" :class="todos && todos.exception > 0 ? 'kpi-coral' : 'kpi-purple'"></span></p>
          <p v-if="todos" class="kpi-value todo-lines">
            <RouterLink to="/qc" class="panel-link">待质检 <b>{{ todos.qc }}</b></RouterLink>
            <RouterLink to="/logistics" class="panel-link">待发货 <b>{{ todos.ship }}</b></RouterLink>
            <RouterLink to="/exceptions" class="panel-link" :class="{ 'todo-alert': todos.exception > 0 }">
              未处理异常 <b>{{ todos.exception }}</b>
            </RouterLink>
            <span class="todo-dept" v-for="d in todos.deptExceptions" :key="d.dept">
              {{ d.dept }} 待处理 <b>{{ d.count }}</b>
            </span>
            <RouterLink v-if="inventoryLow" to="/inventory" class="panel-link todo-alert">
              库存低于基线 <b>{{ inventoryTotal }}/{{ INVENTORY_BASELINE }}</b>
            </RouterLink>
          </p>
          <p v-else class="kpi-value" style="font-size: 14px; color: #98a2b3;">加载中…</p>
          <p class="kpi-sub">
            {{ todos && (todos.exception > 0 || inventoryLow) ? '存在待办风险，请及时跟进' : '点击条目直达对应页面' }}
          </p>
        </div>
      </div>
      <div v-else class="kpi-grid">
        <div v-for="m in quickLinks" :key="m.to" class="kpi-card">
          <p class="kpi-label">快捷入口 <span class="kpi-dot kpi-blue"></span></p>
          <p class="kpi-value" style="font-size: 16px;">
            <RouterLink :to="m.to" class="panel-link">{{ m.label }}</RouterLink>
          </p>
          <p class="kpi-sub">进入{{ m.label }}工作台</p>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <h3>最近订单</h3>
          <RouterLink to="/orders" class="panel-link">查看全部 →</RouterLink>
        </div>
        <div v-if="orders.length" class="recent-list">
          <div v-for="o in orders" :key="o.id" class="recent-item">
            <span class="recent-avatar" :style="{ background: avatarColor(o.customerName) }">{{ o.customerName.slice(0, 1) }}</span>
            <div class="recent-body">
              <p class="recent-title">{{ o.orderNo }} · {{ o.customerName }} · {{ o.partName }} ×{{ o.quantity }}</p>
              <p class="recent-sub">{{ o.dueDate }} 交期 · ¥{{ o.totalAmount }}</p>
            </div>
            <StatusBadge :value="o.status" :map="ORDER_STATUS" />
          </div>
        </div>
        <p v-else class="muted" style="padding: 0 18px 14px;">暂无订单。</p>
      </div>
    </template>
    <template v-else>
      <p class="greeting">{{ greeting }}</p>
      <p class="greeting-sub">登录后进入您的角色工作台。</p>
    </template>
  </section>
</template>

<style scoped>
.todo-dept {
  display: block;
  font-size: 12px;
  color: #98a2b3;
}
.todo-dept b {
  color: #cf5c4e;
}
</style>
