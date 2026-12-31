<script setup lang="ts">
import { ElAlert, ElPagination, ElTag } from 'element-plus'
import { shallowRef } from 'vue'
import { apiError } from '../api/http'
import { listOrders, logisticsLabels, orderLabels, type OrderPage } from '../api/orders'
import { formatDate } from '../components/tickets/ticketFormat'
import { useSession } from '../stores/session'

const session = useSession()
const result = shallowRef<OrderPage>()
const loading = shallowRef(false)
const error = shallowRef('')
async function load(page = 1) {
  loading.value = true
  error.value = ''
  try {
    result.value = await listOrders(page)
  } catch (failure) {
    error.value = apiError(failure)
  } finally {
    loading.value = false
  }
}
void load()
</script>

<template>
  <section :aria-busy="loading">
    <header class="page-header"><div><h1>我的订单</h1><p>查看订单状态、物流进度和运单号码。</p></div></header>
    <ElAlert v-if="error" :title="error" type="error" :closable="false" show-icon />
    <p v-if="loading && !result" role="status">正在加载订单…</p>
    <p v-if="result?.total === 0">暂无订单。</p>
    <div v-if="result" class="orders">
      <article v-for="order in result.items" :key="order.orderNumber" class="surface order">
        <header>
          <div><p>订单 {{ order.orderNumber }}</p><h2>{{ order.item }}</h2></div>
          <ElTag size="small" :type="order.status === 'DELIVERED' ? 'success' : 'info'">{{ orderLabels[order.status] ?? order.status }}</ElTag>
        </header>
        <dl><div><dt>订单金额</dt><dd>{{ (order.amountCents / 100).toFixed(2) }} 元</dd></div>
          <div><dt>下单时间</dt><dd>{{ formatDate(order.createdAt) }}</dd></div></dl>
        <div class="shipping">
          <strong>{{ order.logisticsStatus ? logisticsLabels[order.logisticsStatus] ?? order.logisticsStatus : '暂无物流信息' }}</strong>
          <p v-if="order.logisticsDescription">{{ order.logisticsDescription }}</p>
          <p v-if="order.trackingNumber">{{ order.carrier }} · {{ order.trackingNumber }}</p>
        </div>
        <RouterLink v-if="session.user?.permissions.includes('AI_USE')" :to="{ name: 'assistant', query: { order: order.orderNumber } }">
          咨询此订单
        </RouterLink>
      </article>
    </div>
    <ElPagination v-if="result && result.total > result.size" layout="prev, pager, next" :total="result.total"
      :page-size="result.size" :current-page="result.page" @current-change="load" />
  </section>
</template>

<style scoped>
.orders { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 300px), 1fr)); gap: 14px; }
.order { display: grid; align-content: start; gap: 14px; }
header, dl { display: flex; justify-content: space-between; gap: 12px; }
h2 { margin: 4px 0 0; font-size: 18px; }
p, dl { margin: 0; }
dt, header p, .shipping p { color: var(--muted); font-size: 13px; }
dd { margin: 5px 0 0; }
.shipping { display: grid; gap: 5px; border-top: 1px solid var(--line); padding-top: 11px; }
.order a { color: var(--accent); justify-self: start; }
</style>
