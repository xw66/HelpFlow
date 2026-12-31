<script setup lang="ts">
import { ElAlert, ElButton, ElOption, ElPopconfirm, ElSelect } from 'element-plus'
import { computed, shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { archiveTicket, assignTicket, fetchCandidates, moveTicket, stateLabels, takeOverTicket, type Candidate, type Ticket, type TicketState } from '../../api/tickets'
import { useSession } from '../../stores/session'

const props = defineProps<{ ticket: Ticket; operator: boolean; customer: boolean }>()
const session = useSession()
const emit = defineEmits<{ changed: []; edit: [] }>()
const nextStates: Partial<Record<TicketState, TicketState[]>> = {
  ASSIGNED: ['IN_PROGRESS'],
  IN_PROGRESS: ['WAITING_CUSTOMER', 'RESOLVED'],
  WAITING_CUSTOMER: ['IN_PROGRESS', 'RESOLVED'],
  RESOLVED: ['IN_PROGRESS', 'CLOSED'],
}
const available = computed(() => props.operator ? nextStates[props.ticket.status] ?? [] : [])
const assignable = computed(() => props.operator &&
  ['NEW', 'ASSIGNED', 'IN_PROGRESS', 'WAITING_CUSTOMER'].includes(props.ticket.status))
const canEdit = computed(() => props.customer ? props.ticket.status === 'NEW' : assignable.value)
const customerDecision = computed(() => props.customer && props.ticket.status === 'RESOLVED')
const heldByAnother = computed(() => props.ticket.takenOverBy !== null &&
  props.ticket.takenOverBy !== session.user?.id && session.user?.role !== 'TENANT_ADMIN')
const assignee = shallowRef<number>()
const options = shallowRef<Candidate[]>([])
const opening = shallowRef(false)
const expanded = shallowRef(false)
const updating = shallowRef(false)
const error = shallowRef('')

async function openAssignment() {
  opening.value = true
  error.value = ''
  try {
    options.value = await fetchCandidates()
    expanded.value = true
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    opening.value = false
  }
}

async function run(action: () => Promise<void>) {
  if (updating.value) return
  updating.value = true
  error.value = ''
  try {
    await action()
    expanded.value = false
    assignee.value = undefined
    emit('changed')
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    updating.value = false
  }
}
</script>

<template>
  <section v-if="!ticket.archivedAt && (operator || canEdit || customerDecision)" class="surface" aria-labelledby="actions-title">
    <h2 id="actions-title">工单操作</h2>
    <ElAlert v-if="error" type="error" :title="error" show-icon :closable="false" />
    <div class="actions">
      <template v-if="customerDecision">
        <ElButton type="primary" :disabled="updating" @click="run(() => moveTicket(ticket.id, 'CLOSED'))">确认已解决</ElButton>
        <ElButton :disabled="updating" @click="run(() => moveTicket(ticket.id, 'IN_PROGRESS'))">问题仍存在，重开工单</ElButton>
      </template>
      <ElButton v-if="canEdit" :disabled="updating" @click="emit('edit')">编辑内容</ElButton>
      <ElButton v-if="operator && ticket.status !== 'CLOSED' && ticket.status !== 'RESOLVED'" :disabled="updating || heldByAnother"
        :aria-describedby="heldByAnother ? 'takeover-owner' : undefined"
        @click="run(() => takeOverTicket(ticket.id, !ticket.takenOverBy))">
        {{ ticket.takenOverBy ? '解除人工接管' : '人工接管' }}
      </ElButton>
      <span v-if="operator && heldByAnother && ticket.status !== 'CLOSED' && ticket.status !== 'RESOLVED'"
        id="takeover-owner" class="takeover-owner">当前由 {{ ticket.takeoverName }} 接管，仅接管人或企业管理员可解除。</span>
      <ElButton v-if="assignable" :disabled="updating" :loading="opening" @click="openAssignment">
        {{ ticket.assigneeId ? '重新分配' : '分配工单' }}
      </ElButton>
      <ElButton v-for="target in available" :key="target" :disabled="updating"
        @click="run(() => moveTicket(ticket.id, target))">
        {{ target === 'IN_PROGRESS' ? '开始处理' : `设为${stateLabels[target]}` }}
      </ElButton>
      <ElPopconfirm v-if="operator && ticket.status === 'CLOSED'" title="归档这张已关闭的工单？" @confirm="run(() => archiveTicket(ticket.id))">
        <template #reference><ElButton :disabled="updating">归档工单</ElButton></template>
      </ElPopconfirm>
    </div>
    <form v-if="expanded && assignable" class="assignment" @submit.prevent="run(() => assignTicket(ticket.id, assignee))">
      <ElSelect v-model="assignee" aria-label="负责人" clearable filterable placeholder="自动选择空闲客服">
        <ElOption v-for="option in options" :key="option.id" :value="option.id"
          :label="`${option.displayName}（${option.openCount} 件待处理）`" />
      </ElSelect>
      <ElButton type="primary" native-type="submit" :loading="updating">确认分配</ElButton>
    </form>
  </section>
</template>

<style scoped>
h2 { font-size: 17px; margin: 0 0 12px; }
.actions { display: flex; flex-wrap: wrap; gap: 8px; }
.actions :deep(.el-button + .el-button) { margin-left: 0; }
.takeover-owner { align-self: center; color: var(--muted); font-size: 13px; }
.assignment { display: flex; gap: 8px; margin-top: 12px; }
.el-alert { margin-bottom: 12px; }
</style>
