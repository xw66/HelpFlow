import { http, type ApiResponse } from './http'

export interface Rank { label: string; volume: number }
export type AnalyticsRange = 'TODAY' | 'LAST_7_DAYS' | 'LAST_30_DAYS'
export interface Analytics {
  tickets: { total: number; today: number; open: number; resolved: number; averageResolutionSeconds: number | null; overdue: number }
  ai: { answers: number; knowledgeHits: number; aiTickets: number; automaticResolutions: number; advisedTickets: number }
  questions: Rank[]
  workload: Rank[]
  trend: Rank[]
  satisfaction: { average: number | null; responses: number }
  firstResponseSeconds: number | null
  blindSpots: Rank[]
}

export async function fetchAnalytics(range: AnalyticsRange) {
  return (await http.get<ApiResponse<Analytics>>('/analytics/overview', { params: { range } })).data.data
}
