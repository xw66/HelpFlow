import { expireSession, http, sessionKey, type ApiResponse } from './http'
import type { ModelMode, Source } from './knowledge'
import type { ApprovalAction } from './approvals'
import type { TicketPriority } from './tickets'

export interface Conversation { id: number; title: string; linkedTicketId: number | null; updatedAt: string }
export interface ConversationPage { items: Conversation[]; total: number; page: number; size: number }
export interface ChatEntry {
  id: number
  role: 'USER' | 'ASSISTANT'
  content: string
  runId: string | null
  modelMode: ModelMode | null
  status: string | null
  createdTicketId: number | null
  sources: Source[]
  elapsedMs: number | null
  resolved: boolean | null
  createdAt: string
  pendingAction: AssistantAction | null
}

export interface AssistantAction {
  type: 'CREATE_TICKET' | 'PROPOSE_APPROVAL'
  state: 'PENDING' | 'CONFIRMED' | 'CANCELLED'
  ticketId: number | null
  approvalId: number | null
  payload: {
    subject: string | null; description: string | null; priority: TicketPriority | null; customerUserId: number | null
    ticketId: number | null; action: ApprovalAction | null; orderNumber: string | null; amountCents: number | null; reason: string | null
  }
}

export interface ToolTrace {
  ordinal: number
  tool: string
  status: string
  arguments?: string
  resultSummary?: string
  durationMs?: number
}

export interface TurnInput {
  question: string
}

type StreamEvent =
  | { event: 'accepted'; data: ChatEntry }
  | { event: 'tool'; data: { ordinal: number; name?: string; status: string } }
  | { event: 'done'; data: { message: ChatEntry; tools: ToolTrace[] } }
  | { event: 'delta' | 'reset' | 'notice' | 'failed'; data: { text: string } }

const path = '/conversations'

export async function listConversations(page: number) {
  return (await http.get<ApiResponse<ConversationPage>>(path, { params: { page } })).data.data
}

export async function createConversation(ticketId?: number) {
  return (await http.post<ApiResponse<Conversation>>(path, { ticketId })).data.data
}

export async function deleteConversation(id: number) {
  await http.delete(`${path}/${id}`)
}

export async function listMessages(id: number, before?: number) {
  return (await http.get<ApiResponse<ChatEntry[]>>(`${path}/${id}/messages`, { params: { before } })).data.data
}

export async function getTrace(run: string) {
  return (await http.get<ApiResponse<ToolTrace[]>>(`/agent/runs/${run}/tools`)).data.data
}

export async function markResolved(id: number, message: number, resolved: boolean) {
  await http.post(`${path}/${id}/messages/${message}/feedback`, { resolved })
}

export async function cancelAction(id: number, message: number) {
  return (await http.delete<ApiResponse<ChatEntry>>(`${path}/${id}/messages/${message}/action`)).data.data
}

export async function streamTurn(id: number, input: TurnInput, signal: AbortSignal, handle: (event: StreamEvent) => void) {
  const token = sessionStorage.getItem(sessionKey)
  if (!token) {
    expireSession(null)
    throw new Error('请重新登录。')
  }
  const response = await fetch(`/api${path}/${id}/stream`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream', 'Content-Type': 'application/json' },
    body: JSON.stringify(input),
    signal,
  })
  if (response.status === 401) expireSession(token)
  if (!response.ok || !response.body) {
    const type = response.headers.get('content-type')
    const problem = type?.includes('json') ? await response.json() as { detail?: string } : undefined
    throw new Error(problem?.detail ?? '无法打开回答流，请稍后重试。')
  }
  let value = ''
  let finished = false
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
  try {
    while (!finished) {
      const part = await reader.read()
      if (part.done) break
      value += part.value
      const packets = value.split(/\r?\n\r?\n/)
      value = packets.pop() ?? ''
      for (const packet of packets) {
        const lines = packet.split(/\r?\n/)
        const name = lines.find((line) => line.startsWith('event:'))?.slice(6).trim()
        const body = lines.filter((line) => line.startsWith('data:')).map((line) => line.slice(5).trimStart()).join('\n')
        if (!name || !body) continue
        const event = { event: name, data: JSON.parse(body) } as StreamEvent
        handle(event)
        if (name === 'done' || name === 'failed') finished = true
      }
    }
  } finally {
    reader.releaseLock()
  }
  if (!finished) throw new Error('连接已中断，刷新会话可查看服务端已保存的结果。')
}
