import { http, type ApiResponse } from './http'
import type { KnowledgeAnswer } from './knowledge'

export const stateLabels = {
  NEW: '待分配',
  ASSIGNED: '已分配',
  IN_PROGRESS: '处理中',
  WAITING_CUSTOMER: '等待客户反馈',
  PENDING_APPROVAL: '等待审批',
  RESOLVED: '已解决',
  CLOSED: '已关闭',
} as const

export const priorityLabels = { P1: 'P1 · 紧急', P2: 'P2 · 高', P3: 'P3 · 普通', P4: 'P4 · 低' } as const

export type TicketState = keyof typeof stateLabels
export type TicketPriority = keyof typeof priorityLabels

export interface TicketInput {
  subject: string
  description: string
  priority: TicketPriority
  customerUserId?: number
  orderNumber?: string
}

export interface Ticket extends Omit<TicketInput, 'orderNumber'> {
  id: number
  customerId: number
  customerUserId: number
  customerName: string
  assigneeId: number | null
  assigneeName: string | null
  status: TicketState
  createdAt: string
  updatedAt: string
  slaDueAt: string
  resolvedAt: string | null
  closedAt: string | null
  archivedAt: string | null
  takenOverBy: number | null
  takeoverName: string | null
  takenOverAt: string | null
  overdue: boolean
  resolutionSeconds: number | null
  orderNumber: string | null
}

export interface TicketFilters {
  q: string
  status?: TicketState
  priority?: TicketPriority
  archived: boolean
  overdue?: boolean
}

export interface TicketPage {
  items: Ticket[]
  total: number
  page: number
  size: number
}

export interface Overview {
  total: number
  open: number
  overdue: number
  averageResolutionSeconds: number | null
}

export interface Comment {
  id: number
  authorId: number
  authorName: string
  content: string
  createdAt: string
}

export interface Operation {
  id: number
  actorName: string | null
  operation: string
  fromStatus: TicketState | null
  toStatus: TicketState
  detail: string
  createdAt: string
}

export interface TicketDetail {
  ticket: Ticket
  comments: Comment[]
  operations: Operation[]
  attachments: Attachment[]
  rating: TicketRating | null
}

export interface Attachment { id: number; commentId: number | null; name: string; mediaType: string; sizeBytes: number }
export interface TicketRating { stars: number; feedback: string; createdAt: string }
export interface Collaboration {
  takeoverName: string | null
  status: TicketState
  updatedAt: string
  customerUserId: number
  orderNumber: string | null
}

export interface Candidate { id: number; displayName: string; openCount: number }
export interface Customer { userId: number; displayName: string; username: string }
export interface Notice { id: number; ticketId: number | null; kind: string; content: string; createdAt: string }
export interface TicketAdvice {
  status: 'COMPLETED' | 'FAILED'
  modelMode: 'MOCK' | 'OPENAI'
  category: string | null
  summary: string | null
  recommendedPriority: TicketPriority | null
  department: string | null
  assigneeName: string | null
  fields: string | null
  assigneeId: number | null
}

export async function fetchTicketAdvice(id: number) {
  return (await http.get<ApiResponse<TicketAdvice | null>>(`/tickets/${id}/advice`)).data.data
}

export async function adoptTicketAdvice(id: number) {
  return (await http.post<ApiResponse<Ticket>>(`/tickets/${id}/advice/adopt`)).data.data
}

export async function fetchReplyDraft(id: number) {
  return (await http.post<ApiResponse<KnowledgeAnswer>>(`/tickets/${id}/reply-draft`, undefined, { timeout: 100_000 })).data.data
}

export async function queryTickets(filters: TicketFilters, page: number, signal?: AbortSignal) {
  return (await http.get<ApiResponse<TicketPage>>('/tickets', {
    params: { ...filters, page, size: 20 }, signal,
  })).data.data
}

export async function fetchOverview() {
  return (await http.get<ApiResponse<Overview>>('/tickets/overview')).data.data
}

export async function fetchTicket(id: number, activityPage: number) {
  return (await http.get<ApiResponse<TicketDetail>>(`/tickets/${id}`, { params: { activityPage } })).data.data
}

export async function createTicket(input: TicketInput, idempotencyKey: string, draftId?: number, files: File[] = []) {
  return (await http.post<ApiResponse<Ticket>>('/tickets', attachmentBody(input, files), {
    headers: { 'Idempotency-Key': idempotencyKey, 'Assistant-Draft-Id': draftId },
  })).data.data
}

export async function updateTicket(id: number, input: TicketInput) {
  return (await http.put<ApiResponse<Ticket>>(`/tickets/${id}`, input)).data.data
}

export async function fetchCustomers(q: string, signal: AbortSignal, includeUserId?: number) {
  return (await http.get<ApiResponse<Customer[]>>('/tickets/customers', { params: { q, includeUserId }, signal })).data.data
}

export async function fetchCandidates() {
  return (await http.get<ApiResponse<Candidate[]>>('/tickets/candidates')).data.data
}

export async function assignTicket(id: number, assigneeId?: number) {
  await http.post(`/tickets/${id}/assign`, { assigneeId })
}

export async function moveTicket(id: number, status: TicketState) {
  await http.post(`/tickets/${id}/status`, { status })
}

function attachmentBody<T>(request: T, files: File[]) {
  if (files.length === 0) return request
  const body = new FormData()
  body.append('request', new Blob([JSON.stringify(request)], { type: 'application/json' }))
  for (const file of files) body.append('files', file)
  return body
}

export async function postComment(id: number, content: string, files: File[] = []) {
  await http.post(`/tickets/${id}/comments`, attachmentBody({ content }, files))
}

export async function downloadAttachment(ticket: number, id: number, signal?: AbortSignal) {
  return (await http.get<Blob>(`/tickets/${ticket}/attachments/${id}`, { responseType: 'blob', signal })).data
}

export async function rateTicket(id: number, stars: number, feedback: string) {
  return (await http.post<ApiResponse<TicketRating>>(`/tickets/${id}/rating`, { stars, feedback })).data.data
}

export async function getCollaboration(id: number, signal: AbortSignal) {
  return (await http.get<ApiResponse<Collaboration>>(`/tickets/${id}/collaboration`, { signal })).data.data
}

export async function archiveTicket(id: number) {
  await http.delete(`/tickets/${id}`)
}

export async function takeOverTicket(id: number, enabled: boolean) {
  await http.put(`/tickets/${id}/takeover`, { enabled })
}

export async function fetchInbox() {
  return (await http.get<ApiResponse<Notice[]>>('/notifications')).data.data
}

export async function fetchUnreadCount() {
  return (await http.get<ApiResponse<number>>('/notifications/unread-count')).data.data
}

export async function readNotice(id: number) {
  await http.post(`/notifications/${id}/read`)
}

export async function readAllNotices() {
  await http.post('/notifications/read-all')
}
