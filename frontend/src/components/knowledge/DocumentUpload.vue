<script setup lang="ts">
import { ElAlert, ElButton, ElDialog, ElOption, ElSelect } from 'element-plus'
import { shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { uploadDocument, visibilityLabels, type KnowledgeDocument, type Visibility } from '../../api/knowledge'

const props = defineProps<{ replace?: KnowledgeDocument }>()
const emit = defineEmits<{ close: []; uploaded: [id: number] }>()
const file = shallowRef<File>()
const visibility = shallowRef<Visibility>('STAFF')
const uploading = shallowRef(false)
const error = shallowRef('')

function select(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0]
  error.value = ''
}

async function upload() {
  if (!file.value || uploading.value) return
  if (file.value.size > 10 * 1024 * 1024) {
    error.value = '单个文件最多 10 MB。'
    return
  }
  uploading.value = true
  error.value = ''
  try {
    const document = await uploadDocument(file.value, visibility.value, props.replace?.id)
    emit('uploaded', document.id)
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <ElDialog :model-value="true" :title="replace ? '上传新版本' : '上传知识文档'" width="min(500px, 92vw)"
    :close-on-click-modal="false" :show-close="!uploading" :close-on-press-escape="!uploading" @close="emit('close')">
    <form class="form" @submit.prevent="upload">
      <ElAlert v-if="error" type="error" :title="error" :closable="false" show-icon />
      <label for="document-file">文档</label>
      <input id="document-file" type="file" accept=".pdf,.docx,.txt,.md" @change="select" />
      <small>支持 PDF、DOCX、TXT、Markdown，单个文件最大 10 MB。</small>
      <template v-if="!replace">
        <label for="document-visibility">可见范围</label>
        <ElSelect id="document-visibility" v-model="visibility">
          <ElOption v-for="(label, value) in visibilityLabels" :key="value" :value="value" :label="label" />
        </ElSelect>
      </template>
      <ElButton type="primary" native-type="submit" :disabled="!file" :loading="uploading">提交并索引</ElButton>
    </form>
  </ElDialog>
</template>

<style scoped>
.form { display: grid; gap: 10px; }
.form small { color: var(--muted); }
.form input { max-width: 100%; }
.form .el-button { justify-self: start; margin-top: 6px; }
</style>
