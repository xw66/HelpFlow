<script setup lang="ts">
import { computed, shallowRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { apiError } from '../api/http'
import type { Login } from '../api/identity'
import BrandMark from '../components/identity/BrandMark.vue'
import LoginForm from '../components/identity/LoginForm.vue'
import { useSession } from '../stores/session'

const route = useRoute()
const router = useRouter()
const session = useSession()
const loading = shallowRef(false)
const error = shallowRef(route.query.error ? '工作台连接失败，请重新登录。' : '')
const tenant = computed(() => {
  const value = route.query.tenant
  return typeof value === 'string' && /^[a-z0-9-]{1,40}$/.test(value) ? value : ''
})
const demoTenants: Record<string, string> = { alpha: '星澜零售', beta: '北辰软件' }
const redirect = computed(() => {
  const value = route.query.redirect
  return typeof value === 'string' && value.startsWith('/') && !value.startsWith('//') && !value.includes('\\')
    ? value : undefined
})

async function login(credentials: Login) {
  loading.value = true
  error.value = ''
  try {
    await session.login(credentials)
    await router.replace(redirect.value ?? { name: 'workspace' })
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="login">
    <section class="intro" aria-labelledby="product-title">
      <BrandMark />
      <div class="intro-copy">
        <h1 id="product-title">企业智能工单<br />协同平台</h1>
        <p>将客户咨询、知识检索与人工处理集中到同一个工作台。</p>
      </div>
      <div class="lines" aria-hidden="true"><i></i><i></i><i></i></div>
    </section>
    <section class="access" aria-labelledby="login-title">
      <div class="access-content">
        <h2 id="login-title">登录 HelpFlow</h2>
        <p>使用企业分配的账号访问工作台。</p>
        <div v-if="tenant" class="enterprise">
          <strong>{{ demoTenants[tenant] ?? tenant }}</strong>
          <RouterLink :to="{ name: 'login', query: { redirect } }">输入其他企业</RouterLink>
        </div>
        <LoginForm :key="tenant" :tenant="tenant" :loading="loading" :error="error" @submit="login" />
        <nav class="demo" aria-label="演示企业">
          <span>体验演示</span>
          <RouterLink v-for="(name, code) in demoTenants" :key="code" :to="{ name: 'login', query: { tenant: code, redirect } }"
            :aria-current="tenant === code ? 'page' : undefined">{{ name }}</RouterLink>
        </nav>
      </div>
    </section>
  </main>
</template>

<style scoped>
.login { display: grid; grid-template-columns: minmax(330px, 0.95fr) 1.05fr; min-height: 100dvh; }
.intro {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  padding: clamp(25px, 5vw, 78px);
  background: #152c28;
  color: #f3f6f4;
}
.intro-copy { margin: auto 0; padding: 40px 0 65px; }
.intro h1 { margin: 0; font-size: clamp(42px, 5.1vw, 76px); line-height: 1.18; letter-spacing: -.055em; }
.intro p { color: #bbcec5; font-size: 16px; line-height: 1.75; max-width: 27ch; margin: 24px 0 0; }
.lines { position: absolute; z-index: -1; inset: auto -30% -39% 22%; aspect-ratio: 1; }
.lines i { position: absolute; inset: 15%; border: 1px solid #456b5c; border-radius: 24%; transform: rotate(-35deg); }
.lines i:nth-child(2) { inset: 9%; border-color: #34574c; }
.lines i:nth-child(3) { inset: 3%; border-color: #29483e; }
.access { display: grid; align-content: center; justify-items: center; padding: 34px 24px; background: #fff; }
.access-content { width: min(100%, 370px); }
.access h2 { font-size: 32px; line-height: 1.25; margin: 0; letter-spacing: -.04em; }
.access p { margin: 10px 0 31px; color: var(--muted); }
.enterprise, .demo { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; font-size: 13px; }
.enterprise { justify-content: space-between; background: #edf6f0; border: 1px solid var(--line); border-radius: 8px; padding: 11px; margin-bottom: 16px; }
.demo { margin-top: 19px; color: var(--muted); }
.enterprise a, .demo a { color: var(--accent); }
.demo [aria-current] { font-weight: 700; }
@media (max-width: 760px) {
  .login { grid-template-columns: 1fr; grid-template-rows: auto 1fr; }
  .intro-copy { padding: 36px 0 8px; }
  .intro h1 { font-size: 36px; }
  .intro h1 br { display: none; }
  .intro p { margin-top: 14px; max-width: none; }
  .access { align-content: start; padding-top: 36px; }
}
</style>
