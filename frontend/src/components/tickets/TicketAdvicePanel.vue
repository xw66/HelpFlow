<script setup lang="ts">
import { ElAlert, ElButton, ElMessage, ElTag } from 'element-plus'
import { computed, shallowRef, watch } from 'vue'
import { apiError } from '../../api/http'
import { adoptTicketAdvice, fetchTicketAdvice, priorityLabels, type Ticket, type TicketAdvice } from '../../api/tickets'

const props = defineProps<{ ticket: Ticket }>()
const emit = defineEmits<{ changed: [] }>()
const advice = shallowRef<TicketAdvice | null>(null)
const error = shallowRef('')
const loading = shallowRef(false)
const adopting = shallowRef(false)
const adoptable = computed(() => !props.ticket.archivedAt && ['NEW', 'ASSIGNED', 'IN_PROGRESS', 'WAITING_CUSTOMER'].includes(props.ticket.status))
const applied = computed(() => advice.value?.recommendedPriority === props.ticket.priority &&
  (!advice.value?.assigneeId || advice.value.assigneeId === props.ticket.assigneeId))
const categories: Record<string, string> = { DELIVERY: '订单物流', REFUND: '退款售后', ACCOUNT: '账号问题', TECHNICAL: '技术问题', OTHER: '其他' }
const orderNumber = computed(() => {
  if (!advice.value?.fields) return undefined
  return (JSON.parse(advice.value.fields) as { orderNumber?: string }).orderNumber
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    advice.value = await fetchTicketAdvice(props.ticket.id)
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    loading.value = false
  }
}

async function adopt() {
  adopting.value = true
  error.value = ''
  try {
    await adoptTicketAdvice(props.ticket.id)
    emit('changed')
    ElMessage.success('已采纳推荐配置')
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    adopting.value = false
  }
}
watch(() => props.ticket.id, () => { void load() }, { immediate: true })
</script>

<template>
  <section class="surface" aria-labelledby="advice-heading" :aria-busy="loading">
    <header><h2 id="advice-heading">AI 工单建议</h2><ElButton :loading="loading" @click="load">刷新建议</ElButton></header>
    <ElAlert v-if="error" type="error" :title="error" :closable="false" />
    <template v-if="advice?.status === 'COMPLETED'">
      <ElTag v-if="advice.modelMode === 'MOCK'" size="small" type="warning">MOCK 演示</ElTag>
      <p>{{ advice.summary }}</p>
      <dl>
        <div v-if="advice.category"><dt>分类</dt><dd>{{ categories[advice.category] ?? advice.category }}</dd></div>
        <div v-if="advice.recommendedPriority"><dt>推荐优先级</dt><dd>{{ priorityLabels[advice.recommendedPriority] }}</dd></div>
        <div><dt>推荐部门</dt><dd>{{ advice.department }}</dd></div>
        <div><dt>推荐客服</dt><dd>{{ advice.assigneeName ?? '暂无合适客服' }}</dd></div>
        <div v-if="orderNumber"><dt>订单编号</dt><dd>{{ orderNumber }}</dd></div>
      </dl>
      <ElButton v-if="adoptable && advice.recommendedPriority" class="adopt" type="primary" plain
        :loading="adopting" :disabled="loading || applied" @click="adopt">
        {{ applied ? '已应用推荐配置' : '采纳推荐配置' }}
      </ElButton>
    </template>
    <p v-else-if="advice?.status === 'FAILED'">本次分析失败，可以继续人工处理工单。</p>
    <p v-else-if="!loading && !error">暂无已生成的分析。</p>
  </section>
</template>

<style scoped>
header { display: flex; justify-content: space-between; gap: 10px; align-items: center; margin-bottom: 10px; }
h2 { margin: 0; font-size: 17px; }
p { white-space: pre-wrap; overflow-wrap: anywhere; }
dl { display: flex; flex-wrap: wrap; column-gap: 20px; row-gap: 10px; margin-bottom: 0; }
dt { color: var(--muted); font-size: 13px; }
dd { margin: 4px 0 0; }
.adopt { margin-top: 14px; }
</style>
