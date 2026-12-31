import type { Pinia } from 'pinia'
import { createRouter, createWebHistory } from 'vue-router'
import type { Permission } from '../api/identity'
import { apiError, setSessionExpiredHandler } from '../api/http'
import { useSession } from '../stores/session'

declare module 'vue-router' {
  interface RouteMeta {
    permission?: Permission
    customerOnly?: boolean
    adminOnly?: boolean
    customerHelp?: boolean
    title?: string
  }
}

export function createHelpFlowRouter(pinia: Pinia) {
  const router = createRouter({
    history: createWebHistory(),
    routes: [
      { path: '/login', name: 'login', component: () => import('../views/LoginView.vue') },
      {
        path: '/',
        component: () => import('../layouts/WorkspaceLayout.vue'),
        children: [
          { path: '', name: 'workspace', component: () => import('../views/WorkspaceView.vue'), meta: { title: '工作台' } },
          { path: 'orders', name: 'orders', component: () => import('../views/OrdersView.vue'),
            meta: { title: '我的订单', permission: 'TICKET_USE', customerOnly: true } },
          { path: 'help', name: 'help', component: () => import('../views/HelpCenterView.vue'),
            meta: { title: '帮助中心', customerOnly: true, customerHelp: true } },
          { path: 'help/:id(\\d+)', name: 'help-document', component: () => import('../views/HelpCenterView.vue'),
            meta: { title: '帮助文档', customerOnly: true, customerHelp: true } },
          {
            path: 'tickets',
            name: 'tickets',
            component: () => import('../views/TicketsView.vue'),
            meta: { title: '工单管理', permission: 'TICKET_USE' },
          },
          {
            path: 'tickets/:id(\\d+)',
            name: 'ticket-detail',
            component: () => import('../views/TicketDetailView.vue'),
            meta: { title: '工单详情', permission: 'TICKET_USE' },
          },
          {
            path: 'knowledge',
            name: 'knowledge',
            component: () => import('../views/KnowledgeView.vue'),
            meta: { title: '知识库', permission: 'KNOWLEDGE_MANAGE' },
          },
          {
            path: 'approvals',
            name: 'approvals',
            component: () => import('../views/ApprovalsView.vue'),
            meta: { title: '审批中心', permission: 'APPROVAL_REVIEW' },
          },
          { path: 'assistant', name: 'assistant', component: () => import('../views/AssistantView.vue'),
            meta: { title: '智能助手', permission: 'AI_USE' } },
          { path: 'analytics', name: 'analytics', component: () => import('../views/AnalyticsView.vue'),
            meta: { title: '运营分析', permission: 'ANALYTICS_VIEW' } },
          {
            path: 'users',
            name: 'users',
            component: () => import('../views/UsersView.vue'),
            meta: { title: '用户与角色', permission: 'USER_MANAGE' },
          },
          { path: 'model-settings', name: 'model-settings', component: () => import('../views/ModelSettingsView.vue'),
            meta: { title: '模型设置', permission: 'USER_MANAGE', adminOnly: true } },
        ],
      },
      { path: '/:pathMatch(.*)*', redirect: { name: 'workspace' } },
    ],
  })
  const session = useSession(pinia)
  setSessionExpiredHandler(() => {
    const current = router.currentRoute.value
    const wasLoggedIn = Boolean(session.user)
    session.forget()
    if (wasLoggedIn && current.name !== 'login') {
      void router.replace({ name: 'login', query: { redirect: current.fullPath } })
    }
  })
  router.beforeEach(async (to) => {
    if (to.name === 'login') return session.user ? { name: 'workspace' } : true
    try {
      await session.restore()
    } catch (error) {
      return { name: 'login', query: { error: apiError(error) } }
    }
    if (!session.user) return { name: 'login', query: { redirect: to.fullPath } }
    if (to.meta.customerOnly && session.user.role !== 'CUSTOMER') return { name: 'workspace' }
    if (to.meta.adminOnly && session.user.role !== 'TENANT_ADMIN') return { name: 'workspace' }
    if (to.meta.customerHelp && !session.user.permissions.some((permission) => permission === 'AI_USE' || permission === 'TICKET_USE')) {
      return { name: 'workspace' }
    }
    if (to.meta.permission && !session.user.permissions.includes(to.meta.permission)) {
      return { name: 'workspace' }
    }
  })
  return router
}
