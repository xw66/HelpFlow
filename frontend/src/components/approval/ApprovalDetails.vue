<script setup lang="ts">
import { actionLabels, approvalLabels, type Approval } from '../../api/approvals'
import { formatDate } from '../tickets/ticketFormat'

defineProps<{ approval: Approval }>()
</script>

<template>
  <dl class="details">
    <div><dt>操作</dt><dd>{{ actionLabels[approval.action] }}</dd></div>
    <div><dt>状态</dt><dd>{{ approvalLabels[approval.state] }}</dd></div>
    <div><dt>订单</dt><dd>{{ approval.orderNumber }}</dd></div>
    <div><dt>金额</dt><dd>{{ (approval.amountCents / 100).toFixed(2) }} 元</dd></div>
    <div><dt>申请人</dt><dd>{{ approval.requesterName }}</dd></div>
    <div><dt>申请时间</dt><dd>{{ formatDate(approval.createdAt) }}</dd></div>
    <div class="wide"><dt>申请原因</dt><dd>{{ approval.reason }}</dd></div>
    <div v-if="approval.reviewerName"><dt>审批人</dt><dd>{{ approval.reviewerName }}</dd></div>
    <div v-if="approval.reviewedAt"><dt>审批时间</dt><dd>{{ formatDate(approval.reviewedAt) }}</dd></div>
    <div v-if="approval.opinion" class="wide"><dt>审批意见</dt><dd>{{ approval.opinion }}</dd></div>
    <div v-if="approval.executionResult" class="wide"><dt>执行结果</dt><dd>{{ approval.executionResult }}</dd></div>
  </dl>
</template>

<style scoped>
.details { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 18px; margin: 0 0 18px; }
dt { color: var(--muted); font-size: 13px; }
dd { margin: 4px 0 0; color: #172822; white-space: pre-wrap; overflow-wrap: anywhere; }
.wide { grid-column: 1 / -1; }
</style>
