<script setup lang="ts">
import { ElAlert, ElButton } from 'element-plus'
import { shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { fetchInbox, readAllNotices, readNotice, type Notice } from '../../api/tickets'
import { formatDate } from './ticketFormat'

const items = shallowRef<Notice[]>()
const emit = defineEmits<{ read: []; navigate: [] }>()
const error = shallowRef('')
const loading = shallowRef(false)
const reading = shallowRef<number | 'all'>()

async function load() {
  loading.value = true
  error.value = ''
  try {
    items.value = await fetchInbox()
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    loading.value = false
  }
}

async function markRead(id: number | 'all') {
  if (reading.value !== undefined || loading.value) return
  reading.value = id
  error.value = ''
  try {
    if (id === 'all') {
      await readAllNotices()
      items.value = []
    } else {
      await readNotice(id)
      items.value = items.value?.filter((notice) => notice.id !== id)
    }
    if (items.value?.length === 0) await load()
    emit('read')
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    reading.value = undefined
  }
}

void load()
</script>

<template>
  <section aria-label="未读通知列表" :aria-busy="loading">
    <header>
      <strong>未读通知</strong>
      <div>
        <ElButton :disabled="loading || reading !== undefined || !items?.length" :loading="reading === 'all'"
          @click="markRead('all')">全部标为已读</ElButton>
        <ElButton :loading="loading" :disabled="reading !== undefined" @click="load">刷新</ElButton>
      </div>
    </header>
    <ElAlert v-if="error" type="error" :title="error" :closable="false" show-icon />
    <p v-if="items?.length === 0" class="empty">暂无未读通知。</p>
    <ul v-if="items?.length">
      <li v-for="notice in items" :key="notice.id">
        <div>
          <RouterLink v-if="notice.ticketId" :to="{ name: 'ticket-detail', params: { id: notice.ticketId } }" @click="emit('navigate')">
            {{ notice.content }}
          </RouterLink>
          <span v-else>{{ notice.content }}</span>
          <time :datetime="notice.createdAt">{{ formatDate(notice.createdAt) }}</time>
        </div>
        <ElButton text :disabled="loading || reading !== undefined" :loading="reading === notice.id" @click="markRead(notice.id)">
          标为已读
        </ElButton>
      </li>
    </ul>
  </section>
</template>

<style scoped>
header { display: flex; justify-content: space-between; align-items: center; gap: 12px; }
ul { list-style: none; margin: 0; padding: 0; }
li { display: flex; justify-content: space-between; align-items: baseline; gap: 8px; padding: 9px 0; }
li + li { border-top: 1px solid var(--line); }
li a { color: #175b43; font-size: 14px; }
time { display: block; margin-top: 4px; }
time, .empty { color: var(--muted); font-size: 13px; }
</style>
