<script setup lang="ts">
import { ElAlert, ElButton, ElInput, ElInputNumber, ElOption, ElSelect, ElTag } from 'element-plus'
import { computed, onBeforeUnmount, onMounted, reactive, shallowRef, watch } from 'vue'
import { actionLabels, applyApproval } from '../../api/approvals'
import { cancelAction, type AssistantAction, type ChatEntry } from '../../api/chat'
import { apiError } from '../../api/http'
import { createTicket, fetchCustomers, getCollaboration, priorityLabels, type Customer } from '../../api/tickets'
import OrderPicker from '../orders/OrderPicker.vue'
import TicketFilePicker from '../tickets/TicketFilePicker.vue'
import ApprovalTicketPicker from '../approval/ApprovalTicketPicker.vue'

const props = defineProps<{
  action: AssistantAction; messageId: number; runId: string; conversationId: number
  linkedTicketId: number | null; staff: boolean
}>()
const emit = defineEmits<{ changed: [change: Partial<ChatEntry>] }>()
const creating = props.action.type === 'CREATE_TICKET'
const title = creating ? '工单草稿' : '审批草稿'
const initial = props.action.payload
const form = reactive({
  subject: initial.subject ?? '', description: initial.description ?? '', priority: initial.priority ?? 'P3',
  customerUserId: initial.customerUserId ?? undefined, orderNumber: initial.orderNumber ?? '',
  ticketId: undefined as number | undefined, reason: initial.reason ?? '',
  yuan: initial.amountCents === null ? undefined : initial.amountCents / 100,
})
const target = computed(() => props.linkedTicketId ?? form.ticketId)
const busy = shallowRef(false)
const error = shallowRef('')
const customerError = shallowRef('')
const customers = shallowRef<Customer[]>([])
const loadingCustomers = shallowRef(false)
const files = shallowRef<File[]>([])
const approvalOwner = shallowRef<number>()
const ticketError = shallowRef('')
const compensation = initial.action === 'COMPENSATION'
const customerResolved = computed(() => customers.value.some((customer) => customer.userId === form.customerUserId))
const incomplete = computed(() => creating
  ? !form.subject.trim() || !form.description.trim() || (props.staff && !customerResolved.value)
  : !target.value || (props.staff && !approvalOwner.value) ||
    !form.orderNumber.trim() || !form.reason.trim() || (compensation && !form.yuan))
let customerLookup: AbortController | undefined

async function search(q: string) {
  customerLookup?.abort()
  const lookup = new AbortController()
  customerLookup = lookup
  customerError.value = ''
  loadingCustomers.value = true
  try {
    const selection = form.customerUserId
    const rows = await fetchCustomers(q.trim().slice(0, 80), lookup.signal, selection)
    if (lookup.signal.aborted) return
    customers.value = rows
    if (selection && selection === form.customerUserId && !rows.some((row) => row.userId === selection)) {
      form.customerUserId = undefined
      form.orderNumber = ''
      customerError.value = '草稿中的客户不可用，请重新选择客户。'
    }
  } catch (failure) {
    if (!lookup.signal.aborted) customerError.value = apiError(failure)
  } finally {
    if (!lookup.signal.aborted) loadingCustomers.value = false
  }
}
onMounted(() => {
  if (props.staff && creating && props.action.state === 'PENDING') void search('')
})
onBeforeUnmount(() => customerLookup?.abort())

watch([target, () => props.action.state], ([id, state], [previousId], onCleanup) => {
  if (!props.staff || creating || state !== 'PENDING') return
  approvalOwner.value = undefined
  if (previousId && previousId !== id) form.orderNumber = ''
  ticketError.value = ''
  if (!id) return
  const lookup = new AbortController()
  const timer = setTimeout(async () => {
    try {
      const collaboration = await getCollaboration(id, lookup.signal)
      if (!lookup.signal.aborted) approvalOwner.value = collaboration.customerUserId
    } catch (failure) {
      if (!lookup.signal.aborted) ticketError.value = apiError(failure)
    }
  }, 250)
  onCleanup(() => {
    clearTimeout(timer)
    lookup.abort()
  })
}, { immediate: true })

async function confirm() {
  if (busy.value || incomplete.value) return
  busy.value = true
  error.value = ''
  try {
    if (creating) {
      const ticket = await createTicket({
        subject: form.subject.trim(), description: form.description.trim(), priority: form.priority,
        customerUserId: props.staff ? form.customerUserId : undefined,
        orderNumber: form.orderNumber || undefined,
      }, props.runId, props.messageId, files.value)
      emit('changed', { pendingAction: { ...props.action, state: 'CONFIRMED', ticketId: ticket.id } })
    } else if (target.value && initial.action) {
      const approval = await applyApproval(target.value, {
        action: initial.action, orderNumber: form.orderNumber.trim(), reason: form.reason.trim(),
        amountCents: compensation && form.yuan ? Math.round(form.yuan * 100) : undefined,
      }, props.messageId)
      emit('changed', { pendingAction: { ...props.action, state: 'CONFIRMED', ticketId: approval.ticketId, approvalId: approval.id } })
    }
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    busy.value = false
  }
}

async function cancel() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    emit('changed', await cancelAction(props.conversationId, props.messageId))
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <section class="action-card" :aria-label="title">
    <header>
      <strong>{{ title }}</strong>
      <ElTag size="small" :type="action.state === 'CONFIRMED' ? 'success' : 'info'">
        {{ action.state === 'CONFIRMED' ? '已提交' : action.state === 'CANCELLED' ? '已取消' : '待确认' }}
      </ElTag>
    </header>
    <form v-if="action.state === 'PENDING'" class="fields" @submit.prevent="confirm">
      <template v-if="creating">
        <label>工单标题<ElInput v-model="form.subject" aria-label="工单标题" required maxlength="160" /></label>
        <label>问题描述<ElInput v-model="form.description" aria-label="问题描述" required type="textarea" :rows="3" maxlength="5000" /></label>
        <template v-if="staff">
          <label>客户
            <ElSelect v-model="form.customerUserId" aria-label="客户" filterable remote :remote-method="search"
              :loading="loadingCustomers" placeholder="按姓名或账号搜索" @change="form.orderNumber = ''">
              <ElOption v-if="form.customerUserId && !customerResolved" :value="form.customerUserId"
                :label="customerError ? '客户信息暂不可用' : '正在查找客户…'" disabled />
              <ElOption v-for="customer in customers" :key="customer.userId" :value="customer.userId"
                :label="`${customer.displayName}（${customer.username}）`" />
            </ElSelect>
          </label>
          <p v-if="customerError" role="alert">{{ customerError }}</p>
          <label>优先级<ElSelect v-model="form.priority" aria-label="优先级">
            <ElOption v-for="(label, code) in priorityLabels" :key="code" :label="label" :value="code" />
          </ElSelect></label>
        </template>
        <label>关联订单（选填）
          <OrderPicker v-model="form.orderNumber" :staff="staff" :customer-user-id="form.customerUserId" :disabled="busy" />
        </label>
        <TicketFilePicker v-model="files" label="上传工单附件" :disabled="busy" />
      </template>
      <template v-else>
        <p class="hint">{{ initial.action ? actionLabels[initial.action] : '' }} · 提交后由客服审批。</p>
        <p v-if="linkedTicketId" class="hint">关联工单 #{{ linkedTicketId }}</p>
        <label v-else>处理中工单
          <ApprovalTicketPicker v-model="form.ticketId" :suggested="initial.ticketId" :disabled="busy" />
        </label>
        <p v-if="ticketError" role="alert">{{ ticketError }}</p>
        <label>订单
          <OrderPicker v-model="form.orderNumber" :staff="staff" :customer-user-id="approvalOwner" :disabled="busy" />
        </label>
        <label v-if="compensation">赔偿金额（元）
          <ElInputNumber v-model="form.yuan" aria-label="赔偿金额（元）" :min="0.01" :step="0.01" :precision="2" />
        </label>
        <label>申请原因<ElInput v-model="form.reason" aria-label="申请原因" type="textarea" :rows="3" required maxlength="600" /></label>
      </template>
      <ElAlert v-if="error" type="error" :title="error" :closable="false" show-icon />
      <div>
        <ElButton type="primary" native-type="submit" :loading="busy" :disabled="incomplete">确认提交</ElButton>
        <ElButton :disabled="busy" @click="cancel">取消</ElButton>
      </div>
    </form>
    <div v-else-if="action.state === 'CONFIRMED'" class="receipt">
      <span v-if="action.approvalId">审批 #{{ action.approvalId }} 已进入人工审批流程。</span>
      <RouterLink :to="{ name: 'ticket-detail', params: { id: action.ticketId } }">查看工单 #{{ action.ticketId }}</RouterLink>
    </div>
  </section>
</template>

<style scoped>
.action-card { display: grid; gap: 12px; max-width: 640px; margin-top: 12px; border: 1px solid #caddd1;
  border-inline-start: 3px solid var(--accent); border-radius: 8px; background: #f7faf7; padding: 14px; }
header, .receipt { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.fields, label { display: grid; gap: 7px; }
.fields { gap: 11px; }
label, .hint, .receipt { font-size: 14px; }
.hint { margin: 0; color: var(--muted); }
.receipt a { color: var(--accent); }
</style>
