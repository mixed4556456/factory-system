<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { me, logout, Actor, ApiClientError } from './lib/api'
import { roleLabel } from './lib/status'

// 会话主体由服务端下发（/auth/me），前端不自报角色（R01/R08）。
const user = ref<Actor | null>(null)
const checked = ref(false)
const router = useRouter()

async function refreshUser() {
  try {
    const res = await me()
    user.value = res.user
  } catch {
    user.value = null
  } finally {
    checked.value = true
  }
}

// 登录/登出都是前端路由跳转（页面不重载），
// 每次导航后重新拉取会话，保证右上角登录状态与实际一致。
watch(() => router.currentRoute.value.fullPath, () => {
  refreshUser()
})

onMounted(refreshUser)

async function onLogout() {
  try {
    await logout()
  } catch (e) {
    // 登出结果未知时仍按未登录处理并提示，避免误留"已登录"状态
    if (e instanceof ApiClientError && e.unknown) {
      alert(e.message)
    }
  } finally {
    user.value = null
    router.push('/login')
  }
}

</script>

<template>
  <div class="app-shell">
    <header class="app-header">
      <span class="app-title">工厂业务协同管理系统</span>
      <nav>
        <RouterLink to="/">首页</RouterLink>
        <RouterLink to="/orders">订单</RouterLink>
        <RouterLink to="/purchases">采购</RouterLink>
        <RouterLink to="/production">生产</RouterLink>
        <RouterLink to="/qc">质检</RouterLink>
        <RouterLink to="/logistics">物流</RouterLink>
        <RouterLink to="/inventory">库存</RouterLink>
        <RouterLink to="/exceptions">异常</RouterLink>
        <RouterLink to="/audit">审计</RouterLink>
        <RouterLink to="/notifications">通知</RouterLink>
        <RouterLink to="/dashboard">看板</RouterLink>
        <template v-if="checked && user">
          <span class="user-chip">{{ user.username }}（{{ roleLabel(user.role) }}）</span>
          <button class="link-btn" @click="onLogout">登出</button>
        </template>
        <RouterLink v-else-if="checked" to="/login">登录</RouterLink>
      </nav>
    </header>
    <main class="app-main">
      <RouterView />
    </main>
  </div>
</template>
