<script setup lang="ts">
import { ElAlert, ElButton, ElInput, ElInputNumber, ElOption, ElSelect } from 'element-plus'
import { reactive, shallowRef, watch } from 'vue'
import { actionLabels, applyApproval, approvalLabels, ticketApprovals, type Application, type Approval } from '../../api/approvals'
import { apiError } from '../../api/http'
import type { Ticket } from '../../api/tickets'
import ApprovalDetails from './ApprovalDetails.vue'
import OrderPicker from '../orders/OrderPicker.vue'
import { useSession } from '../../stores/session'

const props = defineProps<{ ticket: Ticket; canApply: boolean }>()
const emit = defineEmits<{ changed: [] }>()
const entries = shallowRef<Approval[]>([])
const activityPage = shallowRef(1)
const expanded = shallowRef(false)
const error = shallowRef('')
const busy = shallowRef(false)
const session = useSession()
const input = reactive<Application>({ action: 'REFUND', orderNumber: props.ticket.orderNumber ?? '', reason: '' })
const yuan = shallowRef<number>()

async function load(page = 1) {
  try {
    entries.value = await ticketApprovals(props.ticket.id, page)
    activityPage.value = page
  } catch (failure) {
    error.value = apiError(failure)
  }
}

async function apply() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const { action, orderNumber, reason } = input
    await applyApproval(props.ticket.id, {
      action, orderNumber: orderNumber.trim(), reason: reason.trim(),
      amountCents: action === 'COMPENSATION' && yuan.value ? Math.round(yuan.value * 100) : undefined,
    })
    input.reason = ''
    yuan.value = undefined
    expanded.value = false
    emit('changed')
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    busy.value = false
  }
}

watch(() => [props.ticket.id, props.ticket.status], () => { void load() }, { immediate: true })
watch(() => props.ticket.orderNumber, (value) => { input.orderNumber = value ?? '' })
</script>

<template>
  <section class="surface" aria-labelledby="approval-panel-title">
    <header class="approval-header">
      <h2 id="approval-panel-title">人工审批</h2>
      <ElButton v-if="canApply && ticket.status === 'IN_PROGRESS'" @click="expanded = !expanded">
        {{ expanded ? '收起申请' : '提交审批申请' }}
      </ElButton>
    </header>
    <ElAlert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <form v-if="expanded && ticket.status === 'IN_PROGRESS'" class="application" @submit.prevent="apply">
      <ElSelect v-model="input.action" aria-label="申请操作">
        <ElOption v-for="(label, code) in actionLabels" :key="code" :label="label" :value="code" />
      </ElSelect>
      <label class="amount">订单
        <OrderPicker v-model="input.orderNumber" :staff="session.user?.role !== 'CUSTOMER'"
          :customer-user-id="ticket.customerUserId" :disabled="busy" />
      </label>
      <label v-if="input.action === 'COMPENSATION'" class="amount">赔偿金额（元）
        <ElInputNumber v-model="yuan" aria-label="赔偿金额（元）" :min="0.01" :step="0.01" :precision="2" />
      </label>
      <ElInput v-model="input.reason" aria-label="申请原因" placeholder="填写申请原因" type="textarea" required maxlength="600" />
      <ElButton type="primary" native-type="submit" :loading="busy"
        :disabled="!input.orderNumber.trim() || !input.reason.trim() || (input.action === 'COMPENSATION' && !yuan)">
        提交人工审批
      </ElButton>
    </form>
    <p v-if="!entries.length && !error" class="empty">此页无审批记录。</p>
    <details v-for="item in entries" :key="item.id">
      <summary>#{{ item.id }} · {{ actionLabels[item.action] }} · {{ approvalLabels[item.state] }}</summary>
      <ApprovalDetails :approval="item" />
    </details>
    <div v-if="activityPage > 1 || entries.length === 50">
      <ElButton :disabled="activityPage === 1" @click="load(activityPage - 1)">上一页审批</ElButton>
      <ElButton :disabled="entries.length < 50" @click="load(activityPage + 1)">下一页审批</ElButton>
    </div>
  </section>
</template>

<style scoped>
.approval-header { display: flex; justify-content: space-between; gap: 12px; align-items: center; }
h2 { margin: 0; font-size: 17px; }
.application { display: grid; gap: 9px; margin: 12px 0; }
.application .el-button { justify-self: start; }
.amount { display: grid; gap: 5px; font-size: 14px; }
.empty { color: var(--muted); font-size: 14px; }
details { padding: 10px 0; border-bottom: 1px solid var(--line); }
summary { cursor: pointer; margin-bottom: 8px; }
</style>
