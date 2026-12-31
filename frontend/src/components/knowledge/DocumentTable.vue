<script setup lang="ts">
import { ElButton, ElPagination, ElPopconfirm, ElTable, ElTableColumn, ElTag } from 'element-plus'
import { documentStatusLabels, visibilityLabels, type DocumentPage, type KnowledgeDocument } from '../../api/knowledge'

defineProps<{ result: DocumentPage; busy: boolean }>()
defineEmits<{
  page: [page: number]
  inspect: [document: KnowledgeDocument]
  replace: [document: KnowledgeDocument]
  run: [id: number, action: 'reindex' | 'retry' | 'delete']
}>()

function processing(document: KnowledgeDocument) {
  return document.status === 'PENDING' || document.status === 'PROCESSING'
}
</script>

<template>
  <ElTable :data="result.items" row-key="id" empty-text="还没有知识文档">
    <ElTableColumn label="文档" min-width="175">
      <template #default="{ row }">
        <ElButton link type="primary" class="document-name" @click="$emit('inspect', row as KnowledgeDocument)">{{ row.name }}</ElButton>
        <small class="visibility">{{ visibilityLabels[(row as KnowledgeDocument).visibility] }}</small>
      </template>
    </ElTableColumn>
    <ElTableColumn label="版本" min-width="95">
      <template #default="{ row }">
        V{{ row.latestRevision }}
        <small v-if="row.publishedRevision" class="visibility">已发布 V{{ row.publishedRevision }}</small>
      </template>
    </ElTableColumn>
    <ElTableColumn label="状态" min-width="120">
      <template #default="{ row }">
        <ElTag :type="row.status === 'FAILED' ? 'danger' : row.status === 'COMPLETED' ? 'success' : 'info'">
          {{ documentStatusLabels[(row as KnowledgeDocument).status] }}
        </ElTag>
        <small v-if="row.errorMessage" class="visibility">{{ row.errorMessage }}</small>
        <small v-else-if="row.status === 'COMPLETED'" class="visibility">{{ row.chunkCount }} 个切片</small>
      </template>
    </ElTableColumn>
    <ElTableColumn label="操作" min-width="180">
      <template #default="{ row }">
        <ElButton link :disabled="busy || processing(row as KnowledgeDocument)"
          @click="$emit('replace', row as KnowledgeDocument)">新版本</ElButton>
        <ElButton v-if="row.status === 'FAILED'" link type="primary" :disabled="busy"
          @click="$emit('run', row.id, 'retry')">重试</ElButton>
        <ElButton v-else link type="primary" :disabled="busy || processing(row as KnowledgeDocument)"
          @click="$emit('run', row.id, 'reindex')">重建索引</ElButton>
        <ElPopconfirm title="删除文档并停止提供此知识？" @confirm="$emit('run', row.id, 'delete')">
          <template #reference><ElButton link type="danger" :disabled="busy">删除</ElButton></template>
        </ElPopconfirm>
      </template>
    </ElTableColumn>
  </ElTable>
  <ElPagination v-if="result.total > result.size" class="pages" layout="prev, pager, next"
    :total="result.total" :page-size="result.size" :current-page="result.page" @current-change="$emit('page', $event)" />
</template>

<style scoped>
.document-name { display: inline; white-space: normal; overflow-wrap: anywhere; text-align: left; }
.visibility { display: block; color: var(--muted); line-height: 1.4; margin-top: 4px; }
.pages { margin-top: 14px; }
</style>
