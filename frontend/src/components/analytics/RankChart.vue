<script setup lang="ts">
import { BarChart, LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { init, use, type EChartsType } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { onBeforeUnmount, shallowRef, watch } from 'vue'
import type { Rank } from '../../api/analytics'

use([BarChart, LineChart, GridComponent, TooltipComponent, CanvasRenderer])
const props = defineProps<{ rows: Rank[]; title: string; color: string; line?: boolean }>()
const container = shallowRef<HTMLElement>()
let chart: EChartsType | undefined
let resize: ResizeObserver | undefined

function dispose() {
  resize?.disconnect()
  chart?.dispose()
  resize = undefined
  chart = undefined
}

watch([container, () => props.rows], ([element, rows]) => {
  if (!element) { dispose(); return }
  if (!chart) {
    chart = init(element)
    resize = new ResizeObserver(() => chart?.resize())
    resize.observe(element)
  }
  if (props.line) {
    chart.setOption({
      animation: false,
      grid: { left: 40, right: 22, top: 20, bottom: 34 },
      tooltip: { trigger: 'axis', renderMode: 'richText' },
      xAxis: { type: 'category', data: rows.map((row) => row.label), axisLabel: { hideOverlap: true } },
      yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: '#e6ece8' } } },
      series: [{ name: '新增工单', type: 'line', data: rows.map((row) => row.volume), itemStyle: { color: props.color },
        areaStyle: { color: '#e6f2eb' }, symbolSize: 5 }],
    })
    return
  }
  chart.setOption({
    animation: false,
    grid: { left: 118, right: 25, top: 15, bottom: 28 },
    tooltip: { trigger: 'axis', renderMode: 'richText' },
    yAxis: { type: 'category', inverse: true, data: rows.map((row) => row.label),
      axisLabel: { width: 105, overflow: 'truncate' }, axisTick: { show: false } },
    xAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: '#e6ece8' } } },
    series: [{ type: 'bar', data: rows.map((row) => row.volume), barMaxWidth: 20,
      itemStyle: { color: props.color, borderRadius: [0, 4, 4, 0] } }],
  })
})
onBeforeUnmount(dispose)
</script>

<template>
  <section class="surface" :aria-label="title">
    <h3>{{ title }}</h3>
    <div v-if="rows.length" ref="container" class="chart" role="img" :aria-label="title" />
    <p v-else>暂无业务记录。</p>
  </section>
</template>

<style scoped>
h3 { margin: 0; font-size: 17px; }
.chart { height: 290px; }
p { color: var(--muted); }
</style>
