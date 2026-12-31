import { http, type ApiResponse } from './http'
import type { ModelMode } from './knowledge'

export type Provider = 'ALIYUN' | 'DEEPSEEK' | 'VOLCENGINE' | 'OPENAI' | 'CUSTOM' | 'MOCK'
export interface ModelConfiguration {
  provider: Provider
  baseUrl?: string
  chatModel?: string
  apiKey?: string
}
export interface ModelSettings {
  current: {
    inherited: boolean
    mode: ModelMode
    provider: Provider | null
    baseUrl: string | null
    chatModel: string | null
    hasApiKey: boolean
  }
  presets: { id: Provider; name: string; baseUrl: string | null; suggestedModels: string[] }[]
}

const path = '/admin/model-settings'

export async function getModelSettings() {
  return (await http.get<ApiResponse<ModelSettings>>(path)).data.data
}

export async function saveModelSettings(input: ModelConfiguration) {
  return (await http.put<ApiResponse<ModelSettings>>(path, input)).data.data
}

export async function resetModelSettings() {
  return (await http.delete<ApiResponse<ModelSettings>>(path)).data.data
}

export async function discoverModels(input: ModelConfiguration) {
  return (await http.post<ApiResponse<string[]>>(`${path}/models`, input, { timeout: 45_000 })).data.data
}

export async function testModel(input: ModelConfiguration) {
  await http.post(`${path}/test`, input, { timeout: 75_000 })
}
