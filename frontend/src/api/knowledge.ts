import { http, type ApiResponse } from './http'

export type ModelMode = 'MOCK' | 'OPENAI'
export type Visibility = 'STAFF' | 'CUSTOMER'
export type DocumentStatus = 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED'

export const documentStatusLabels: Record<DocumentStatus, string> = {
  PENDING: '待处理', PROCESSING: '索引中', COMPLETED: '已完成', FAILED: '失败',
}
export const visibilityLabels: Record<Visibility, string> = { STAFF: '仅企业员工', CUSTOMER: '本企业客户可见' }

export interface KnowledgeDocument {
  id: number
  name: string
  visibility: Visibility
  latestRevision: number
  publishedRevision: number | null
  status: DocumentStatus
  chunkCount: number
  errorMessage: string | null
  createdAt: string
  updatedAt: string
}

export interface DocumentVersion {
  id: number
  revision: number
  status: DocumentStatus
  chunkCount: number
  errorMessage: string | null
  createdAt: string
}

export interface DocumentPage { items: KnowledgeDocument[]; total: number; page: number; size: number }
export interface DocumentDetails { document: KnowledgeDocument; versions: DocumentVersion[] }

export interface Source {
  chunkId: string
  documentId: number
  revision: number
  name: string
  location: string
  text: string
  score: number
}

export interface SearchResult { mode: ModelMode; rerankerEnabled: boolean; sources: Source[] }
export interface KnowledgeAnswer {
  mode: ModelMode
  answer: string
  sources: Source[]
  elapsedMs: number
  promptTokens: number | null
  completionTokens: number | null
}

const path = '/knowledge/documents'
const uploadOptions = { timeout: 30_000 }

export async function fetchModelStatus() {
  return (await http.get<ApiResponse<{ mode: ModelMode }>>('/ai/status')).data.data
}

export async function queryDocuments(page: number, status?: DocumentStatus) {
  return (await http.get<ApiResponse<DocumentPage>>(path, { params: { page, size: 20, status } })).data.data
}

export async function getDocument(id: number, page: number) {
  return (await http.get<ApiResponse<DocumentDetails>>(`${path}/${id}`, { params: { page } })).data.data
}

export async function uploadDocument(file: File, visibility: Visibility, id?: number) {
  const form = new FormData()
  form.append('file', file)
  if (id === undefined) form.append('visibility', visibility)
  return (await http.post<ApiResponse<KnowledgeDocument>>(
    id === undefined ? path : `${path}/${id}/versions`, form, uploadOptions)).data.data
}

export async function changeDocument(id: number, action: 'reindex' | 'retry' | 'delete') {
  if (action === 'delete') await http.delete(`${path}/${id}`)
  else await http.post(`${path}/${id}/${action}`)
}

export async function searchKnowledge(q: string) {
  return (await http.get<ApiResponse<SearchResult>>('/knowledge/search', { params: { q }, timeout: 40_000 })).data.data
}

export async function answerKnowledge(question: string) {
  return (await http.post<ApiResponse<KnowledgeAnswer>>('/knowledge/answer', { question }, { timeout: 100_000 })).data.data
}
