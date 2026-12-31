<script setup lang="ts">
import MarkdownIt from 'markdown-it'
import { computed } from 'vue'

const props = defineProps<{ content: string }>()
// Raw HTML stays escaped. Only explicit HTTP(S) links are allowed, and images never load.
const markdown = new MarkdownIt({ html: false, breaks: true }).disable('image')
markdown.validateLink = (url) => /^https?:\/\//i.test(url)
const rendered = computed(() => markdown.render(props.content))
</script>

<template>
  <div class="answer" v-html="rendered"></div>
</template>

<style scoped>
.answer { overflow-wrap: anywhere; line-height: 1.65; }
.answer :deep(p) { margin: 7px 0; }
.answer :deep(a) { color: var(--accent); }
.answer :deep(pre) { overflow: auto; border-radius: 7px; padding: 10px; background: #f0f5f1; }
.answer :deep(blockquote) { margin-inline: 0; padding-inline-start: 12px; border-inline-start: 3px solid var(--line); }
.answer :deep(table) { display: block; overflow: auto; border-collapse: collapse; }
.answer :deep(th), .answer :deep(td) { border: 1px solid var(--line); padding: 3px 8px; }
</style>
