<script setup lang="ts">
import { ElAlert, ElBadge, ElButton, ElDrawer, ElTag } from 'element-plus'
import { computed, onMounted, onUnmounted, shallowRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiError } from '../api/http'
import { roleLabels, type Permission } from '../api/identity'
import { useModelStatus } from '../stores/modelStatus'
import BrandMark from '../components/identity/BrandMark.vue'
import NoticeInbox from '../components/tickets/NoticeInbox.vue'
import { fetchUnreadCount } from '../api/tickets'
import { useSession } from '../stores/session'

const session = useSession()
const router = useRouter()
const route = useRoute()
const signingOut = shallowRef(false)
const error = shallowRef('')
const modelStatus = useModelStatus()
const noticesOpen = shallowRef(false)
const unread = shallowRef<number>()
const unreadUnavailable = shallowRef(false)
const canSeeNotices = computed(() => session.user?.permissions.includes('TICKET_USE'))
let unreadRequest = 0
let poll: ReturnType<typeof setInterval> | undefined
const links: { name: string; label: string; permission?: Permission; customerOnly?: boolean; adminOnly?: boolean }[] = [
  { name: 'workspace', label: '工作台' },
  { name: 'orders', label: '我的订单', permission: 'TICKET_USE', customerOnly: true },
  { name: 'help', label: '帮助中心', customerOnly: true },
  { name: 'assistant', label: '智能助手', permission: 'AI_USE' },
  { name: 'tickets', label: '工单管理', permission: 'TICKET_USE' },
  { name: 'knowledge', label: '知识库', permission: 'KNOWLEDGE_MANAGE' },
  { name: 'approvals', label: '审批中心', permission: 'APPROVAL_REVIEW' },
  { name: 'analytics', label: '运营分析', permission: 'ANALYTICS_VIEW' },
  { name: 'users', label: '用户与角色', permission: 'USER_MANAGE' },
  { name: 'model-settings', label: '模型设置', permission: 'USER_MANAGE', adminOnly: true },
]
const visibleLinks = computed(() => links.filter((link) => {
  const user = session.user
  if (!user || (link.customerOnly && user.role !== 'CUSTOMER')) return false
  if (link.adminOnly && user.role !== 'TENANT_ADMIN') return false
  if (link.name === 'help') return user.permissions.includes('AI_USE') || user.permissions.includes('TICKET_USE')
  return !link.permission || user.permissions.includes(link.permission)
}))

if (session.user?.permissions.includes('AI_USE')) {
  void modelStatus.load()
} else modelStatus.set()

async function refreshUnread() {
  if (!canSeeNotices.value || document.hidden) return
  const request = ++unreadRequest
  try {
    const count = await fetchUnreadCount()
    if (request === unreadRequest) {
      unread.value = count
      unreadUnavailable.value = false
    }
  } catch {
    if (request === unreadRequest) unreadUnavailable.value = true
  }
}

onMounted(() => {
  void refreshUnread()
  document.addEventListener('visibilitychange', refreshUnread)
  poll = setInterval(() => void refreshUnread(), 30_000)
})
onUnmounted(() => {
  clearInterval(poll)
  document.removeEventListener('visibilitychange', refreshUnread)
  unreadRequest++
})

async function logout() {
  signingOut.value = true
  error.value = ''
  try {
    if (await session.logout()) await router.replace({ name: 'login' })
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    signingOut.value = false
  }
}
</script>

<template>
  <div v-if="session.user" class="shell">
    <aside class="sidebar">
      <RouterLink :to="{ name: 'workspace' }" class="mark"><BrandMark /></RouterLink>
      <p class="tenant">{{ session.user.tenantName }}</p>
      <nav aria-label="主导航">
        <RouterLink v-for="link in visibleLinks" :key="link.name" :to="{ name: link.name }">
          {{ link.label }}
        </RouterLink>
      </nav>
    </aside>
    <section class="workspace">
      <header class="topbar">
        <div class="location">
          <span>{{ route.meta.title }}</span>
          <ElTag v-if="modelStatus.mode === 'MOCK'" size="small" type="warning" effect="plain">MOCK 演示</ElTag>
          <ElTag v-if="modelStatus.unavailable" size="small" type="info" effect="plain">模型状态不可用</ElTag>
        </div>
        <div class="account">
          <ElBadge v-if="canSeeNotices" :value="unread ?? 0" :max="99" :hidden="!unread || unreadUnavailable">
            <ElButton size="small" :aria-label="unread !== undefined && !unreadUnavailable ? `站内通知，${unread} 条未读` : '站内通知'"
              @click="noticesOpen = true; refreshUnread()">通知</ElButton>
          </ElBadge>
          <span>{{ session.user.displayName }} <small>{{ roleLabels[session.user.role] }}</small></span>
          <ElButton size="small" :loading="signingOut" @click="logout">退出登录</ElButton>
        </div>
      </header>
      <ElDrawer v-model="noticesOpen" title="站内通知" size="min(430px, 100vw)" destroy-on-close>
        <NoticeInbox @read="refreshUnread" @navigate="noticesOpen = false" />
      </ElDrawer>
      <main class="main">
        <ElAlert v-if="error" :title="error" type="error" show-icon :closable="false" class="shell-error" />
        <RouterView />
      </main>
    </section>
  </div>
</template>

<style scoped>
.shell { display: grid; min-height: 100dvh; grid-template-columns: 222px minmax(0, 1fr); }
.sidebar { background: #152c28; color: #e6eee8; padding: 22px 15px; }
.mark { display: inline-block; margin-left: 10px; text-decoration: none; }
.tenant { margin: 29px 10px 13px; color: #b1c7bc; font-size: 13px; overflow-wrap: anywhere; }
nav { display: grid; gap: 5px; }
nav a { border-radius: 7px; text-decoration: none; padding: 10px; color: #dae8df; font-size: 14px; }
nav a:hover, nav a.router-link-exact-active { background: #315144; color: #fff; }
.topbar {
  display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 12px;
  min-height: 64px; background: #fff; border-bottom: 1px solid var(--line); padding: 12px clamp(16px, 3vw, 38px);
}
.location { display: flex; align-items: center; gap: 10px; color: var(--muted); font-size: 14px; }
.account { display: flex; align-items: center; gap: 12px; font-size: 14px; }
.account small { margin-inline-start: 6px; color: var(--muted); }
.main { max-width: 1530px; padding: clamp(16px, 3vw, 38px); margin: 0 auto; }
.shell-error { margin-bottom: 16px; }
@media (max-width: 680px) {
  .shell { grid-template-columns: 1fr; grid-template-rows: auto 1fr; }
  .sidebar { padding: 12px 16px; display: flex; gap: 10px 20px; align-items: center; flex-wrap: wrap; }
  .mark { margin-left: 0; }
  .tenant { margin: 0; }
  nav { display: flex; flex-wrap: wrap; }
  nav a { padding: 7px 9px; }
}
</style>
