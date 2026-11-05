<script setup lang="ts">
import { ref } from 'vue'

// 占位页面：真实认证（R01）实现前不提供任何登录行为，避免伪造成功。
const disabled = ref(true)
</script>

<template>
  <section>
    <h2>登录</h2>
    <p class="hint">认证功能尚未实现（R01 未开始）。此页面仅为路由占位，不提交任何请求。</p>
    <form @submit.prevent>
      <label>
        用户名
        <input type="text" :disabled="disabled" autocomplete="username" />
      </label>
      <label>
        密码
        <input type="password" :disabled="disabled" autocomplete="current-password" />
      </label>
      <button type="submit" :disabled="disabled">登录（未实现）</button>
    </form>
  </section>
</template>
