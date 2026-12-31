<script setup lang="ts">
import { ElOption, ElPagination, ElSelect } from 'element-plus'
import { onBeforeUnmount, shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { getCollaboration, queryTickets, type TicketPage } from '../../api/tickets'

const props = defineProps<{ disabled: boolean; suggested: number | null }>()
const model = defineModel<number | undefined>({ required: true })
const result = shallowRef<TicketPage>()
const suggested = shallowRef<number>()
const loading = shallowRef(false)
const error = shallowRef('')
let request: AbortController | undefined
let query = ''

async function load(q = '', page = 1) {
  request?.abort()
  const outgoing = new AbortController()
  request = outgoing
  query = q.trim().slice(0, 100)
  loading.value = true
  error.value = ''
  try {
    const tickets = await queryTickets({ q: query, status: 'IN_PROGRESS', archived: false }, page, outgoing.signal)
    if (!outgoing.signal.aborted) result.value = tickets
  } catch (failure) {
    if (!outgoing.signal.aborted) error.value = apiError(failure)
  } finally {
    if (!outgoing.signal.aborted) loading.value = false
  }
}

const suggestionCheck = new AbortController()
void load()
if (props.suggested !== null) {
  const id = props.suggested
  void getCollaboration(id, suggestionCheck.signal).then((ticket) => {
    if (ticket.status === 'IN_PROGRESS' && model.value === undefined) {
      suggested.value = id
      model.value = id
    }
  }).catch((failure) => {
    if (!suggestionCheck.signal.aborted) error.value = apiError(failure)
  })
}

onBeforeUnmount(() => {
  request?.abort()
  suggestionCheck.abort()
})
</script>

<template>
  <div class="ticket-picker">
    <ElSelect v-model="model" aria-label="选择处理中工单" placeholder="按标题或工单编号查找"
      filterable remote clearable :remote-method="load" :value-on-clear="() => undefined"
      :disabled="disabled" :loading="loading" no-data-text="没有匹配的处理中工单"
      @visible-change="$event && load()" @change="suggestionCheck.abort()">
      <ElOption v-if="suggested === model && suggested && !result?.items.some((ticket) => ticket.id === suggested)"
        :value="suggested" :label="`工单 #${suggested}`" />
      <ElOption v-for="ticket in result?.items" :key="ticket.id" :value="ticket.id"
        :label="`#${ticket.id} · ${ticket.subject}`" />
      <template v-if="result && result.total > result.size" #footer>
        <ElPagination small layout="prev, pager, next" :pager-count="5" :total="result.total"
          :page-size="result.size" :current-page="result.page" :disabled="loading" @current-change="load(query, $event)" />
      </template>
    </ElSelect>
    <span v-if="error" role="alert">{{ error }}</span>
    <span v-else-if="!loading && result?.total === 0 && model === undefined" role="status">
      {{ query ? '没有符合搜索条件的处理中工单。' : '当前没有可申请审批的处理中工单。' }}
    </span>
  </div>
</template>

<style scoped>
.ticket-picker { display: grid; gap: 4px; }
[role="alert"] { color: var(--el-color-danger); font-size: 12px; }
</style>
