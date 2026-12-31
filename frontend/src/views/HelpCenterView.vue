<script setup lang="ts">
import { ElAlert, ElButton, ElInput, ElPagination } from 'element-plus'
import { computed, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getGuide, listGuides, type GuideDetail, type GuidePage } from '../api/help'
import { apiError } from '../api/http'
import AnswerMarkdown from '../components/chat/AnswerMarkdown.vue'

const route = useRoute()
const router = useRouter()
const keyword = computed(() => typeof route.query.q === 'string' ? route.query.q.trim().slice(0, 100) : '')
const searchText = shallowRef('')
const list = shallowRef<GuidePage>()
const detail = shallowRef<GuideDetail>()
const loading = shallowRef(false)
const error = shallowRef('')
let requestId = 0

async function load(page = 1) {
  const request = ++requestId
  loading.value = true
  error.value = ''
  try {
    if (route.params.id) {
      const guide = await getGuide(Number(route.params.id), page)
      if (request === requestId) detail.value = guide
    } else {
      const guides = await listGuides(page, keyword.value)
      if (request === requestId) list.value = guides
    }
  } catch (failure) {
    if (request === requestId) error.value = apiError(failure)
  } finally {
    if (request === requestId) loading.value = false
  }
}

watch([() => route.params.id, keyword], () => {
  detail.value = undefined
  list.value = undefined
  searchText.value = keyword.value
  void load()
}, { immediate: true })

function search() {
  const q = searchText.value.trim()
  if (q === keyword.value) {
    void load()
    return
  }
  void router.push({ name: 'help', query: { q: q || undefined } })
}

function sectionText(part: GuideDetail['sections'][number]) {
  const firstLineEnd = part.content.indexOf('\n')
  const heading = part.content.slice(0, firstLineEnd).match(/^#{1,6}\s+(.+)$/)?.[1]
  return firstLineEnd >= 0 && heading?.trim() === part.location ? part.content.slice(firstLineEnd + 1) : part.content
}
</script>

<template>
  <section :aria-busy="loading">
    <RouterLink v-if="route.params.id" class="back" :to="{ name: 'help', query: { q: keyword || undefined } }">返回帮助中心</RouterLink>
    <header class="page-header">
      <div><h1>{{ detail?.document.name ?? '帮助中心' }}</h1>
        <p>{{ route.params.id ? '客户帮助文档' : '浏览企业政策、售后说明与操作指南。' }}</p></div>
    </header>
    <form v-if="!route.params.id" class="search" role="search" aria-label="搜索帮助文档" @submit.prevent="search">
      <ElInput v-model="searchText" aria-label="帮助文档关键词" placeholder="搜索标题、章节或正文" maxlength="100" clearable @clear="search" />
      <ElButton type="primary" native-type="submit" :loading="loading">搜索</ElButton>
    </form>
    <ElAlert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <p v-if="loading && !list && !detail" role="status">正在加载文档…</p>
    <ul v-if="list?.items.length" class="library surface" aria-label="客户帮助文档">
      <li v-for="guide in list.items" :key="guide.id">
        <RouterLink :to="{ name: 'help-document', params: { id: guide.id }, query: { q: keyword || undefined } }">{{ guide.name }}</RouterLink>
        <p v-if="guide.excerpt">{{ guide.excerpt }}</p>
      </li>
    </ul>
    <p v-if="list?.total === 0" class="surface">{{ keyword ? '没有符合该关键词的帮助文档。' : '暂无已发布的帮助文档。' }}</p>
    <ElPagination v-if="list && list.total > list.size" layout="prev, pager, next" :total="list.total"
      :page-size="list.size" :current-page="list.page" @current-change="load" />
    <article v-if="detail" class="surface guide">
      <section v-for="part in detail.sections" :key="part.ordinal">
        <h2>{{ part.location }}</h2>
        <AnswerMarkdown v-if="detail.document.name.toLowerCase().endsWith('.md')" :content="sectionText(part)" />
        <p v-else>{{ part.content }}</p>
      </section>
      <ElPagination v-if="detail.document.chunkCount > detail.size" layout="prev, pager, next"
        :total="detail.document.chunkCount" :page-size="detail.size" :current-page="detail.page" @current-change="load" />
    </article>
  </section>
</template>

<style scoped>
.back, .library a { color: var(--accent); }
.back { display: inline-block; margin-bottom: 16px; }
.search { display: flex; gap: 8px; max-width: 500px; margin-bottom: 16px; }
.library { list-style: none; padding-block: 5px; margin: 0 0 12px; max-width: 850px; }
.library li { padding: 17px 0; }
.library li + li, .guide section + section { border-top: 1px solid var(--line); }
.library a { font-size: 17px; font-weight: 650; overflow-wrap: anywhere; }
.library p { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; margin: 5px 0 0; color: var(--muted); }
.guide { max-width: 850px; }
.guide section { padding: 15px 0; }
.guide h2 { margin: 0 0 8px; font-size: 16px; }
.guide p { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.75; }
</style>
