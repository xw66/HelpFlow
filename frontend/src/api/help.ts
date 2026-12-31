import { http, type ApiResponse } from './http'

export interface Guide { id: number; name: string; revision: number; chunkCount: number; createdAt: string; excerpt: string | null }
export interface GuidePage { items: Guide[]; total: number; page: number; size: number }
export interface GuideDetail {
  document: Guide
  sections: { ordinal: number; location: string; content: string }[]
  page: number
  size: number
}

export async function listGuides(page = 1, q = '') {
  return (await http.get<ApiResponse<GuidePage>>('/help/documents', { params: { page, q } })).data.data
}

export async function getGuide(id: number, page = 1) {
  return (await http.get<ApiResponse<GuideDetail>>(`/help/documents/${id}`, { params: { page } })).data.data
}
