import { http, type ApiResponse } from './http'

export const roleLabels = {
  TENANT_ADMIN: '企业管理员',
  AGENT: '客服人员',
  CUSTOMER: '客户',
} as const

export const permissionLabels = {
  USER_MANAGE: '管理用户和角色',
  TICKET_USE: '使用工单',
  TICKET_OPERATE: '处理工单',
  KNOWLEDGE_MANAGE: '管理知识库',
  APPROVAL_REVIEW: '审批业务操作',
  ANALYTICS_VIEW: '查看运营统计',
  AI_USE: '使用智能助手',
} as const

export type Role = keyof typeof roleLabels
export type Permission = keyof typeof permissionLabels

export interface User {
  id: number
  username: string
  displayName: string
  role: Role
  active: boolean
}

export interface SessionUser extends Omit<User, 'active'> {
  tenantCode: string
  tenantName: string
  permissions: Permission[]
}

export interface Login {
  tenantCode: string
  username: string
  password: string
}

export interface LoginResult {
  token: string
  user: SessionUser
}

export interface UserPage {
  items: User[]
  total: number
  page: number
  size: number
}

export interface RoleGrant {
  code: Role
  permissions: Permission[]
  availablePermissions: Permission[]
}

export interface UserInput {
  username: string
  displayName: string
  role: Role
  active: boolean
  password: string
}

export async function fetchUsers(page: number, size: number) {
  const response = await http.get<ApiResponse<UserPage>>('/admin/users', { params: { page, size } })
  return response.data.data
}

export async function saveUser(id: number | undefined, input: UserInput) {
  if (id === undefined) {
    const { username, displayName, role, password } = input
    await http.post('/admin/users', { username, displayName, role, password })
    return
  }
  const { displayName, role, active, password } = input
  await http.put(`/admin/users/${id}`, { displayName, role, active, password: password || undefined })
}

export async function fetchRoles() {
  const response = await http.get<ApiResponse<RoleGrant[]>>('/admin/roles')
  return response.data.data
}

export async function saveRole(role: Role, permissions: Permission[]) {
  const response = await http.put<ApiResponse<RoleGrant>>(`/admin/roles/${role}`, { permissions })
  return response.data.data
}
