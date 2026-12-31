<script setup lang="ts">
import { ElOption, ElSelect } from 'element-plus'
import { onBeforeUnmount, shallowRef, watch } from 'vue'
import { apiError } from '../../api/http'
import { listOrders, orderLabels, type Order } from '../../api/orders'

const props = withDefaults(defineProps<{ staff?: boolean; customerUserId?: number; disabled?: boolean; label?: string }>(),
  { label: '选择订单' })
const model = defineModel<string>({ required: true })
const options = shallowRef<Order[]>([])
const loading = shallowRef(false)
const error = shallowRef('')
let request: AbortController | undefined

async function load(q = '') {
  request?.abort()
  if (props.staff && !props.customerUserId) {
    options.value = []
    loading.value = false
    error.value = ''
    return
  }
  const outgoing = new AbortController()
  request = outgoing
  loading.value = true
  error.value = ''
  try {
    const result = await listOrders(1, props.staff ? props.customerUserId : undefined, q.slice(0, 80).trim(), outgoing.signal)
    if (!outgoing.signal.aborted) options.value = result.items
  } catch (failure) {
    if (!outgoing.signal.aborted) error.value = apiError(failure)
  } finally {
    if (!outgoing.signal.aborted) loading.value = false
  }
}

watch(() => props.customerUserId, () => { options.value = []; void load() }, { immediate: true })
onBeforeUnmount(() => request?.abort())
</script>

<template>
  <div class="order-picker">
    <ElSelect v-model="model" :aria-label="label" filterable remote clearable :remote-method="load"
      :loading="loading" :disabled="disabled || (staff && !customerUserId)" :value-on-clear="''"
      :placeholder="staff && !customerUserId ? '请先选择客户' : '按订单号或商品查找'"
      no-data-text="暂无可选订单" @visible-change="$event && load()">
      <ElOption v-for="order in options" :key="order.orderNumber" :value="order.orderNumber"
        :label="`${order.orderNumber} · ${order.item} · ${orderLabels[order.status] ?? order.status}`" />
    </ElSelect>
    <span v-if="error" role="alert">{{ error }}</span>
  </div>
</template>

<style scoped>
.order-picker { display: grid; gap: 4px; width: 100%; }
[role="alert"] { color: var(--el-color-danger); font-size: 12px; }
</style>
