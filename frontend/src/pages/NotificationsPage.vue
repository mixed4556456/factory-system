<script setup lang="ts">
import { onMounted, ref } from 'vue'
import {
  me,
  listNotifications,
  markNotificationRead,
  Actor,
  NotificationView,
  ApiClientError
} from '../lib/api'
import StatusBadge from '../components/StatusBadge.vue'
import { NOTIFICATION_EVENT } from '../lib/status'

// 通知页（R20 M）：仅本人通知；标记已读。无删除入口。
const user = ref<Actor | null>(null)
const loading = ref(false)
const errorMsg = ref('')
const items = ref<NotificationView[]>([])
const unread = ref(0)

async function refresh() {
  loading.value = true
  errorMsg.value = ''
  try {
    const res = await listNotifications()
    items.value = res.notifications ?? []
    unread.value = res.unread ?? 0
  } catch (err) {
    errorMsg.value = err instanceof ApiClientError ? err.message : '加载失败'
  } finally {
    loading.value = false
  }
}

async function markRead(id: string) {
  try {
    await markNotificationRead(id)
    await refresh()
  } catch (err) {
    errorMsg.value = err instanceof ApiClientError ? err.message : '操作失败'
  }
}

onMounted(async () => {
  try {
    user.value = (await me()).user
  } catch {
    user.value = null
  }
  if (user.value) await refresh()
})
</script>

<template>
  <section class="page">
    <div class="page-head">
      <h2>通知</h2>
      <button :disabled="loading" @click="refresh">{{ loading ? '刷新中…' : '刷新' }}</button>
    </div>
    <p class="hint" v-if="!user">请先登录。</p>
    <p class="hint" v-else>未读 {{ unread }} 条（仅本人通知）。</p>
    <p class="error" v-if="errorMsg">{{ errorMsg }}</p>

    <table v-if="items.length" class="data-table">
      <thead>
        <tr>
          <th>事件</th>
          <th>内容</th>
          <th>状态</th>
          <th>时间</th>
          <th></th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="n in items" :key="n.id">
          <td><StatusBadge :value="n.eventType" :map="NOTIFICATION_EVENT" /></td>
          <td>{{ n.message }}</td>
          <td>
            <span class="pill" :class="n.readFlag ? 'pill-done' : 'pill-pending'">
              {{ n.readFlag ? '已读' : '未读' }}
            </span>
          </td>
          <td>{{ n.createdAt.slice(0, 19).replace('T', ' ') }}</td>
          <td>
            <button v-if="!n.readFlag" class="link-btn" @click="markRead(n.id)">标记已读</button>
          </td>
        </tr>
      </tbody>
    </table>
    <p class="hint" v-else-if="!loading">暂无通知</p>
  </section>
</template>

<style scoped>
.pill {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
}
.pill-pending {
  background: #fdecea;
  color: #c62828;
}
.pill-done {
  background: #e8f5e9;
  color: #2e7d32;
}
</style>
