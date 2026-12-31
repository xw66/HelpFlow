<script setup lang="ts">
import { ElAlert, ElButton } from 'element-plus'
import { computed, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiError } from '../api/http'
import { fetchOverview, priorityLabels, queryTickets, stateLabels, type Overview, type Ticket, type TicketFilters,
  type TicketPage, type TicketPriority, type TicketState } from '../api/tickets'
import TicketEditor from '../components/tickets/TicketEditor.vue'
import TicketFiltersForm from '../components/tickets/TicketFiltersForm.vue'
import TicketTable from '../components/tickets/TicketTable.vue'
import { formatDuration } from '../components/tickets/ticketFormat'
import { useSession } from '../stores/session'

const session = useSession()
const router = useRouter()
const route = useRoute()
const filters = computed<TicketFilters>(() => {
  const { q, status, priority, archived, overdue } = route.query
  return {
    q: typeof q === 'string' ? q.trim().slice(0, 100) : '',
    status: typeof status === 'string' && Object.hasOwn(stateLabels, status) ? status as TicketState : undefined,
    priority: typeof priority === 'string' && Object.hasOwn(priorityLabels, priority) ? priority as TicketPriority : undefined,
    archived: archived === 'true',
    overdue: overdue === 'true',
  }
})
const page = computed(() => {
  const value = route.query.page
  return typeof value === 'string' && /^[1-9]\d*$/.test(value) && Number(value) <= 2_147_483_647 ? Number(value) : 1
})
const listQuery = computed(() => ({
  q: filters.value.q || undefined, status: filters.value.status, priority: filters.value.priority,
  archived: filters.value.archived ? 'true' : undefined, overdue: filters.value.overdue ? 'true' : undefined,
  page: page.value > 1 ? String(page.value) : undefined,
}))
const result = shallowRef<TicketPage>()
const overview = shallowRef<Overview>()
const loading = shallowRef(false)
const error = shallowRef('')
const composing = shallowRef(false)
const customerMode = computed(() => session.user?.role === 'CUSTOMER')
const canCreate = computed(() => customerMode.value || session.user?.permissions.includes('TICKET_OPERATE'))
let requestNumber = 0

async function load() {
  const request = ++requestNumber
  loading.value = true
  error.value = ''
  try {
    const [rows, counters] = await Promise.all([queryTickets(filters.value, page.value), fetchOverview()])
    if (request === requestNumber) {
      result.value = rows
      overview.value = counters
    }
  } catch (failure) {
    if (request === requestNumber) error.value = apiError(failure)
  } finally {
    if (request === requestNumber) loading.value = false
  }
}

function apply(value: TicketFilters) {
  const query = {
    q: value.q || undefined, status: value.status, priority: value.priority,
    archived: value.archived ? 'true' : undefined, overdue: value.overdue ? 'true' : undefined,
  }
  if (router.resolve({ query }).fullPath === route.fullPath) void load()
  else void router.replace({ query })
}

function changePage(next: number) {
  void router.replace({ query: { ...listQuery.value, page: next > 1 ? String(next) : undefined } })
}

function created(ticket: Ticket) {
  composing.value = false
  void router.push({ name: 'ticket-detail', params: { id: ticket.id }, query: listQuery.value })
}

watch([
  () => filters.value.q, () => filters.value.status, () => filters.value.priority,
  () => filters.value.archived, () => filters.value.overdue, page,
], () => {
  if (route.name === 'tickets') void load()
}, { immediate: true })
watch(() => route.query.new, (value) => {
  if (value === '1' && canCreate.value) {
    composing.value = true
    void router.replace({ query: { ...route.query, new: undefined } })
  }
}, { immediate: true })
</script>

<template>
  <section>
    <header class="page-header">
      <div><h1>工单管理</h1><p>{{ customerMode ? '查看我的工单与客服回复。' : '筛选、分配和处理企业工单。' }}</p></div>
      <ElButton v-if="canCreate" type="primary" @click="composing = true">创建工单</ElButton>
    </header>
    <dl v-if="overview" class="summary">
      <div class="surface"><dt>工单总数</dt><dd>{{ overview.total }}</dd></div>
      <div class="surface"><dt>待处理</dt><dd>{{ overview.open }}</dd></div>
      <div class="surface"><dt>当前超时</dt><dd>{{ overview.overdue }}</dd></div>
      <div class="surface"><dt>平均处理时间</dt><dd>{{ formatDuration(overview.averageResolutionSeconds) }}</dd></div>
    </dl>
    <section class="surface" aria-label="工单列表" :aria-busy="loading">
      <TicketFiltersForm :applied="filters" @apply="apply" />
      <ElAlert v-if="error" type="error" :title="error" :closable="false" show-icon />
      <p v-if="loading && !result" role="status">正在加载工单…</p>
      <TicketTable v-if="result" :result="result" :list-query="listQuery" @page="changePage" />
    </section>
    <TicketEditor v-if="composing" :customer-mode="customerMode" @close="composing = false" @saved="created" />
  </section>
</template>

<style scoped>
.summary { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; margin: 0 0 18px; }
dt { font-size: 13px; color: var(--muted); }
dd { margin: 9px 0 0; font-weight: 700; font-size: 21px; }
@media (max-width: 960px) { .summary { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
