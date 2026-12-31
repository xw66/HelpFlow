<script setup lang="ts">
import { shallowRef } from 'vue'

defineProps<{ disabled: boolean; label: string }>()
const files = defineModel<File[]>({ required: true })
const error = shallowRef('')

function add(event: Event) {
  const input = event.target as HTMLInputElement
  const selected = Array.from(input.files ?? [])
  input.value = ''
  error.value = ''
  if (files.value.length + selected.length > 3) {
    error.value = '每次最多添加 3 个附件。'
    return
  }
  if (selected.some((file) => !/\.(png|jpe?g|webp|pdf)$/i.test(file.name) || !file.size || file.size > 2 * 1024 * 1024)) {
    error.value = '支持 PNG、JPG、WEBP 和 PDF，单个文件最大 2 MiB。'
    return
  }
  files.value = [...files.value, ...selected]
}
</script>

<template>
  <div class="files">
    <label><span>{{ label }}</span><input type="file" :aria-label="label" multiple :disabled="disabled"
      accept=".png,.jpg,.jpeg,.webp,.pdf" @change="add" /></label>
    <small>支持图片和 PDF，每次最多 3 个，单个最大 2 MiB。</small>
    <span v-if="error" class="error" role="alert">{{ error }}</span>
    <ul v-if="files.length">
      <li v-for="(file, index) in files" :key="index">
        <span>{{ file.name }}</span>
        <button type="button" :disabled="disabled" :aria-label="`移除 ${file.name}`"
          @click="files = files.filter((_, position) => position !== index)">移除</button>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.files, label { display: grid; gap: 5px; width: 100%; }
label > span { font-weight: 600; }
input { width: 100%; color: var(--muted); font-size: 13px; }
input::file-selector-button { padding: 5px 9px; margin-inline-end: 8px; border: 1px solid var(--line); border-radius: 5px; background: #f4f8f5; color: var(--accent); cursor: pointer; }
small { color: var(--muted); }
.error { color: var(--el-color-danger); }
ul { list-style: none; padding: 0; margin: 0; }
li { display: flex; align-items: baseline; gap: 8px; color: var(--muted); overflow-wrap: anywhere; }
button { border: 0; padding: 2px 0; background: transparent; color: var(--accent); cursor: pointer; }
</style>
