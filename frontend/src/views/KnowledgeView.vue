<script setup lang="ts">
import { ElAlert, ElButton } from 'element-plus'
import { computed, onBeforeUnmount, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiError } from '../api/http'
import { changeDocument, documentStatusLabels, getDocument, queryDocuments, type DocumentPage, type KnowledgeDocument } from '../api/knowledge'
import DocumentTable from '../components/knowledge/DocumentTable.vue'
import DocumentUpload from '../components/knowledge/DocumentUpload.vue'
import DocumentVersions from '../components/knowledge/DocumentVersions.vue'
import KnowledgeProbe from '../components/knowledge/KnowledgeProbe.vue'

const result = shallowRef<DocumentPage>()
const busy = shallowRef(false)
const loading = shallowRef(false)
const uploading = shallowRef(false)
const replace = shallowRef<KnowledgeDocument>()
const inspecting = shallowRef<KnowledgeDocument>()
const error = shallowRef('')
const route = useRoute()
const router = useRouter()
const failedOnly = computed(() => route.query.status === 'FAILED')
const tracked = shallowRef<KnowledgeDocument>()
const offPage = computed(() => {
  const document = tracked.value
  return document && !failedOnly.value && !result.value?.items.some((item) => item.id === document.id) ? document : undefined
})
let trackedId: number | undefined
let poll: ReturnType<typeof setTimeout> | undefined
let requestNumber = 0

async function load(page = 1) {
  clearTimeout(poll)
  const request = ++requestNumber
  loading.value = true
  error.value = ''
  try {
    const data = await queryDocuments(page, failedOnly.value ? 'FAILED' : undefined)
    if (request !== requestNumber) return
    result.value = data
    if (trackedId !== undefined && !failedOnly.value) {
      const item = data.items.find((document) => document.id === trackedId)
        ?? (await getDocument(trackedId, 1)).document
      if (request !== requestNumber) return
      tracked.value = item
      if (!processing(item)) trackedId = undefined
    }
    if (data.items.some(processing) || (trackedId !== undefined && !failedOnly.value)) {
      poll = setTimeout(() => void load(page), 2000)
    }
  } catch (failure) {
    if (request === requestNumber) error.value = apiError(failure)
  } finally {
    if (request === requestNumber) loading.value = false
  }
}

function processing(item: KnowledgeDocument) {
  return item.status === 'PENDING' || item.status === 'PROCESSING'
}

async function showProcessing(id: number, page = result.value?.page ?? 1) {
  trackedId = id
  tracked.value = undefined
  if (failedOnly.value) {
    await router.replace({ query: { ...route.query, status: undefined } })
  } else {
    await load(page)
  }
}

function uploaded(id: number) {
  uploading.value = false
  void showProcessing(id, replace.value ? result.value?.page : 1)
}

function chooseUpload(target?: KnowledgeDocument) {
  replace.value = target
  uploading.value = true
}

async function run(id: number, action: 'reindex' | 'retry' | 'delete') {
  busy.value = true
  error.value = ''
  try {
    await changeDocument(id, action)
    if (action === 'delete') {
      if (trackedId === id) trackedId = undefined
      if (tracked.value?.id === id) tracked.value = undefined
      await load()
    } else {
      await showProcessing(id)
    }
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    busy.value = false
  }
}

watch(failedOnly, () => {
  result.value = undefined
  void load()
}, { immediate: true })
onBeforeUnmount(() => {
  requestNumber++
  clearTimeout(poll)
})
</script>

<template>
  <section>
    <header class="page-header">
      <div><h1>知识库</h1><p>管理企业文档和版本，核验回答的知识出处。</p></div>
      <ElButton type="primary" @click="chooseUpload()">上传文档</ElButton>
    </header>
    <div class="knowledge-grid">
      <section class="surface" aria-label="知识文档" :aria-busy="loading">
        <div class="table-heading">
          <h2>{{ failedOnly ? '失败知识文档' : '知识文档' }}</h2>
          <RouterLink v-if="failedOnly" :to="{ name: 'knowledge' }">查看全部</RouterLink>
          <ElButton @click="load(result?.page)">刷新状态</ElButton>
        </div>
        <ElAlert v-if="error" :title="error" type="error" :closable="false" show-icon />
        <p v-if="offPage" role="status">
          {{ offPage.name }} · {{ documentStatusLabels[offPage.status] }}
        </p>
        <p v-if="loading && !result" role="status">正在加载文档…</p>
        <DocumentTable v-if="result" :result="result" :busy="busy" @page="load" @inspect="inspecting = $event"
          @replace="chooseUpload" @run="run" />
      </section>
      <KnowledgeProbe />
    </div>
    <DocumentUpload v-if="uploading" :replace="replace" @close="uploading = false" @uploaded="uploaded" />
    <DocumentVersions v-if="inspecting" :document="inspecting" @close="inspecting = undefined" />
  </section>
</template>

<style scoped>
.knowledge-grid { display: grid; grid-template-columns: minmax(0, 1.6fr) minmax(0, 1fr); align-items: start; gap: 16px; }
.table-heading { display: flex; justify-content: space-between; align-items: center; gap: 12px; margin-bottom: 10px; }
h2 { margin: 0; font-size: 17px; }
@media (max-width: 1350px) { .knowledge-grid { grid-template-columns: 1fr; } }
</style>
