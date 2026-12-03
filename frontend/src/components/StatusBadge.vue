<script setup lang="ts">
import { computed } from 'vue'
import { statusBadge, StatusBadge as BadgeData } from '../lib/status'

// 状态徽章：双语对照（中文标签 + 小号英文原值），红/绿/黄三档（见 lib/status.ts）
const props = defineProps<{
  value: string | null | undefined
  map: Record<string, BadgeData>
}>()

const info = computed(() => statusBadge(props.map, props.value))
const toneClass = computed(() => {
  if (info.value.tone === 'pending') return 'badge-red'
  if (info.value.tone === 'done') return 'badge-green'
  return 'badge-yellow'
})
</script>

<template>
  <span class="badge" :class="toneClass" :title="info.code">{{ info.label }}<span class="badge-en">{{ info.code }}</span></span>
</template>
