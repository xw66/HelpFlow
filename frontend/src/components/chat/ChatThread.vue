<script setup lang="ts">
import { ElButton, ElTag } from 'element-plus'
import { shallowRef } from 'vue'
import { getTrace, type ChatEntry, type ToolTrace } from '../../api/chat'
import { apiError } from '../../api/http'
import KnowledgeSources from '../knowledge/KnowledgeSources.vue'
import ToolTraceList from './ToolTraceList.vue'
import AnswerMarkdown from './AnswerMarkdown.vue'
import AssistantActionCard from './AssistantActionCard.vue'

const props = defineProps<{
  entries: ChatEntry[]; draft: string; busy: boolean; traces: ToolTrace[]; knownTraces: Record<string, ToolTrace[]>
  conversationId: number; linkedTicketId: number | null; staff: boolean
}>()
defineEmits<{ feedback: [message: ChatEntry, resolved: boolean]; actionChanged: [id: number, change: Partial<ChatEntry>] }>()
const history = shallowRef<Record<string, ToolTrace[]>>({})
const errors = shallowRef<Record<string, string>>({})
const loading = shallowRef<string>()

async function load(run: string) {
  if (history.value[run] || props.knownTraces[run]) return
  loading.value = run
  try {
    history.value = { ...history.value, [run]: await getTrace(run) }
  } catch (error) {
    errors.value = { ...errors.value, [run]: apiError(error) }
  } finally {
    loading.value = undefined
  }
}
</script>

<template>
  <div class="thread">
    <article v-for="entry in entries" :key="entry.id" :class="['message', { own: entry.role === 'USER' }]">
      <header>
        <strong>{{ entry.role === 'USER' ? '你' : 'HelpFlow 助手' }}</strong>
        <ElTag v-if="entry.modelMode === 'MOCK'" size="small" effect="plain" type="warning">MOCK 演示</ElTag>
        <ElTag v-if="entry.status && entry.status !== 'COMPLETED'" size="small" effect="plain" type="danger">本轮未完成</ElTag>
      </header>
      <p v-if="entry.role === 'USER'">{{ entry.content }}</p>
      <AnswerMarkdown v-else :content="entry.content" />
      <RouterLink v-if="entry.createdTicketId" :to="{ name: 'ticket-detail', params: { id: entry.createdTicketId } }">
        查看工单 #{{ entry.createdTicketId }}
      </RouterLink>
      <AssistantActionCard v-if="entry.pendingAction && entry.runId" :action="entry.pendingAction" :message-id="entry.id"
        :run-id="entry.runId" :conversation-id="conversationId" :linked-ticket-id="linkedTicketId" :staff="staff"
        @changed="$emit('actionChanged', entry.id, $event)" />
      <KnowledgeSources v-if="entry.sources.length" :sources="entry.sources" :debug="staff" />
      <details v-if="entry.runId" class="activity" @toggle="($event.target as HTMLDetailsElement).open && load(entry.runId)">
        <summary>{{ staff ? '工具调用记录' : '处理过程' }}</summary>
        <p v-if="loading === entry.runId">正在查询记录…</p>
        <p v-if="errors[entry.runId]">{{ errors[entry.runId] }}</p>
        <ToolTraceList :traces="knownTraces[entry.runId] ?? history[entry.runId] ?? []" :debug="staff" />
      </details>
      <div v-if="entry.status === 'COMPLETED'" class="feedback">
        <ElButton text size="small" :type="entry.resolved === true ? 'primary' : 'default'" @click="$emit('feedback', entry, true)">已解决</ElButton>
        <ElButton text size="small" :type="entry.resolved === false ? 'primary' : 'default'" @click="$emit('feedback', entry, false)">仍需帮助</ElButton>
      </div>
    </article>
    <article v-if="busy" class="message" aria-live="polite">
      <header><strong>HelpFlow 助手</strong><small>处理中</small></header>
      <ToolTraceList :traces="traces" :debug="staff" />
      <AnswerMarkdown v-if="draft" :content="draft" />
    </article>
  </div>
</template>

<style scoped>
.thread { display: grid; gap: 12px; }
.message { background: #fff; border: 1px solid var(--line); border-radius: 9px; padding: 13px 15px; }
.message.own { background: #edf5f0; }
header { display: flex; align-items: center; gap: 8px; font-size: 13px; flex-wrap: wrap; }
header small { color: var(--muted); }
.message p { margin: 7px 0; white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.65; }
.message a { color: var(--accent); }
.activity { margin-top: 9px; font-size: 13px; }
summary { cursor: pointer; }
.feedback { margin-top: 8px; }
</style>
