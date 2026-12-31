<script setup lang="ts">
import { ElAlert, ElTag } from 'element-plus'
import { computed, defineAsyncComponent, shallowRef } from 'vue'
import { apiError } from '../api/http'
import { priorityLabels, stateLabels } from '../api/tickets'
import { fetchWorkspace, type WorkspaceSummary, type WorkItem } from '../api/workspace'
import { formatDate } from '../components/tickets/ticketFormat'
import { useSession } from '../stores/session'

const session = useSession()
const AnalyticsPanel = defineAsyncComponent(() => import('../components/analytics/AnalyticsPanel.vue'))
const customer = computed(() => session.user?.role === 'CUSTOMER')
const administrator = computed(() => session.user?.role === 'TENANT_ADMIN')
const canViewTickets = computed(() => session.user?.permissions.includes('TICKET_USE') &&
  (customer.value || session.user.permissions.includes('TICKET_OPERATE')))
const result = shallowRef<WorkspaceSummary>()
const error = shallowRef('')
const exceptions = computed(() => [
  { label: '当前超时工单', count: result.value?.overdue, to: { name: 'tickets', query: { overdue: 'true' } } },
  { label: '待审批申请', count: result.value?.pendingApprovals, to: { name: 'approvals' } },
  { label: '失败知识文档', count: result.value?.failedDocuments, to: { name: 'knowledge', query: { status: 'FAILED' } } },
].filter((item) => item.count != null))

function urgency(item: WorkItem) {
  const remaining = Date.parse(item.slaDueAt) - Date.now()
  if (remaining <= 0) return { tone: 'danger', label: 'SLA 超时' } as const
  if (remaining <= 24 * 60 * 60 * 1000) return { tone: 'warning', label: 'SLA 临期' } as const
}

void fetchWorkspace().then((data) => { result.value = data }).catch((failure) => { error.value = apiError(failure) })
</script>

<template>
  <section v-if="session.user">
    <div class="page-header">
      <div><h1>工作台</h1><p>{{ session.user.tenantName }} · 你好，{{ session.user.displayName }}</p></div>
    </div>
    <ElAlert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <div v-if="customer" class="cards" aria-label="快捷入口">
      <RouterLink v-if="session.user.permissions.includes('AI_USE')" :to="{ name: 'assistant' }" class="shortcut primary">
        <strong>向智能助手提问</strong><span>查询订单进度和售后政策</span><span aria-hidden="true">→</span>
      </RouterLink>
      <RouterLink v-if="canViewTickets" :to="{ name: 'tickets', query: { new: '1' } }" class="shortcut">
        <strong>提交新工单</strong><span>描述遇到的问题，请客服处理</span><span aria-hidden="true">→</span>
      </RouterLink>
    </div>
    <section v-if="administrator && exceptions.length" class="exceptions" aria-labelledby="exceptions-title">
      <h2 id="exceptions-title">异常关注</h2>
      <div class="cards">
        <RouterLink v-for="item in exceptions" :key="item.label" :to="item.to" class="shortcut metric">
          <span>{{ item.label }}</span><strong>{{ item.count }}</strong><span aria-hidden="true">→</span>
        </RouterLink>
      </div>
    </section>
    <AnalyticsPanel v-if="administrator && session.user.permissions.includes('ANALYTICS_VIEW')" />
    <RouterLink v-if="!customer && !administrator && result && result.pendingApprovals !== null"
      :to="{ name: 'approvals', query: { actionable: 'true' } }" class="shortcut metric approval-card">
      <span>待我处理的审批</span><strong>{{ result.pendingApprovals }}</strong><span aria-hidden="true">→</span>
    </RouterLink>
    <section v-if="!administrator && canViewTickets" class="surface work-items" aria-labelledby="queue-title" :aria-busy="!result && !error">
      <header>
        <div><h2 id="queue-title">{{ customer ? '最近未关闭工单' : '我的待办工单' }}</h2>
          <p v-if="!customer">按 SLA 到期时间排序，优先处理超时和临期工单。</p></div>
        <RouterLink :to="{ name: 'tickets' }">查看工单</RouterLink>
      </header>
      <p v-if="!result && !error" role="status">正在加载工单…</p>
      <p v-if="result?.workItems.length === 0" class="empty">{{ customer ? '暂无未关闭工单。' : '暂无分配给你的待办工单。' }}</p>
      <ul v-if="result?.workItems.length">
        <li v-for="item in result.workItems" :key="item.id">
          <RouterLink :to="{ name: 'ticket-detail', params: { id: item.id } }"><small>#{{ item.id }}</small> {{ item.subject }}</RouterLink>
          <div>
            <ElTag size="small" effect="plain">{{ stateLabels[item.status] }}</ElTag>
            <template v-if="!customer">
              <ElTag size="small" type="info" effect="plain">{{ priorityLabels[item.priority] }}</ElTag>
              <ElTag v-if="urgency(item)" size="small" :type="urgency(item)?.tone">{{ urgency(item)?.label }}</ElTag>
              <time :datetime="item.slaDueAt">{{ formatDate(item.slaDueAt) }}</time>
            </template>
          </div>
        </li>
      </ul>
    </section>
  </section>
</template>

<style scoped>
h2 { margin: 0; font-size: 17px; }
.cards { display: grid; gap: 12px; grid-template-columns: repeat(auto-fit, minmax(min(100%, 205px), 1fr)); }
.shortcut { position: relative; display: grid; gap: 8px; padding: 18px 44px 18px 18px; color: #182c25;
  background: #fff; border: 1px solid var(--line); border-radius: 10px; text-decoration: none; }
.shortcut strong { font-size: 18px; }
.shortcut span { color: var(--muted); font-size: 14px; }
.shortcut span[aria-hidden] { position: absolute; right: 18px; top: 17px; color: var(--accent); font-size: 19px; }
.shortcut:hover { border-color: #7da894; box-shadow: 0 3px 10px #143c2410; }
.shortcut.primary { border-color: #c7ded1; background: #edf6f0; }
.metric strong { font-size: 26px; font-variant-numeric: tabular-nums; }
.approval-card { max-width: 325px; }
.exceptions { display: grid; gap: 12px; margin-bottom: 18px; }
.work-items { margin-top: 18px; }
.work-items header, li, li div { display: flex; justify-content: space-between; gap: 10px; align-items: center; flex-wrap: wrap; }
.work-items header p, .empty, time, small { color: var(--muted); font-size: 13px; }
.work-items header p { margin: 5px 0 0; }
.work-items a { color: #175b43; text-decoration: none; overflow-wrap: anywhere; }
.work-items a:hover { text-decoration: underline; }
ul { list-style: none; margin: 13px 0 0; padding: 0; }
li { padding: 11px 0; border-top: 1px solid var(--line); }
</style>
