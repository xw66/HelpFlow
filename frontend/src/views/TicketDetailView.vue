<script setup lang="ts">
import { ElAlert, ElTag } from 'element-plus'
import { computed, shallowRef, watch } from 'vue'
import { useRoute } from 'vue-router'
import { apiError } from '../api/http'
import { fetchTicket, priorityLabels, stateLabels, type TicketDetail, type TicketRating } from '../api/tickets'
import TicketActions from '../components/tickets/TicketActions.vue'
import TicketActivity from '../components/tickets/TicketActivity.vue'
import TicketEditor from '../components/tickets/TicketEditor.vue'
import TicketAdvicePanel from '../components/tickets/TicketAdvicePanel.vue'
import TicketApprovalPanel from '../components/approval/TicketApprovalPanel.vue'
import TicketAttachment from '../components/tickets/TicketAttachment.vue'
import TicketRatingPanel from '../components/tickets/TicketRatingPanel.vue'
import { useTicketCollaboration } from '../components/tickets/useTicketCollaboration'
import { formatDate, formatDuration } from '../components/tickets/ticketFormat'
import { useSession } from '../stores/session'

const route = useRoute()
const session = useSession()
const detail = shallowRef<TicketDetail>()
const error = shallowRef('')
const editing = shallowRef(false)
const loading = shallowRef(false)
const page = shallowRef(1)
const customer = computed(() => session.user?.role === 'CUSTOMER')
const operator = computed(() => session.user?.permissions.includes('TICKET_OPERATE') === true)
const originalFiles = computed(() => detail.value?.attachments.filter((file) => file.commentId === null) ?? [])
const { state: collaboration, unavailable: collaborationUnavailable } = useTicketCollaboration(() =>
  detail.value?.ticket.status !== 'CLOSED' ? detail.value?.ticket.id : undefined)
let requestNumber = 0

async function load(activityPage = 1) {
  const request = ++requestNumber
  loading.value = true
  error.value = ''
  try {
    const response = await fetchTicket(Number(route.params.id), activityPage)
    if (request === requestNumber) {
      detail.value = response
      page.value = activityPage
    }
  } catch (failure) {
    if (request === requestNumber) error.value = apiError(failure)
  } finally {
    if (request === requestNumber) loading.value = false
  }
}

function rated(rating: TicketRating) {
  if (detail.value) detail.value = { ...detail.value, rating }
}

watch(collaboration, (state) => {
  if (state && detail.value && !loading.value && state.updatedAt !== detail.value.ticket.updatedAt) void load(page.value)
})

watch(() => route.params.id, () => {
  detail.value = undefined
  editing.value = false
  void load()
}, { immediate: true })
</script>

<template>
  <section :aria-busy="loading">
    <RouterLink :to="{ name: 'tickets', query: route.query }" class="back">← 返回工单列表</RouterLink>
    <ElAlert v-if="error" type="error" :title="error" :closable="false" show-icon />
    <p v-if="loading && !detail" role="status">正在加载工单…</p>
    <template v-if="detail">
      <header class="page-header">
        <div><p>工单 #{{ detail.ticket.id }}</p><h1>{{ detail.ticket.subject }}</h1></div>
        <div class="status">
          <RouterLink v-if="session.user?.permissions.includes('AI_USE')" class="back"
            :to="{ name: 'assistant', query: { ticketId: detail.ticket.id } }">在智能助手中讨论</RouterLink>
          <ElTag>{{ stateLabels[detail.ticket.status] }}</ElTag>
          <ElTag v-if="detail.ticket.overdue" type="danger">SLA 超时</ElTag>
          <ElTag v-if="detail.ticket.archivedAt" type="info">已归档</ElTag>
        </div>
      </header>
      <div class="sections">
        <ElAlert v-if="detail.ticket.takeoverName && !['RESOLVED', 'CLOSED'].includes(detail.ticket.status)"
          :title="`当前由人工客服 ${detail.ticket.takeoverName} 服务中`" type="success" show-icon :closable="false">
          你可以在工单留言中补充信息并接收客服回复。
        </ElAlert>
        <ElAlert v-if="collaborationUnavailable" title="自动刷新暂时不可用，可手动刷新页面。" type="info" :closable="false" />
        <section class="surface" aria-labelledby="ticket-info">
          <h2 id="ticket-info">问题详情</h2>
          <p class="description">{{ detail.ticket.description }}</p>
          <div v-if="originalFiles.length" class="evidence" aria-label="原始工单附件">
            <TicketAttachment v-for="file in originalFiles" :key="file.id" :ticket-id="detail.ticket.id" :file="file" />
          </div>
          <dl class="facts">
            <div><dt>客户</dt><dd>{{ detail.ticket.customerName }}</dd></div>
            <div v-if="detail.ticket.orderNumber"><dt>关联订单</dt><dd>{{ detail.ticket.orderNumber }}</dd></div>
            <div><dt>负责人</dt><dd>{{ detail.ticket.assigneeName ?? '待分配' }}</dd></div>
            <div><dt>优先级</dt><dd>{{ priorityLabels[detail.ticket.priority] }}</dd></div>
            <div><dt>创建时间</dt><dd>{{ formatDate(detail.ticket.createdAt) }}</dd></div>
            <div><dt>SLA 到期</dt><dd>{{ formatDate(detail.ticket.slaDueAt) }}</dd></div>
            <div><dt>处理用时</dt><dd>{{ formatDuration(detail.ticket.resolutionSeconds) }}</dd></div>
          </dl>
        </section>
        <TicketActions :key="detail.ticket.id" :ticket="detail.ticket" :operator="operator" :customer="customer"
          @edit="editing = true" @changed="load()" />
        <TicketAdvicePanel v-if="operator" :key="detail.ticket.id" :ticket="detail.ticket" @changed="load()" />
        <TicketApprovalPanel :key="detail.ticket.id" :ticket="detail.ticket" :can-apply="customer || operator" @changed="load()" />
        <TicketRatingPanel v-if="detail.ticket.status === 'CLOSED'" :key="detail.ticket.id" :ticket-id="detail.ticket.id"
          :rating="detail.rating" :customer="customer" @rated="rated" />
        <TicketActivity :key="detail.ticket.id" :detail="detail" :page="page"
          :drafting-allowed="operator && Boolean(session.user?.permissions.includes('AI_USE'))"
          @changed="load()" @page="load" />
      </div>
      <TicketEditor v-if="editing" :ticket="detail.ticket" :customer-mode="customer" @close="editing = false"
        @saved="editing = false; load()" />
    </template>
  </section>
</template>

<style scoped>
.back { display: inline-block; color: #175b43; margin-bottom: 17px; text-decoration: none; }
.back:hover { text-decoration: underline; }
.page-header h1 { overflow-wrap: anywhere; }
.page-header p { margin: 0 0 6px; }
.status { display: flex; gap: 7px; flex-wrap: wrap; }
.sections { display: grid; gap: 14px; }
h2 { font-size: 17px; margin: 0 0 12px; }
.description { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.7; margin: 0 0 20px; }
.evidence { display: flex; gap: 10px; flex-wrap: wrap; margin: 0 0 18px; }
.facts { display: grid; gap: 14px; grid-template-columns: repeat(3, minmax(0, 1fr)); margin: 0; padding-top: 16px; border-top: 1px solid var(--line); }
dt { color: var(--muted); font-size: 13px; }
dd { margin: 5px 0 0; overflow-wrap: anywhere; }
@media (max-width: 720px) { .facts { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
