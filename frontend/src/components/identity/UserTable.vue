<script setup lang="ts">
import { ElButton, ElPagination, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { roleLabels, type User, type UserPage } from '../../api/identity'

defineProps<{ result: UserPage | undefined }>()
defineEmits<{ edit: [user: User]; page: [page: number] }>()
</script>

<template>
  <div v-if="result">
    <ElTable :data="result.items" row-key="id" empty-text="暂无用户">
      <ElTableColumn prop="displayName" label="姓名" min-width="110" />
      <ElTableColumn prop="username" label="账号" min-width="110" />
      <ElTableColumn label="角色" min-width="120">
        <template #default="{ row }">{{ roleLabels[(row as User).role] }}</template>
      </ElTableColumn>
      <ElTableColumn label="状态" min-width="100">
        <template #default="{ row }">
          <ElTag :type="row.active ? 'success' : 'info'">{{ row.active ? '启用' : '停用' }}</ElTag>
        </template>
      </ElTableColumn>
      <ElTableColumn label="操作" min-width="90">
        <template #default="{ row }">
          <ElButton type="primary" link @click="$emit('edit', row as User)">编辑</ElButton>
        </template>
      </ElTableColumn>
    </ElTable>
    <ElPagination v-if="result.total > result.size" class="pagination" layout="prev, pager, next"
      :total="result.total" :page-size="result.size" :current-page="result.page"
      @current-change="$emit('page', $event)" />
  </div>
</template>

<style scoped>
.pagination { margin-top: 15px; }
</style>
