<script setup lang="ts">
import { ElAlert, ElButton, ElPagination, ElPopconfirm } from 'element-plus'
import { computed, nextTick, onBeforeUnmount, shallowRef, watch } from 'vue'
import { useRoute } from 'vue-router'
import { createConversation, deleteConversation, listConversations, listMessages, markResolved, streamTurn,
  type ChatEntry, type Conversation, type ConversationPage, type ToolTrace, type TurnInput } from '../api/chat'
import { apiError } from '../api/http'
import ChatComposer from '../components/chat/ChatComposer.vue'
import ChatThread from '../components/chat/ChatThread.vue'
import AssistantStarter from '../components/chat/AssistantStarter.vue'
import { useTicketCollaboration } from '../components/tickets/useTicketCollaboration'
import { useSession } from '../stores/session'

const session = useSession()
const route = useRoute()
const directory = shallowRef<ConversationPage>()
const current = shallowRef<Conversation>()
const entries = shallowRef<ChatEntry[]>([])
const hasOlder = shallowRef(false)
const pending = shallowRef(false)
const turnFinished = shallowRef(false)
const requestBusy = shallowRef(false)
const draft = shallowRef('')
const notice = shallowRef('')
const traces = shallowRef<ToolTrace[]>([])
const knownTraces = shallowRef<Record<string, ToolTrace[]>>({})
const error = shallowRef('')
const composer = shallowRef<InstanceType<typeof ChatComposer>>()
const bottom = shallowRef<HTMLElement>()
const staff = computed(() => session.user?.role !== 'CUSTOMER')
const selectedOrder = shallowRef('')
const orderAccess = computed(() => session.user?.permissions.includes('TICKET_USE') === true)
const { state: collaboration } = useTicketCollaboration(() =>
  orderAccess.value ? current.value?.linkedTicketId ?? undefined : undefined)
const human = computed(() => collaboration.value?.status !== 'CLOSED' && collaboration.value?.status !== 'RESOLVED'
  ? collaboration.value?.takeoverName : null)
let outgoing: AbortController | undefined

async function directoryPage(page = 1) {
  try {
    directory.value = await listConversations(page)
    if (current.value) {
      current.value = directory.value.items.find((chat) => chat.id === current.value?.id) ?? current.value
    }
  } catch (failure) {
    error.value = apiError(failure)
  }
}

async function open(chat: Conversation) {
  if (pending.value || requestBusy.value) return
  requestBusy.value = true
  error.value = ''
  notice.value = ''
  try {
    selectedOrder.value = ''
    await selectConversation(chat)
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    requestBusy.value = false
  }
}

async function selectConversation(chat: Conversation) {
  const messages = await listMessages(chat.id)
  current.value = chat
  entries.value = messages
  knownTraces.value = {}
  hasOlder.value = messages.length === 30
  composer.value?.reset()
}

async function create(ticketId?: number) {
  if (pending.value || requestBusy.value) return
  requestBusy.value = true
  error.value = ''
  notice.value = ''
  try {
    await selectConversation(await createConversation(ticketId))
    await directoryPage()
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    requestBusy.value = false
  }
}

async function remove() {
  if (!current.value || pending.value || requestBusy.value) return
  requestBusy.value = true
  try {
    await deleteConversation(current.value.id)
    current.value = undefined
    entries.value = []
    await directoryPage()
    const latest = directory.value?.items[0]
    if (latest) await selectConversation(latest)
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    requestBusy.value = false
  }
}

async function older() {
  if (!current.value || !entries.value.length || requestBusy.value) return
  requestBusy.value = true
  try {
    const next = await listMessages(current.value.id, entries.value[0]?.id)
    entries.value = [...next, ...entries.value]
    hasOlder.value = next.length === 30
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    requestBusy.value = false
  }
}

async function send(input: TurnInput) {
  if (pending.value || requestBusy.value) return
  if (!current.value) await create()
  if (!current.value) return
  turnFinished.value = false
  pending.value = true
  error.value = ''
  notice.value = ''
  draft.value = ''
  traces.value = []
  const abort = new AbortController()
  outgoing = abort
  try {
    await streamTurn(current.value.id, input, abort.signal, (frame) => {
      switch (frame.event) {
        case 'accepted':
          entries.value = [...entries.value, frame.data]
          composer.value?.reset()
          break
        case 'delta': draft.value += frame.data.text; break
        case 'reset': draft.value = ''; break
        case 'notice': notice.value = frame.data.text; break
        case 'failed':
          turnFinished.value = true
          error.value = frame.data.text
          break
        case 'tool': {
          const frameData = frame.data
          const previous = traces.value.find((value) => value.ordinal === frameData.ordinal)
          const update: ToolTrace = { ordinal: frameData.ordinal, tool: frameData.name ?? previous?.tool ?? '未知工具',
            status: frameData.status }
          traces.value = previous ? traces.value.map((value) => value.ordinal === frameData.ordinal ? update : value)
            : [...traces.value, update]
          break
        }
        case 'done':
          turnFinished.value = true
          entries.value = [...entries.value, frame.data.message]
          if (frame.data.message.runId) knownTraces.value = { ...knownTraces.value, [frame.data.message.runId]: frame.data.tools }
          break
      }
    })
    await directoryPage()
  } catch (failure) {
    if (!abort.signal.aborted) error.value = failure instanceof Error ? failure.message : apiError(failure)
  } finally {
    pending.value = false
  }
}

function askStarter(question: string) {
  const order = selectedOrder.value
  void send({ question: order ? `订单 ${order}：${question}` : question })
}

function actionChanged(id: number, change: Partial<ChatEntry>) {
  entries.value = entries.value.map((entry) => entry.id === id ? { ...entry, ...change } : entry)
  const ticketId = change.pendingAction?.ticketId
  if (ticketId && current.value && !current.value.linkedTicketId) {
    current.value = { ...current.value, linkedTicketId: ticketId }
  }
}

async function feedback(message: ChatEntry, value: boolean) {
  if (!current.value) return
  try {
    await markResolved(current.value.id, message.id, value)
    entries.value = entries.value.map((entry) => entry.id === message.id ? { ...entry, resolved: value } : entry)
  } catch (failure) {
    error.value = apiError(failure)
  }
}

watch([draft, entries], async () => {
  if (!pending.value) return
  await nextTick()
  bottom.value?.scrollIntoView({ block: 'nearest' })
})

watch([() => route.query.ticketId, () => route.query.order], async ([ticketId, order]) => {
  if (route.name !== 'assistant') return
  const linked = typeof ticketId === 'string' ? Number(ticketId) : NaN
  if (Number.isSafeInteger(linked) && linked > 0) {
    selectedOrder.value = ''
    await create(linked)
  } else {
    const fromOrder = typeof order === 'string' && /^[a-zA-Z0-9-]{1,40}$/.test(order)
    if (fromOrder) {
      selectedOrder.value = order
      current.value = undefined
      entries.value = []
    }
    requestBusy.value = true
    try {
      await directoryPage()
      const latest = directory.value?.items[0]
      if (!fromOrder && !current.value && latest) await selectConversation(latest)
    } catch (failure) {
      error.value = apiError(failure)
    } finally {
      requestBusy.value = false
    }
  }
}, { immediate: true })
onBeforeUnmount(() => outgoing?.abort())
</script>

<template>
  <section>
    <header class="page-header"><div><h1>智能助手</h1><p>查订单、找答案，需要时请客服接手。</p></div></header>
    <ElAlert v-if="error" class="error" :title="error" type="error" show-icon :closable="false" />
    <div class="chat-layout">
      <aside class="surface sessions" aria-label="历史会话">
        <ElButton type="primary" :disabled="pending || requestBusy" @click="create()">新建会话</ElButton>
        <div class="session-list">
          <button v-for="chat in directory?.items" :key="chat.id" :class="{ selected: current?.id === chat.id }"
            :disabled="pending || requestBusy" @click="open(chat)">{{ chat.title }}</button>
        </div>
        <ElPagination v-if="directory && directory.total > directory.size" small layout="prev, pager, next"
          :total="directory.total" :page-size="directory.size" :current-page="directory.page" @current-change="directoryPage" />
      </aside>
      <section class="surface conversation" aria-label="当前会话">
        <template v-if="current">
          <div class="chat-header">
            <h2>{{ current.title }}</h2>
            <RouterLink v-if="current.linkedTicketId" :to="{ name: 'ticket-detail', params: { id: current.linkedTicketId } }">
              关联工单 #{{ current.linkedTicketId }}
            </RouterLink>
            <ElPopconfirm title="删除当前会话？" @confirm="remove">
              <template #reference><ElButton text :disabled="pending || requestBusy">删除会话</ElButton></template>
            </ElPopconfirm>
          </div>
          <ElAlert v-if="human" :title="`当前由人工客服 ${human} 服务中`" type="success" show-icon :closable="false">
            <RouterLink :to="{ name: 'ticket-detail', params: { id: current.linkedTicketId } }">前往工单留言与客服沟通</RouterLink>
          </ElAlert>
          <ElAlert v-if="notice" :title="notice" type="info" :closable="false" />
          <div class="messages">
            <ElButton v-if="hasOlder" text :disabled="pending || requestBusy" @click="older">加载更早消息</ElButton>
            <AssistantStarter v-if="!entries.length && !pending" :busy="requestBusy" @select="askStarter" />
            <ChatThread v-else :key="current.id" :entries="entries" :draft="draft" :busy="pending && !turnFinished" :traces="traces"
              :known-traces="knownTraces" :conversation-id="current.id" :linked-ticket-id="current.linkedTicketId"
              :staff="staff" @feedback="feedback" @action-changed="actionChanged" />
            <div ref="bottom"></div>
          </div>
        </template>
        <AssistantStarter v-else :busy="requestBusy" @select="askStarter" />
        <ChatComposer ref="composer" v-model:order="selectedOrder" :busy="pending || requestBusy" :human="Boolean(human)"
          :show-orders="orderAccess && (!staff || Boolean(collaboration?.customerUserId))"
          :staff="staff" :customer-user-id="collaboration?.customerUserId" @submit="send" />
      </section>
    </div>
  </section>
</template>

<style scoped>
.chat-layout { display: grid; grid-template-columns: minmax(170px, 230px) minmax(0, 1fr); gap: 14px; align-items: start; }
.sessions { padding: 15px; }
.sessions > .el-button { width: 100%; }
.session-list { display: grid; gap: 6px; margin: 12px 0 0; }
.session-list button { border: 1px solid transparent; background: white; padding: 8px; text-align: left; border-radius: 7px;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap; cursor: pointer; color: #172822; }
.session-list button.selected { border-color: #caddd1; background: #edf5f0; }
.conversation { display: grid; gap: 13px; }
.chat-header { display: flex; justify-content: space-between; gap: 8px; align-items: center; flex-wrap: wrap; }
h2 { font-size: 17px; margin: 0; overflow-wrap: anywhere; }
.chat-header a { color: var(--accent); font-size: 13px; }
.messages { overflow-y: auto; max-height: min(58vh, 740px); min-height: 210px; }
.error { margin-bottom: 14px; }
@media(max-width: 850px) { .chat-layout { grid-template-columns: 1fr; } }
</style>
