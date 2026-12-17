import { ref } from 'vue'
import { me, Actor } from '../lib/api'

// 会话主体由服务端下发（/auth/me），前端不自报角色（R01/R08）。
// 共享给 App.vue（导航渲染）与 router.ts（路由守卫），避免重复请求语义不一致。
const user = ref<Actor | null>(null)
const checked = ref(false)

async function refreshUser(): Promise<void> {
  try {
    const res = await me()
    user.value = res.user
  } catch {
    user.value = null
  } finally {
    checked.value = true
  }
}

function clearUser(): void {
  user.value = null
}

export { user, checked, refreshUser, clearUser }
export type { Actor }
