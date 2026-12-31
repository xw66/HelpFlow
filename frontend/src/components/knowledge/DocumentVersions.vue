<script setup lang="ts">
import { ElAlert, ElButton, ElDialog, ElTable, ElTableColumn } from 'element-plus'
import { shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { documentStatusLabels, getDocument, type DocumentDetails, type DocumentVersion, type KnowledgeDocument } from '../../api/knowledge'
import { formatDate } from '../tickets/ticketFormat'

const props = defineProps<{ document: KnowledgeDocument }>()
const emit = defineEmits<{ close: [] }>()
const data = shallowRef<DocumentDetails>()
const page = shallowRef(1)
const error = shallowRef('')
const loading = shallowRef(false)

async function load(next: number) {
  error.value = ''
  loading.value = true
  try {
    data.value = await getDocument(props.document.id, next)
    page.value = next
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    loading.value = false
  }
}
void load(1)
</script>

<template>
  <ElDialog :model-value="true" :title="document.name" width="min(720px, 94vw)" @close="emit('close')">
    <ElAlert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <p v-if="loading" role="status">正在加载版本…</p>
    <template v-if="data">
      <p>已发布版本 {{ data.document.publishedRevision ?? '暂无' }}</p>
      <ElTable :data="data.versions" row-key="id" empty-text="此页无版本记录">
        <ElTableColumn prop="revision" label="版本" width="68" />
        <ElTableColumn label="状态" min-width="104">
          <template #default="{ row }">{{ documentStatusLabels[(row as DocumentVersion).status] }}</template>
        </ElTableColumn>
        <ElTableColumn prop="chunkCount" label="切片数" width="80" />
        <ElTableColumn label="创建时间" min-width="153">
          <template #default="{ row }">{{ formatDate(row.createdAt) }}</template>
        </ElTableColumn>
        <ElTableColumn prop="errorMessage" label="失败详情" min-width="150" />
      </ElTable>
      <ElButton :disabled="page === 1 || loading" @click="load(page - 1)">上一页</ElButton>
      <ElButton :disabled="data.versions.length < 20 || loading" @click="load(page + 1)">下一页</ElButton>
    </template>
  </ElDialog>
</template>
