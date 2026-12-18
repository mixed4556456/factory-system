<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { login, ApiClientError } from '../lib/api'
import { refreshUser } from '../app/session'

// 登录页（R01）：独立页面，不含主导航侧栏；左侧品牌展示（含旋转立方体）已并入主导航页侧栏。
// 凭证错误统一提示，不区分"账号不存在/密码错误"；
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
    // 先刷新共享会话再跳转：路由守卫读到已登录才会放行，否则会被弹回 /login
    await refreshUser()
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
  <section class="login-page-dark">
    <div class="login-grid-bg" aria-hidden="true"></div>

    <div class="login-card">
      <div class="login-head">
        <span class="login-mark">◈</span>
        <h2>欢迎登录</h2>
        <p>工厂协同 · SMART FACTORY</p>
      </div>

      <form @submit.prevent="onSubmit" class="login-form">
        <label>
          用户名
          <input v-model="username" type="text" autocomplete="username" :disabled="submitting" placeholder="请输入用户名" />
        </label>
        <label>
          密码
          <span class="password-wrap">
            <input
              v-model="password"
              :type="showPassword ? 'text' : 'password'"
              autocomplete="current-password"
              :disabled="submitting"
              placeholder="请输入密码"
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
        <button type="submit" class="login-btn" :disabled="submitting">
          {{ submitting ? '登录中…' : '登 录' }}
        </button>
        <p v-if="errorMsg" class="error" :class="{ unknown: unknownResult }" role="alert">
          {{ errorMsg }}
        </p>
      </form>

      <p class="login-foot">工厂协同管理系统 · 安全登录</p>
    </div>
  </section>
</template>

<style scoped>
.login-page-dark {
  position: relative;
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #081729;
  padding: 24px;
  overflow: hidden;
}

.login-grid-bg {
  position: absolute;
  inset: 0;
  background-image:
    radial-gradient(circle 480px at 50% 120%, rgba(90, 160, 230, 0.22) 0%, transparent 70%),
    linear-gradient(rgba(140, 190, 240, 0.06) 1px, transparent 1px),
    linear-gradient(90deg, rgba(140, 190, 240, 0.06) 1px, transparent 1px);
  background-size: auto, 34px 34px, 34px 34px;
  pointer-events: none;
}

.login-card {
  position: relative;
  width: 100%;
  max-width: 360px;
  background: #0e2143;
  border: 1px solid #23446e;
  border-radius: 14px;
  padding: 32px 30px 24px;
}

.login-head {
  text-align: center;
  margin-bottom: 22px;
}

.login-mark {
  display: inline-flex;
  width: 44px;
  height: 44px;
  border-radius: 11px;
  background: linear-gradient(150deg, #123f75, #1d6ab8);
  color: #dceaff;
  font-size: 21px;
  align-items: center;
  justify-content: center;
  margin-bottom: 10px;
}

.login-head h2 {
  margin: 0 0 4px;
  font-size: 19px;
  font-weight: 500;
  color: #eaf2fb;
}

.login-head p {
  margin: 0;
  font-size: 11px;
  color: #8fa9c9;
  letter-spacing: 2px;
}

.login-form label {
  display: block;
  font-size: 12px;
  color: #b8cbdf;
  margin-bottom: 14px;
}

.login-form label > span:first-child {
  display: block;
}

.login-form input {
  display: block;
  width: 100%;
  box-sizing: border-box;
  margin-top: 6px;
  background: #0a1c33;
  border: 1px solid #2a4d7c;
  color: #eaf2fb;
}

.login-form input::placeholder {
  color: #5f7ba0;
}

.login-form input:focus {
  border-color: #4d94dd;
  outline: none;
}

.login-form label:has(input:disabled) {
  opacity: 0.6;
}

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
  top: 50%;
  transform: translateY(-50%);
  background: none;
  border: none;
  cursor: pointer;
  font-size: 16px;
  line-height: 1;
  padding: 4px;
  color: #8fa9c9;
}

.toggle-password:hover {
  opacity: 0.75;
}

.login-btn {
  width: 100%;
  margin-top: 4px;
  padding: 11px;
  font-size: 14px;
  letter-spacing: 6px;
  background: linear-gradient(135deg, #123f75, #1d6ab8);
  border: none;
  border-radius: 8px;
  color: #fff;
  cursor: pointer;
  transition: filter 0.15s;
}

.login-btn:hover:not(:disabled) {
  filter: brightness(1.15);
}

.login-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.login-foot {
  margin: 16px 0 0;
  text-align: center;
  font-size: 11px;
  color: #6d88ab;
}
</style>
