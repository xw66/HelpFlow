import { http, type ApiResponse } from './http'

export const orderLabels: Record<string, string> = {
  PAID: '待发货', SHIPPED: '运输中', DELIVERED: '已签收', REFUNDED: '已退款', CANCELLED: '已取消',
}
export const logisticsLabels: Record<string, string> = {
  PENDING: '待承运', IN_TRANSIT: '运输中', DELIVERED: '已签收',
}

export interface Order {
  orderNumber: string
  item: string
  status: string
  amountCents: number
  createdAt: string
  carrier: string | null
  trackingNumber: string | null
  logisticsStatus: string | null
  logisticsDescription: string | null
}
export interface OrderPage { items: Order[]; total: number; page: number; size: number }

export async function listOrders(page = 1, customerUserId?: number, q = '', signal?: AbortSignal) {
  return (await http.get<ApiResponse<OrderPage>>('/orders', { params: { page, customerUserId, q }, signal })).data.data
}
