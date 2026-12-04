<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { login, ApiClientError } from '../lib/api'

// 登录页（R01）：凭证错误统一提示，不区分"账号不存在/密码错误"；
// 网络中断显示"结果未知"，不得提示为成功或明确失败。
const router = useRouter()

const username = ref('')
const password = ref('')
const showPassword = ref(false)
const submitting = ref(false)
const errorMsg = ref('')
const unknownResult = ref(false)

async function onSubmit() {
  errorMsg.value = ''
  unknownResult.value = false

  if (!username.value.trim() || !password.value) {
    errorMsg.value = '请输入用户名和密码'
    return
  }

  submitting.value = true
  try {
    await login(username.value.trim(), password.value)
    router.push('/')
  } catch (e) {
    if (e instanceof ApiClientError) {
      if (e.unknown) {
        unknownResult.value = true
        errorMsg.value = e.message
      } else {
        errorMsg.value = e.message
      }
    } else {
      errorMsg.value = '发生未知错误'
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="login-page">
    <h2>登录</h2>
    <form @submit.prevent="onSubmit" class="login-form">
      <label>
        用户名
        <input v-model="username" type="text" autocomplete="username" :disabled="submitting" />
      </label>
      <label>
        密码
        <span class="password-wrap">
          <input
            v-model="password"
            :type="showPassword ? 'text' : 'password'"
            autocomplete="current-password"
            :disabled="submitting"
          />
          <button
            type="button"
            class="toggle-password"
            :aria-label="showPassword ? '隐藏密码' : '显示密码'"
            :title="showPassword ? '隐藏密码' : '显示密码'"
            @click="showPassword = !showPassword"
          >
            {{ showPassword ? '🙈' : '👁' }}
          </button>
        </span>
      </label>
      <button type="submit" :disabled="submitting">
        {{ submitting ? '登录中…' : '登录' }}
      </button>
      <p v-if="errorMsg" class="error" :class="{ unknown: unknownResult }" role="alert">
        {{ errorMsg }}
      </p>
    </form>
  </section>
</template>

<style scoped>
.password-wrap {
  position: relative;
  display: flex;
  align-items: center;
}

.password-wrap input {
  width: 100%;
  padding-right: 48px; /* 给右侧按钮留出空间，避免文字重叠 */
}

.toggle-password {
  position: absolute;
  right: 6px;
  background: none;
  border: none;
  cursor: pointer;
  font-size: 16px;
  line-height: 1;
  padding: 4px;
  color: var(--text-secondary, #9aa0a6);
}

.toggle-password:hover {
  opacity: 0.75;
}
</style>
