<script setup lang="ts">
import { ElButton, ElInput } from 'element-plus'
import { computed, shallowRef } from 'vue'
import type { TurnInput } from '../../api/chat'
import OrderPicker from '../orders/OrderPicker.vue'

const props = defineProps<{ busy: boolean; human: boolean; showOrders: boolean; staff: boolean; customerUserId?: number }>()
const emit = defineEmits<{ submit: [request: TurnInput] }>()
const question = shallowRef('')
const order = defineModel<string>('order', { required: true })
const prefix = computed(() => order.value ? `订单 ${order.value}：` : '')
const maxLength = computed(() => 1000 - prefix.value.length)
const excess = computed(() => question.value.length - maxLength.value)

function send() {
  if (!question.value.trim() || props.busy || excess.value > 0) return
  emit('submit', { question: prefix.value + question.value.trim() })
}

function reset() {
  question.value = ''
}
defineExpose({ reset })
</script>

<template>
  <form class="composer" @submit.prevent="send">
    <label v-if="showOrders" class="composer-order">关联订单（选填）
      <OrderPicker v-model="order" :staff="staff" :customer-user-id="customerUserId" :disabled="busy" />
    </label>
    <ElInput v-model="question" aria-label="咨询内容" aria-describedby="question-length" type="textarea" :rows="3"
      :aria-invalid="excess > 0" :maxlength="1000" :disabled="busy" placeholder="描述你的问题" @keydown.ctrl.enter.prevent="send" />
    <div class="toolbar">
      <span>{{ human ? '当前由人工客服服务中，助手仅提供查询，沟通请前往工单留言。' : '创建工单和提交审批前会请你确认。' }}</span>
      <span id="question-length" :class="{ excess: excess > 0 }" aria-live="polite">{{ question.length }} / {{ maxLength }}
        <template v-if="excess > 0"> · 超出 {{ excess }} 字，请缩短内容或取消关联订单。</template>
      </span>
      <ElButton type="primary" native-type="submit" :loading="busy" :disabled="!question.trim() || excess > 0">发送</ElButton>
    </div>
  </form>
</template>

<style scoped>
.composer { display: grid; gap: 8px; }
.composer-order { display: grid; gap: 4px; width: min(100%, 400px); font-size: 13px; }
.toolbar { display: flex; justify-content: space-between; flex-wrap: wrap; gap: 8px; align-items: center; }
.toolbar span { color: var(--muted); font-size: 13px; }
.toolbar .excess { color: var(--el-color-danger); }
.toolbar > .el-button { margin-left: auto; }
</style>
