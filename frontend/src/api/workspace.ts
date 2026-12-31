import { http, type ApiResponse } from './http'
import type { TicketPriority, TicketState } from './tickets'

export interface WorkItem { id: number; subject: string; priority: TicketPriority; status: TicketState; slaDueAt: string }
export interface WorkspaceSummary {
  workItems: WorkItem[]
  overdue: number | null
  pendingApprovals: number | null
  failedDocuments: number | null
}

export async function fetchWorkspace() {
  return (await http.get<ApiResponse<WorkspaceSummary>>('/workspace')).data.data
}
