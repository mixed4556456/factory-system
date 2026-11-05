<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ApiClientError, checkReady } from '../lib/api'

// 页面状态必须区分：加载中 / 空 / 失败 / 成功（docs/api-contract.md）
type State = 'loading' | 'ok' | 'error'
const state = ref<State>('loading')
const message = ref('')

onMounted(async () => {
  try {
    const result = await checkReady()
    state.value = 'ok'
    message.value = `后端就绪（${result.status}，数据库 ${result.database}）`
  } catch (err) {
    state.value = 'error'
    if (err instanceof ApiClientError) {
      message.value = err.unknown
        ? `${err.message}（requestId: ${err.requestId}）`
        : `${err.code}: ${err.message}（requestId: ${err.requestId}）`
    } else {
      message.value = '未知错误'
    }
  }
})
</script>

<template>
  <section>
    <h2>系统状态</h2>
    <p v-if="state === 'loading'">加载中…</p>
    <p v-else-if="state === 'ok'" class="ok">{{ message }}</p>
    <p v-else class="error">{{ message }}</p>
    <p class="hint">
      当前为项目骨架：仅包含健康检查与数据库就绪探测。
      登录认证（R01）是第一个业务里程碑，见 tasks/todo.md。
    </p>
  </section>
</template>
