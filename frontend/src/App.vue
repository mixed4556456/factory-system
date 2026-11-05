<script setup lang="ts">
</script>

<template>
  <div class="app-shell">
    <header class="app-header">
      <span class="app-title">工厂业务协同管理系统</span>
      <nav>
        <RouterLink to="/">首页</RouterLink>
        <RouterLink to="/login">登录</RouterLink>
      </nav>
    </header>
    <main class="app-main">
      <RouterView />
    </main>
  </div>
</template>
