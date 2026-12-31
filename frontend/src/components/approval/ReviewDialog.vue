<script setup lang="ts">
import { ElAlert, ElButton, ElDialog, ElInput } from 'element-plus'
import { shallowRef } from 'vue'
import { getApproval, reviewApproval, type Approval } from '../../api/approvals'
import { apiError } from '../../api/http'
import { useSession } from '../../stores/session'
import ApprovalDetails from './ApprovalDetails.vue'

const props = defineProps<{ id: number }>()
const emit = defineEmits<{ close: []; updated: [] }>()
const session = useSession()
const approval = shallowRef<Approval>()
const opinion = shallowRef('')
const error = shallowRef('')
const busy = shallowRef(false)

void getApproval(props.id).then((data) => { approval.value = data }).catch((failure) => { error.value = apiError(failure) })

async function submit(approved: boolean) {
  if (busy.value || !opinion.value.trim()) return
  busy.value = true
  error.value = ''
  try {
    approval.value = await reviewApproval(props.id, approved, opinion.value.trim())
    emit('updated')
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <ElDialog :model-value="true" :title="`审批 #${id}`" width="min(590px, 94vw)"
    :close-on-click-modal="false" :show-close="!busy" @close="emit('close')">
    <ElAlert v-if="error" type="error" :title="error" :closable="false" show-icon />
    <template v-if="approval">
      <ApprovalDetails :approval="approval" />
      <RouterLink :to="{ name: 'ticket-detail', params: { id: approval.ticketId } }" @click="emit('close')">查看工单</RouterLink>
      <div v-if="approval.state === 'PENDING' && approval.requesterId !== session.user?.id" class="review">
        <ElInput v-model="opinion" type="textarea" aria-label="审批意见" placeholder="填写审批依据" maxlength="600" />
        <div>
          <ElButton type="primary" :loading="busy" :disabled="!opinion.trim()" @click="submit(true)">批准并模拟执行</ElButton>
          <ElButton type="danger" plain :disabled="busy || !opinion.trim()" @click="submit(false)">拒绝申请</ElButton>
        </div>
      </div>
      <p v-else-if="approval.state === 'PENDING'">此申请由你提交，请由其他有权限的成员审核。</p>
    </template>
  </ElDialog>
</template>

<style scoped>.review { display: grid; gap: 9px; margin-top: 17px; }</style>
