<script setup lang="ts">
import { ElButton } from 'element-plus'
import { computed, onBeforeUnmount, onMounted, shallowRef, useTemplateRef } from 'vue'
import { apiError } from '../../api/http'
import { downloadAttachment, type Attachment } from '../../api/tickets'

const props = defineProps<{ ticketId: number; file: Attachment }>()
const picture = computed(() => props.file.mediaType.startsWith('image/'))
const figure = useTemplateRef<HTMLElement>('figure')
const preview = shallowRef('')
const error = shallowRef('')
const loading = shallowRef(false)
const request = new AbortController()
let observer: IntersectionObserver | undefined

async function loadPreview() {
  try {
    const blob = await downloadAttachment(props.ticketId, props.file.id, request.signal)
    if (!request.signal.aborted) preview.value = URL.createObjectURL(blob)
  } catch (failure) {
    if (!request.signal.aborted) error.value = apiError(failure)
  }
}

async function download() {
  loading.value = true
  error.value = ''
  try {
    const existing = preview.value
    const url = existing ||
      URL.createObjectURL(await downloadAttachment(props.ticketId, props.file.id, request.signal))
    const link = document.createElement('a')
    link.href = url
    link.download = props.file.name
    link.click()
    if (!existing) setTimeout(() => URL.revokeObjectURL(url), 1000)
  } catch (failure) {
    if (!request.signal.aborted) error.value = apiError(failure)
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  if (!picture.value || !figure.value) return
  observer = new IntersectionObserver(([entry]) => {
    if (!entry?.isIntersecting) return
    observer?.disconnect()
    void loadPreview()
  }, { rootMargin: '180px' })
  observer.observe(figure.value)
})
onBeforeUnmount(() => {
  observer?.disconnect()
  request.abort()
  if (preview.value) URL.revokeObjectURL(preview.value)
})
</script>

<template>
  <figure ref="figure" class="attachment">
    <img v-if="preview" :src="preview" :alt="file.name" />
    <figcaption>
      <span>{{ file.name }}</span>
      <ElButton size="small" link :loading="loading" :aria-label="`下载 ${file.name}`" @click="download">下载</ElButton>
    </figcaption>
    <small v-if="error" role="alert">{{ error }}</small>
  </figure>
</template>

<style scoped>
.attachment { margin: 4px 0; padding: 8px; border: 1px solid var(--line); border-radius: 7px; width: fit-content; max-width: 100%; }
img { display: block; max-height: 170px; max-width: min(100%, 280px); object-fit: contain; }
figcaption { display: flex; gap: 9px; align-items: center; font-size: 13px; overflow-wrap: anywhere; }
small { color: var(--el-color-danger); }
</style>
