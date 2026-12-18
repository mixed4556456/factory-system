<script setup lang="ts">
import { computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { logout, ApiClientError } from './lib/api'
import { user, checked, refreshUser, clearUser, inventoryTotal, INVENTORY_BASELINE } from './app/session'
import { menusFor } from './lib/access'
import { roleLabel } from './lib/status'

// 库存低于基线 → 侧边栏"库存"菜单红徽章（数据由总览页加载后写入 session）
const inventoryLow = computed(() => inventoryTotal.value != null && inventoryTotal.value < INVENTORY_BASELINE)

// 会话主体由服务端下发（/auth/me），前端不自报角色（R01/R08）。
const router = useRouter()
const route = useRoute()

// 登录页独立布局：不带侧栏，全屏展示
const isLoginRoute = computed(() => route.path === '/login')

// 登录/登出都是前端路由跳转（页面不重载），
// 每次导航后重新拉取会话，保证侧栏菜单与实际一致。
watch(() => router.currentRoute.value.fullPath, () => {
  refreshUser()
})

refreshUser()

async function onLogout() {
  try {
    await logout()
  } catch (e) {
    // 登出结果未知时仍按未登录处理并提示，避免误留"已登录"状态
    if (e instanceof ApiClientError && e.unknown) {
      alert(e.message)
    }
  } finally {
    clearUser()
    router.push('/login')
  }
}

const initial = (name: string) => name.slice(0, 1).toUpperCase()
</script>

<template>
  <!-- 登录页：独立全屏布局，不带侧栏 -->
  <RouterView v-if="isLoginRoute" />

  <!-- 业务页：左侧边栏 + 主内容区 -->
  <div v-else class="app-layout">
    <aside class="sidebar">
      <div class="side-brand">
        <span class="brand-mark">◈</span>
        <span class="side-title">工厂协同<br /><em>SMART FACTORY</em></span>
      </div>

      <nav v-if="checked && user" class="side-nav">
        <RouterLink
          v-for="m in menusFor(user.role)"
          :key="m.to"
          :to="m.to"
          :class="{ 'nav-alert': m.to === '/inventory' && inventoryLow }"
        >{{ m.label }}<span v-if="m.to === '/inventory' && inventoryLow" class="nav-badge">低</span></RouterLink>
      </nav>

      <div class="side-foot">
        <template v-if="checked && user">
          <div class="side-user">
            <span class="avatar">{{ initial(user.username) }}</span>
            <div class="side-user-info">
              <p class="side-username">{{ user.username }}</p>
              <p class="side-role">{{ roleLabel(user.role) }}</p>
            </div>
          </div>
          <button class="link-btn side-logout" @click="onLogout">登出</button>
        </template>
      </div>
    </aside>

    <main class="app-main">
      <RouterView />
    </main>
  </div>
</template>
