<script setup lang="ts">
import { ElAlert, ElButton, ElDialog, ElForm, ElFormItem, ElInput, ElOption, ElSelect } from 'element-plus'
import { isAxiosError } from 'axios'
import { computed, onBeforeUnmount, reactive, shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { createTicket, fetchCustomers, priorityLabels, updateTicket, type Customer, type Ticket, type TicketInput } from '../../api/tickets'
import OrderPicker from '../orders/OrderPicker.vue'
import TicketFilePicker from './TicketFilePicker.vue'

const props = defineProps<{ ticket?: Ticket; customerMode: boolean }>()
const emit = defineEmits<{ close: []; saved: [ticket: Ticket] }>()
const form = reactive<TicketInput>({
  subject: props.ticket?.subject ?? '',
  description: props.ticket?.description ?? '',
  priority: props.ticket?.priority ?? 'P3',
})
let attempt: { key: string; payload: string; files: File[] } | undefined
const orderNumber = shallowRef('')
const files = shallowRef<File[]>([])
const submitting = shallowRef(false)
const error = shallowRef('')
const customerError = shallowRef('')
const customers = shallowRef<Customer[]>([])
const querying = shallowRef(false)
const chooseCustomer = computed(() => !props.customerMode && !props.ticket)
const incomplete = computed(() =>
  !form.subject.trim() || !form.description.trim() || (chooseCustomer.value && !form.customerUserId))
let customerQuery: AbortController | undefined

async function searchCustomers(q: string) {
  customerQuery?.abort()
  const query = new AbortController()
  customerQuery = query
  querying.value = true
  customerError.value = ''
  try {
    customers.value = await fetchCustomers(q.trim(), query.signal)
  } catch (failure) {
    if (!query.signal.aborted) customerError.value = apiError(failure)
  } finally {
    if (query === customerQuery) querying.value = false
  }
}

async function save() {
  if (submitting.value || incomplete.value) return
  submitting.value = true
  error.value = ''
  try {
    const body = { ...form, subject: form.subject.trim(), description: form.description.trim() }
    if (props.ticket) {
      emit('saved', await updateTicket(props.ticket.id, body))
      return
    }
    const input = { ...body, orderNumber: orderNumber.value || undefined }
    const payload = JSON.stringify(input)
    if (!attempt || attempt.payload !== payload || attempt.files !== files.value) {
      attempt = { key: crypto.randomUUID(), payload, files: files.value }
    }
    const result = await createTicket(input, attempt.key, undefined, attempt.files)
    emit('saved', result)
  } catch (failure) {
    error.value = apiError(failure)
    if (!props.ticket && isAxiosError(failure) && failure.response?.status === 409 &&
      error.value === '此提交标识已用于另一笔工单') {
      attempt = undefined
      error.value += '。表单已保留，可再次保存。'
    }
  } finally {
    submitting.value = false
  }
}

if (chooseCustomer.value) void searchCustomers('')
onBeforeUnmount(() => customerQuery?.abort())
</script>

<template>
  <ElDialog :model-value="true" :title="ticket ? '编辑工单' : '创建工单'" width="min(560px, 92vw)"
    :close-on-click-modal="false" :show-close="!submitting" :close-on-press-escape="!submitting" @close="emit('close')">
    <ElForm label-position="top" :disabled="submitting" @submit.prevent="save">
      <ElAlert v-if="error" type="error" :title="error" :closable="false" show-icon />
      <ElFormItem v-if="chooseCustomer" label="客户" for="ticket-customer" :error="customerError">
        <ElSelect id="ticket-customer" v-model="form.customerUserId" filterable remote :remote-method="searchCustomers"
          :loading="querying" placeholder="按姓名或账号搜索客户" @change="orderNumber = ''">
          <ElOption v-for="customer in customers" :key="customer.userId" :value="customer.userId"
            :label="`${customer.displayName}（${customer.username}）`" />
        </ElSelect>
      </ElFormItem>
      <ElFormItem label="工单标题" for="ticket-subject">
        <ElInput id="ticket-subject" v-model="form.subject" required maxlength="160" />
      </ElFormItem>
      <ElFormItem label="问题描述" for="ticket-description">
        <ElInput id="ticket-description" v-model="form.description" type="textarea" :rows="5" required maxlength="5000" />
      </ElFormItem>
      <ElFormItem v-if="!customerMode" label="优先级" for="ticket-priority">
        <ElSelect id="ticket-priority" v-model="form.priority">
          <ElOption v-for="(label, code) in priorityLabels" :key="code" :value="code" :label="label" />
        </ElSelect>
      </ElFormItem>
      <ElFormItem v-if="!ticket" label="关联订单（选填）">
        <OrderPicker v-model="orderNumber" :staff="!customerMode" :customer-user-id="form.customerUserId" :disabled="submitting" />
      </ElFormItem>
      <ElFormItem v-if="!ticket">
        <TicketFilePicker v-model="files" label="上传工单附件" :disabled="submitting" />
      </ElFormItem>
      <ElButton type="primary" native-type="submit" :disabled="incomplete" :loading="submitting">保存工单</ElButton>
      <ElButton :disabled="submitting" @click="emit('close')">取消</ElButton>
    </ElForm>
  </ElDialog>
</template>
