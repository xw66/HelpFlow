<script setup lang="ts">
import { ElButton, ElCheckbox, ElInput, ElOption, ElSelect } from 'element-plus'
import { reactive, watch } from 'vue'
import { priorityLabels, stateLabels, type TicketFilters } from '../../api/tickets'

const emit = defineEmits<{ apply: [filters: TicketFilters] }>()
const props = defineProps<{ applied: TicketFilters }>()
const filters = reactive<TicketFilters>({ ...props.applied })
watch(() => props.applied, (value) => Object.assign(filters, value))

function apply() {
  emit('apply', { ...filters, q: filters.q.trim() })
}
</script>

<template>
  <form class="filters" @submit.prevent="apply">
    <ElInput v-model="filters.q" aria-label="搜索工单" placeholder="搜索标题或工单编号" clearable maxlength="100" />
    <ElSelect v-model="filters.status" aria-label="工单状态" placeholder="全部状态" clearable :value-on-clear="() => undefined">
      <ElOption v-for="(label, code) in stateLabels" :key="code" :value="code" :label="label" />
    </ElSelect>
    <ElSelect v-model="filters.priority" aria-label="工单优先级" placeholder="全部优先级" clearable :value-on-clear="() => undefined">
      <ElOption v-for="(label, code) in priorityLabels" :key="code" :value="code" :label="label" />
    </ElSelect>
    <ElCheckbox v-model="filters.archived">查阅归档</ElCheckbox>
    <ElCheckbox v-model="filters.overdue" @change="apply">仅看超时</ElCheckbox>
    <ElButton native-type="submit">应用筛选</ElButton>
  </form>
</template>

<style scoped>
.filters { display: grid; grid-template-columns: minmax(160px, 1fr) repeat(2, minmax(112px, 148px)) repeat(3, auto); gap: 9px; margin-bottom: 16px; }
@media (max-width: 1000px) { .filters { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 480px) { .filters { grid-template-columns: 1fr; } }
</style>
