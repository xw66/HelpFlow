<script setup lang="ts">
import { ElAlert, ElButton, ElOption, ElPagination, ElSelect, ElTable, ElTableColumn } from 'element-plus'
import { computed, shallowRef, watch } from 'vue'
import { useRoute } from 'vue-router'
import { actionLabels, approvalLabels, listApprovals, type Approval, type ApprovalPage, type ApprovalState } from '../api/approvals'
import { apiError } from '../api/http'
import ReviewDialog from '../components/approval/ReviewDialog.vue'

const state = shallowRef<ApprovalState>()
const route = useRoute()
const actionable = computed(() => route.query.actionable === 'true')
const result = shallowRef<ApprovalPage>()
const selected = shallowRef<number>()
const loading = shallowRef(false)
const error = shallowRef('')
let requestNumber = 0

async function load(page = 1) {
  const request = ++requestNumber
  loading.value = true
  error.value = ''
  try {
    const rows = await listApprovals(page, state.value, actionable.value)
    if (request === requestNumber) result.value = rows
  } catch (failure) {
    if (request === requestNumber) error.value = apiError(failure)
  } finally {
    if (request === requestNumber) loading.value = false
  }
}
watch(actionable, (onlyMine) => {
  state.value = onlyMine ? 'PENDING' : undefined
  result.value = undefined
  void load()
}, { immediate: true })
</script>

<template>
  <section>
    <div class="page-header"><div><h1>审批中心</h1><p>审核退款、赔偿和取消订单申请，并保留处理记录。</p></div></div>
    <section class="surface" aria-label="审批列表" :aria-busy="loading">
      <p v-if="actionable">待我处理的审批 · <RouterLink :to="{ name: 'approvals' }">查看全部审批</RouterLink></p>
      <ElSelect v-else v-model="state" aria-label="审批状态" clearable :value-on-clear="() => undefined"
        placeholder="全部状态" :disabled="loading"
        style="max-width: 180px; margin-bottom: 12px" @change="load()">
        <ElOption v-for="(label, code) in approvalLabels" :key="code" :label="label" :value="code" />
      </ElSelect>
      <ElAlert v-if="error" :title="error" type="error" show-icon :closable="false" />
      <ElTable v-if="result" :data="result.items" row-key="id" empty-text="此状态暂无审批任务">
        <ElTableColumn prop="id" label="审批编号" width="100" />
        <ElTableColumn prop="orderNumber" label="订单编号" min-width="105" />
        <ElTableColumn label="操作" min-width="100"><template #default="{ row }">{{ actionLabels[(row as Approval).action] }}</template></ElTableColumn>
        <ElTableColumn label="状态" min-width="105"><template #default="{ row }">{{ approvalLabels[(row as Approval).state] }}</template></ElTableColumn>
        <ElTableColumn prop="requesterName" label="申请人" min-width="105" />
        <ElTableColumn label="详情" min-width="100">
          <template #default="{ row }"><ElButton type="primary" link @click="selected = row.id">查看审批</ElButton></template>
        </ElTableColumn>
      </ElTable>
      <ElPagination v-if="result && result.total > result.size" layout="prev, pager, next" :current-page="result.page"
        :total="result.total" :page-size="result.size" @current-change="load" />
    </section>
    <ReviewDialog v-if="selected !== undefined" :id="selected" @close="selected = undefined" @updated="load()" />
  </section>
</template>
