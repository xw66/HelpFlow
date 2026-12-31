<script setup lang="ts">
import { ElAlert, ElButton, ElInput, ElTag } from 'element-plus'
import { shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { answerKnowledge, searchKnowledge, type KnowledgeAnswer, type SearchResult } from '../../api/knowledge'
import KnowledgeSources from './KnowledgeSources.vue'

const input = shallowRef('')
const loading = shallowRef<'search' | 'answer'>()
const error = shallowRef('')
const result = shallowRef<SearchResult | KnowledgeAnswer>()

async function run(action: 'search' | 'answer') {
  const question = input.value.trim()
  if (!question || loading.value) return
  result.value = undefined
  error.value = ''
  loading.value = action
  try {
    result.value = action === 'search' ? await searchKnowledge(question) : await answerKnowledge(question)
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    loading.value = undefined
  }
}
</script>

<template>
  <section class="surface" aria-labelledby="probe-title">
    <h2 id="probe-title">检索测试</h2>
    <form class="test-form" @submit.prevent="run('search')">
      <ElInput v-model="input" type="textarea" :rows="3" aria-label="检索问题" maxlength="1000"
        placeholder="输入问题，查看命中的文档片段。" />
      <div>
        <ElButton type="primary" native-type="submit" :loading="loading === 'search'" :disabled="!input.trim() || loading === 'answer'">
          混合检索
        </ElButton>
        <ElButton :loading="loading === 'answer'" :disabled="!input.trim() || loading === 'search'" @click="run('answer')">生成回答</ElButton>
      </div>
    </form>
    <ElAlert v-if="error" class="feedback" :title="error" type="error" :closable="false" show-icon />
    <div v-if="result" class="feedback">
      <ElTag v-if="result.mode === 'MOCK'" type="warning" effect="plain">MOCK 演示</ElTag>
      <ElTag v-if="'rerankerEnabled' in result" type="info" effect="plain">
        {{ result.rerankerEnabled ? '重排序已启用' : '重排序未启用' }}
      </ElTag>
      <p v-if="'answer' in result" class="answer">{{ result.answer }}</p>
      <KnowledgeSources :sources="result.sources" />
    </div>
  </section>
</template>

<style scoped>
h2 { margin: 0 0 15px; font-size: 17px; }
.test-form { display: grid; gap: 11px; }
.feedback { margin-top: 15px; }
.feedback :deep(.el-tag + .el-tag) { margin-left: 6px; }
.answer { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.6; }
</style>
