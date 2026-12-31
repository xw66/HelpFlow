<script setup lang="ts">
import type { Source } from '../../api/knowledge'
withDefaults(defineProps<{ sources: Source[]; debug?: boolean }>(), { debug: true })
</script>

<template>
  <p v-if="sources.length === 0" class="empty">没有可显示的知识来源。</p>
  <ol v-else class="citations">
    <li v-for="source in sources" :key="source.chunkId">
      <details>
        <summary>{{ source.name }} · {{ source.location }}</summary>
        <p v-if="debug" class="meta">版本 {{ source.revision }} · RRF {{ source.score.toFixed(4) }}</p>
        <blockquote>{{ source.text }}</blockquote>
      </details>
    </li>
  </ol>
</template>

<style scoped>
.empty, .meta { color: var(--muted); font-size: 13px; }
.citations { list-style: none; margin: 14px 0 0; padding: 0; display: grid; gap: 9px; }
details { border: 1px solid var(--line); border-radius: 8px; padding: 12px; }
summary { cursor: pointer; font-size: 14px; color: #175b43; overflow-wrap: anywhere; }
blockquote { margin: 10px 0 0; padding-left: 12px; border-left: 3px solid #c5dbce; white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
