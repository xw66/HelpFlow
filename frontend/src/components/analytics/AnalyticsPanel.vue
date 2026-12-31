<script setup lang="ts">
import { ElAlert, ElButton } from 'element-plus'
import { computed, shallowRef } from 'vue'
import { fetchAnalytics, type Analytics, type AnalyticsRange } from '../../api/analytics'
import { apiError } from '../../api/http'
import { formatDuration } from '../tickets/ticketFormat'
import RankChart from './RankChart.vue'
import { useSession } from '../../stores/session'

const session = useSession()
const range = shallowRef<AnalyticsRange>('LAST_7_DAYS')
const ranges: { key: AnalyticsRange; label: string }[] = [
  { key: 'TODAY', label: '今日' }, { key: 'LAST_7_DAYS', label: '近 7 天' }, { key: 'LAST_30_DAYS', label: '近 30 天' },
]
const data = shallowRef<Analytics>()
const loading = shallowRef(false)
const error = shallowRef('')
let requestId = 0
const cards = computed(() => {
  if (!data.value) return []
  const { tickets, ai, satisfaction, firstResponseSeconds } = data.value
  const rate = ai.answers ? `${(ai.automaticResolutions * 100 / ai.answers).toFixed(1)}%` : '暂无记录'
  return [
    ['客户满意度（CSAT）', satisfaction.average === null ? '暂无评价' : `${satisfaction.average.toFixed(1)} / 5 · ${satisfaction.responses} 份`],
    ['首次响应时长（FRT）', formatDuration(firstResponseSeconds)],
    ['工单总数', tickets.total], ['今日工单', tickets.today], ['待处理', tickets.open], ['已解决', tickets.resolved],
    ['平均处理时间', formatDuration(tickets.averageResolutionSeconds)], ['超时工单', tickets.overdue],
    ['AI 辅助回答', ai.answers], ['AI 创建工单', ai.aiTickets], ['AI 自动处理率', rate], ['知识库命中', ai.knowledgeHits],
    ['AI 辅助工单', ai.advisedTickets],
  ]
})

async function load(selected = range.value) {
  const request = ++requestId
  range.value = selected
  loading.value = true
  error.value = ''
  try {
    const result = await fetchAnalytics(selected)
    if (request === requestId) data.value = result
  } catch (failure) {
    if (request === requestId) { error.value = apiError(failure); data.value = undefined }
  } finally {
    if (request === requestId) loading.value = false
  }
}
void load()
</script>

<template>
  <section class="overview" aria-labelledby="overview-heading" :aria-busy="loading">
    <header>
      <h2 id="overview-heading">运营概览</h2>
      <div class="actions">
        <div class="ranges" aria-label="统计范围">
          <button v-for="item in ranges" :key="item.key" type="button" :aria-pressed="range === item.key"
            @click="load(item.key)">{{ item.label }}</button>
        </div>
        <ElButton :loading="loading" @click="load()">刷新数据</ElButton>
      </div>
    </header>
    <ElAlert v-if="error" :title="error" type="error" show-icon :closable="false" />
    <template v-if="data">
      <dl class="cards">
        <div v-for="[label, value] in cards" :key="label" class="surface"><dt>{{ label }}</dt><dd>{{ value }}</dd></div>
      </dl>
      <p class="definition">首次响应以客服首条工单留言计时。自动处理率使用用户确认已解决、且会话未关联工单的回答数计算。</p>
      <RankChart class="trend" title="工单量趋势" :rows="data.trend" color="#28765d" line />
      <section v-if="session.user?.role === 'TENANT_ADMIN'" class="surface blind" aria-labelledby="blind-heading">
        <header>
          <div><h3 id="blind-heading">知识盲区与未解决咨询</h3><p class="definition">客户反馈未解决或回答缺少知识引用的高频问题。</p></div>
          <RouterLink v-if="session.user.permissions.includes('KNOWLEDGE_MANAGE')" :to="{ name: 'knowledge' }">去补充知识文档</RouterLink>
        </header>
        <ol v-if="data.blindSpots.length">
          <li v-for="item in data.blindSpots" :key="item.label"><span>{{ item.label }}</span><strong>{{ item.volume }} 次</strong></li>
        </ol>
        <p v-else class="definition">此时间范围内暂无记录。</p>
      </section>
      <div class="charts">
        <RankChart title="常见问题 Top 10" :rows="data.questions" color="#28765d" />
        <RankChart title="客服工作量排行" :rows="data.workload" color="#587a93" />
      </div>
    </template>
  </section>
</template>

<style scoped>
.overview { margin-top: 16px; }
header, .actions { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
header { margin-bottom: 12px; }
h2 { margin: 0; font-size: 20px; }
.cards { display: grid; margin: 0; grid-template-columns: repeat(5, minmax(0, 1fr)); gap: 10px; }
.cards .surface { padding: 14px; }
dt, .definition { color: var(--muted); font-size: 13px; }
dd { margin: 8px 0 0; font-size: 22px; font-weight: 720; }
.charts { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 13px; }
.ranges { display: flex; gap: 2px; background: #eaf0ec; border-radius: 8px; padding: 3px; }
.ranges button { padding: 5px 8px; border: 1px solid transparent; border-radius: 6px; color: var(--muted); background: transparent; cursor: pointer; }
.ranges button[aria-pressed="true"] { border-color: var(--line); background: #fff; color: var(--accent); font-weight: 650; }
.trend, .blind { margin-bottom: 13px; }
.blind h3 { margin: 0; font-size: 17px; }
.blind .definition { margin: 6px 0 0; }
.blind a { color: var(--accent); }
.blind ol { padding: 0; list-style: none; margin: 0; }
.blind li { display: flex; gap: 14px; justify-content: space-between; padding: 10px 0; border-top: 1px solid var(--line); }
.blind span { overflow-wrap: anywhere; }
.blind strong { flex-shrink: 0; color: var(--muted); }
@media (max-width: 1100px) { .cards { grid-template-columns: repeat(3, minmax(0, 1fr)); } }
@media (max-width: 760px) { .cards { grid-template-columns: repeat(2, minmax(0, 1fr)); } .charts { grid-template-columns: 1fr; } }
</style>
