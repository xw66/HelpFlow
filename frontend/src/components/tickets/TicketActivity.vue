<script setup lang="ts">
import { ElAlert, ElButton, ElInput, ElPopconfirm } from 'element-plus'
import { computed, shallowRef } from 'vue'
import { apiError } from '../../api/http'
import { fetchReplyDraft, postComment, stateLabels, type Attachment, type TicketDetail } from '../../api/tickets'
import type { Source } from '../../api/knowledge'
import KnowledgeSources from '../knowledge/KnowledgeSources.vue'
import TicketAttachment from './TicketAttachment.vue'
import TicketFilePicker from './TicketFilePicker.vue'
import { formatDate } from './ticketFormat'

const props = defineProps<{ detail: TicketDetail; page: number; draftingAllowed: boolean }>()
const emit = defineEmits<{ changed: []; page: [page: number] }>()
const comment = shallowRef('')
const submitting = shallowRef(false)
const error = shallowRef('')
const generating = shallowRef(false)
const sources = shallowRef<Source[]>([])
const files = shallowRef<File[]>([])
const attachments = computed(() => {
  const groups = new Map<number, Attachment[]>()
  for (const file of props.detail.attachments) {
    if (file.commentId !== null) {
      const group = groups.get(file.commentId) ?? []
      group.push(file)
      groups.set(file.commentId, group)
    }
  }
  return groups
})
const canSubmit = computed(() => Boolean(comment.value.trim() || files.value.length))

async function draft() {
  generating.value = true
  error.value = ''
  try {
    const response = await fetchReplyDraft(props.detail.ticket.id)
    comment.value = response.answer
    sources.value = response.sources
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    generating.value = false
  }
}

async function submit() {
  if (!canSubmit.value || submitting.value) return
  submitting.value = true
  error.value = ''
  try {
    await postComment(props.detail.ticket.id, comment.value.trim(), files.value)
    comment.value = ''
    sources.value = []
    files.value = []
    emit('changed')
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <section class="surface" aria-labelledby="comments-title">
    <h2 id="comments-title">工单留言</h2>
    <form v-if="!detail.ticket.archivedAt && detail.ticket.status !== 'CLOSED'" class="reply" @submit.prevent="submit">
      <ElAlert v-if="error" type="error" :title="error" :closable="false" show-icon />
      <ElInput v-model="comment" type="textarea" :rows="3" aria-label="留言内容"
        placeholder="写下给工单参与者的留言" maxlength="4000" :disabled="generating" />
      <KnowledgeSources v-if="sources.length" :sources="sources" />
      <TicketFilePicker v-model="files" label="上传留言附件" :disabled="submitting" />
      <div>
        <ElButton native-type="submit" type="primary" :loading="submitting" :disabled="!canSubmit || generating">发送留言</ElButton>
        <ElPopconfirm v-if="draftingAllowed && comment.trim()" title="用新生成的回复覆盖现有草稿？"
          confirm-button-text="覆盖现有草稿" cancel-button-text="保留" :width="245" @confirm="draft">
          <template #reference>
            <ElButton :loading="generating" :disabled="submitting">重新生成回复草稿</ElButton>
          </template>
        </ElPopconfirm>
        <ElButton v-else-if="draftingAllowed" :loading="generating" :disabled="submitting"
          @click="draft">生成可编辑回复草稿</ElButton>
      </div>
    </form>
    <ol v-if="detail.comments.length" class="timeline">
      <li v-for="entry in detail.comments" :key="entry.id">
        <div class="meta"><strong>{{ entry.authorName }}</strong><time :datetime="entry.createdAt">{{ formatDate(entry.createdAt) }}</time></div>
        <p v-if="entry.content">{{ entry.content }}</p>
        <TicketAttachment v-for="file in attachments.get(entry.id)" :key="file.id" :file="file" :ticket-id="detail.ticket.id" />
      </li>
    </ol>
    <p v-else class="empty">此页暂无留言。</p>
  </section>
  <section class="surface" aria-labelledby="history-title">
    <h2 id="history-title">处理记录</h2>
    <ol class="timeline">
      <li v-for="entry in detail.operations" :key="entry.id">
        <div class="meta"><strong>{{ entry.actorName ?? '系统' }}</strong><time :datetime="entry.createdAt">{{ formatDate(entry.createdAt) }}</time></div>
        <p>{{ entry.detail }}</p>
        <small v-if="entry.fromStatus && entry.fromStatus !== entry.toStatus">
          {{ stateLabels[entry.fromStatus] }} → {{ stateLabels[entry.toStatus] }}
        </small>
      </li>
    </ol>
    <p v-if="!detail.operations.length" class="empty">此页暂无处理记录。</p>
    <div v-if="page > 1 || detail.comments.length === 50 || detail.operations.length === 50">
      <ElButton :disabled="page === 1" @click="emit('page', page - 1)">上一页记录</ElButton>
      <ElButton :disabled="detail.comments.length < 50 && detail.operations.length < 50"
        @click="emit('page', page + 1)">下一页记录</ElButton>
    </div>
  </section>
</template>

<style scoped>
h2 { font-size: 17px; margin: 0 0 12px; }
.reply { display: grid; justify-items: start; gap: 9px; }
.timeline { list-style: none; padding: 0; margin: 0; }
li { border-bottom: 1px solid var(--line); padding: 12px 0; }
li:last-child { border-bottom: 0; }
.meta { display: flex; gap: 9px; align-items: baseline; flex-wrap: wrap; }
time, small, .empty { color: var(--muted); font-size: 13px; }
li p { margin: 6px 0 0; white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
