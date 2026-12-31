<script setup lang="ts">
import type { ToolTrace } from '../../api/chat'

withDefaults(defineProps<{ traces: ToolTrace[]; debug?: boolean }>(), { debug: true })

const names: Record<string, string> = {
  queryOrder: '查询订单', queryLogistics: '查询物流', searchKnowledge: '检索知识',
  queryHistoryTicket: '查询历史工单', createTicket: '创建工单', assignTicket: '分配工单',
  queryRefundPolicy: '读取退款规则', notifyUser: '发送站内通知', proposeAction: '提交审批建议',
  draftTicket: '整理工单草稿', draftApproval: '整理审批草稿',
}
const statuses: Record<string, string> = {
  RUNNING: '执行中', SUCCESS: '成功', REJECTED: '业务拒绝', DENIED: '拒绝访问',
  TIMEOUT: '超时', FAILED: '失败', INVALID_ARGUMENT: '参数有误', INTERRUPTED: '已中止',
}
</script>

<template>
  <ol v-if="traces.length" class="trace" aria-label="工具执行过程">
    <li v-for="tool in traces" :key="tool.ordinal">
      <div class="tool">
        <span>{{ names[tool.tool] ?? tool.tool }}</span>
        <span :class="{ success: tool.status === 'SUCCESS', pending: tool.status === 'RUNNING' }">
          {{ statuses[tool.status] ?? (debug ? tool.status : '未完成') }}<small v-if="debug && tool.durationMs !== undefined"> · {{ tool.durationMs }} ms</small>
        </span>
      </div>
      <details v-if="debug && tool.arguments">
        <summary>脱敏参数与结果</summary>
        <pre>{{ tool.arguments }}\n{{ tool.resultSummary }}</pre>
      </details>
    </li>
  </ol>
</template>

<style scoped>
.trace { list-style: none; display: grid; gap: 6px; padding: 0; margin: 12px 0; }
li { border: 1px solid var(--line); border-radius: 8px; padding: 8px 11px; font-size: 13px; }
.tool { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.success { color: var(--accent); }
.pending { color: #886317; }
details { color: var(--muted); margin-top: 6px; }
summary { cursor: pointer; }
pre { white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
