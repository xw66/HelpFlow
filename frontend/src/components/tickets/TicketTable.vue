<script setup lang="ts">
import { ElPagination, ElTable, ElTableColumn, ElTag } from 'element-plus'
import type { LocationQueryRaw } from 'vue-router'
import { priorityLabels, stateLabels, type Ticket, type TicketPage } from '../../api/tickets'
import { formatDate } from './ticketFormat'

defineProps<{ result: TicketPage; listQuery: LocationQueryRaw }>()
defineEmits<{ page: [page: number] }>()
</script>

<template>
  <ElTable :data="result.items" row-key="id" empty-text="暂无符合条件的工单">
    <ElTableColumn label="工单" min-width="220">
      <template #default="{ row }">
        <RouterLink class="title" :to="{ name: 'ticket-detail', params: { id: row.id }, query: listQuery }">
          <small>#{{ row.id }}</small> {{ row.subject }}
        </RouterLink>
      </template>
    </ElTableColumn>
    <ElTableColumn label="状态" min-width="120">
      <template #default="{ row }">
        <ElTag effect="plain">{{ stateLabels[(row as Ticket).status] }}</ElTag>
      </template>
    </ElTableColumn>
    <ElTableColumn label="优先级" min-width="105">
      <template #default="{ row }">{{ priorityLabels[(row as Ticket).priority] }}</template>
    </ElTableColumn>
    <ElTableColumn label="负责人" min-width="100">
      <template #default="{ row }">{{ row.assigneeName ?? '待分配' }}</template>
    </ElTableColumn>
    <ElTableColumn label="SLA 到期" min-width="165">
      <template #default="{ row }">
        <span :class="{ overdue: row.overdue }">{{ formatDate(row.slaDueAt) }}</span>
        <small v-if="row.overdue" class="overdue"> 超时</small>
      </template>
    </ElTableColumn>
  </ElTable>
  <ElPagination v-if="result.total > result.size" class="pagination" layout="prev, pager, next"
    :total="result.total" :page-size="result.size" :current-page="result.page" @current-change="$emit('page', $event)" />
</template>

<style scoped>
.title { color: #175b43; font-weight: 650; text-decoration: none; }
.title:hover { text-decoration: underline; }
.title small { color: var(--muted); margin-right: 5px; font-weight: 500; }
.overdue { color: #aa382d; }
.pagination { margin-top: 15px; }
</style>
