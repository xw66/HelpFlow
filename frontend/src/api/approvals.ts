import { http, type ApiResponse } from './http'

export const actionLabels = { REFUND: '全额退款', COMPENSATION: '赔偿', CANCEL_ORDER: '取消订单' } as const
export const approvalLabels = { PENDING: '待审批', APPROVED: '已通过', REJECTED: '已拒绝' } as const
export type ApprovalAction = keyof typeof actionLabels
export type ApprovalState = keyof typeof approvalLabels

export interface Approval {
  id: number
  ticketId: number
  orderNumber: string
  action: ApprovalAction
  amountCents: number
  state: ApprovalState
  requesterId: number
  requesterName: string
  reviewerName: string | null
  reason: string
  opinion: string | null
  executionResult: string | null
  createdAt: string
  reviewedAt: string | null
  executedAt: string | null
}

export interface ApprovalPage { items: Approval[]; total: number; page: number; size: number }
export interface Application { action: ApprovalAction; orderNumber: string; reason: string; amountCents?: number }

export async function listApprovals(page: number, state?: ApprovalState, actionable?: boolean) {
  return (await http.get<ApiResponse<ApprovalPage>>('/approvals', { params: { page, state, actionable } })).data.data
}

export async function getApproval(id: number) {
  return (await http.get<ApiResponse<Approval>>(`/approvals/${id}`)).data.data
}

export async function ticketApprovals(id: number, page: number) {
  return (await http.get<ApiResponse<Approval[]>>(`/approvals/tickets/${id}`, { params: { page } })).data.data
}

export async function applyApproval(id: number, input: Application, draftId?: number) {
  return (await http.post<ApiResponse<Approval>>(`/approvals/tickets/${id}`, input, {
    headers: { 'Assistant-Draft-Id': draftId },
  })).data.data
}

export async function reviewApproval(id: number, approved: boolean, opinion: string) {
  return (await http.post<ApiResponse<Approval>>(`/approvals/${id}/review`, { approved, opinion })).data.data
}
