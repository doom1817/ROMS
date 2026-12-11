<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import * as echarts from 'echarts'
import { ArrowRight, Search } from '@element-plus/icons-vue'
import { getStatisticsOverview, getStatisticsTrend } from '@/api/statistics'
import { getTrendHint } from '@/api/monitor'
import { usePermission } from '@/composables/usePermission'
import { useReservoirOptions } from '@/composables/useReservoirOptions'
import { formatTime } from '@/utils/format'

// 统计接口限 ADMIN/MANAGER，巡检人员展示引导页
const { canManage } = usePermission()

// full=true 携带水库阈值（汛限/正常水位/总库容），用于水位仪表与库容环
const { options: reservoirOptions, optionMap, load: loadOptions } = useReservoirOptions({ full: true })

// ---- 筛选（一行置顶，同时作用于总览与趋势）----
const query = reactive({
  reservoirId: null,
  timeRange: [],
})

function formatPickerValue(date) {
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function rangeOfHours(hours) {
  const end = new Date()
  const start = new Date(end.getTime() - hours * 3600 * 1000)
  return [start, end]
}

function applyPreset(hours) {
  query.timeRange = rangeOfHours(hours).map(formatPickerValue)
  loadAll()
}

const presets = [
  { label: '近24小时', hours: 24 },
  { label: '近7天', hours: 24 * 7 },
  { label: '近30天', hours: 24 * 30 },
]

// ---- 总览（计数与设备状态，风险优先展示）----
const overview = ref(null)
const overviewLoading = ref(false)

const hasPendingRisk = computed(
  () => (overview.value?.unprocessedWarningCount ?? 0) > 0 || (overview.value?.unprocessedHazardCount ?? 0) > 0,
)

const equipmentItems = computed(() => [
  { label: '正常', count: overview.value?.equipmentStatusSummary?.正常 ?? 0, icon: 'CircleCheckFilled', color: 'var(--el-color-success)' },
  { label: '故障', count: overview.value?.equipmentStatusSummary?.故障 ?? 0, icon: 'CircleCloseFilled', color: 'var(--el-color-danger)' },
  { label: '维修中', count: overview.value?.equipmentStatusSummary?.维修中 ?? 0, icon: 'Tools', color: 'var(--el-color-warning)' },
  { label: '停用', count: overview.value?.equipmentStatusSummary?.停用 ?? 0, icon: 'VideoPause', color: 'var(--el-color-info)' },
])

const monitorRangeText = computed(() => {
  if (!overview.value) return ''
  if (!overview.value.monitorStartTime && !overview.value.monitorEndTime) return '全部时段'
  return `${formatTime(overview.value.monitorStartTime)} ~ ${formatTime(overview.value.monitorEndTime)}`
})

// ---- 趋势点（同时驱动水位仪表 / 雨量迷你柱 / 库容环 / 实时测项抽屉）----
const trendPoints = ref([])
const trendLoading = ref(false)
const trendEmpty = ref(false)

// 水位趋势提示（通道二）：只依赖所选水库，不随时间范围筛选变化
const trendHint = ref(null)
const trendHintLoading = ref(false)

const selectedReservoir = computed(() => (query.reservoirId ? optionMap.value[query.reservoirId] : null))

const sortedPoints = computed(() =>
  [...trendPoints.value].sort((a, b) => new Date(a.time).getTime() - new Date(b.time).getTime()),
)

const latestPoint = computed(() => {
  const pts = sortedPoints.value
  return pts.length ? pts[pts.length - 1] : null
})

// 24 小时前最接近的测点，用于计算水位变化（缺测则回退到首个测点）
const waterLevel24hAgo = computed(() => {
  const pts = sortedPoints.value
  if (!pts.length) return null
  const latest = latestPoint.value
  const target = new Date(latest.time).getTime() - 24 * 3600 * 1000
  let chosen = pts[0]
  for (const p of pts) {
    if (new Date(p.time).getTime() <= target) chosen = p
    else break
  }
  return chosen?.waterLevel ?? null
})

const currentWaterLevel = computed(() => latestPoint.value?.waterLevel ?? null)
const rainfallCurrent = computed(() => latestPoint.value?.rainfall ?? null)
const storageCurrent = computed(() => latestPoint.value?.storageCapacity ?? null)

const floodLimit = computed(() => selectedReservoir.value?.warningWaterLevel ?? null)
const normalLevel = computed(() => selectedReservoir.value?.normalWaterLevel ?? null)
const designedCapacity = computed(() => selectedReservoir.value?.designedCapacity ?? null)

const distanceToLimit = computed(() => {
  if (currentWaterLevel.value == null || floodLimit.value == null) return null
  return Number((floodLimit.value - currentWaterLevel.value).toFixed(2))
})

const waterLevelChange = computed(() => {
  if (currentWaterLevel.value == null || waterLevel24hAgo.value == null) return null
  return Number((currentWaterLevel.value - waterLevel24hAgo.value).toFixed(2))
})

const storageRatio = computed(() => {
  if (!storageCurrent.value || !designedCapacity) return null
  if (!designedCapacity.value) return null
  return Math.min(1, storageCurrent.value / designedCapacity.value)
})

const pendingAttention = computed(
  () => (overview.value?.unprocessedWarningCount ?? 0) + (overview.value?.unprocessedHazardCount ?? 0),
)

const isOnline = computed(() => sortedPoints.value.length > 0)

const trendReservoirName = computed(
  () => optionMap.value[query.reservoirId]?.reservoirName || '',
)

const trendMessage = computed(() => {
  if (!query.reservoirId) return '请先选择水库以查看监测趋势'
  return trendEmpty.value ? '所选时间范围内暂无监测数据' : ''
})

// 外推段几何：由速率反推外推终点时刻，供趋势图叠加虚线与外推时段带
const forecastSegment = computed(() => {
  const hint = trendHint.value
  if (!hint?.estimable || !hint.windowEnd || hint.currentWaterLevel == null) return null
  const rise = hint.forecastWaterLevel - hint.currentWaterLevel
  const hours = hint.slope > 0 ? rise / hint.slope : null
  if (!hours || hours <= 0 || hours > 48) return null
  const endTime = new Date(hint.windowEnd).getTime() + hours * 3600 * 1000
  if (!Number.isFinite(endTime)) return null
  return {
    from: [hint.windowEnd, hint.currentWaterLevel],
    to: [formatPickerValue(new Date(endTime)), hint.forecastWaterLevel],
  }
})

// 实时测项：从所选水库真实遥测通道派生（水位 / 雨量 / 库容）
const channels = computed(() => [
  {
    key: 'waterLevel',
    name: '水位',
    unit: 'm',
    icon: 'Histogram',
    value: currentWaterLevel.value,
    color: 'var(--app-chart-water)',
  },
  {
    key: 'rainfall',
    name: '雨量',
    unit: 'mm',
    icon: 'Lightning',
    value: rainfallCurrent.value,
    color: 'var(--app-chart-rain)',
  },
  {
    key: 'storageCapacity',
    name: '库容',
    unit: '万m³',
    icon: 'Coin',
    value: storageCurrent.value,
    color: 'var(--app-chart-storage)',
  },
])

const drawerVisible = ref(false)
const drawerChannel = ref(null)
let lastTrigger = null

function openChannel(channel, event) {
  lastTrigger = event?.currentTarget || null
  drawerChannel.value = channel
  drawerVisible.value = true
}

function onDrawerClosed() {
  if (lastTrigger && typeof lastTrigger.focus === 'function') {
    lastTrigger.focus()
  }
  lastTrigger = null
}

// 抽屉内近 12 条遥测（真实趋势点，倒序）
const drawerRecent = computed(() => {
  if (!drawerChannel.value) return []
  const key = drawerChannel.value.key
  return [...sortedPoints.value].slice(-12).reverse()
    .filter((p) => p[key] != null)
    .map((p) => ({ time: p.time, value: p[key] }))
})

// 雨量 24h 迷你柱（支撑纹理，约 12% 透明度）
const rainfallSpark = computed(() => sortedPoints.value.slice(-24).map((p) => p.rainfall ?? 0))
const rainfallSparkMax = computed(() => Math.max(1, ...rainfallSpark.value))

// ---- KPI 与趋势联动 ----
const activeMetric = ref(null)
const focusText = computed(() => {
  const map = {
    water: '水位序列',
    rain: '雨量序列',
    storage: '库容序列',
    attention: '汛限阈值与超限区',
  }
  return activeMetric.value ? `当前聚焦：${map[activeMetric.value]}` : '未聚焦，显示全部序列'
})

function activateMetric(key, event) {
  activeMetric.value = activeMetric.value === key ? null : key
  spawnRipple(event)
}

// KPI 点击水波：pointer 实际坐标；键盘激活从中心起
function spawnRipple(event) {
  const el = event?.currentTarget
  if (!el || !el.classList.contains('kpi-tile')) return
  const rect = el.getBoundingClientRect()
  const x = event.clientX != null ? event.clientX - rect.left : rect.width / 2
  const y = event.clientY != null ? event.clientY - rect.top : rect.height / 2
  const ripple = document.createElement('span')
  ripple.className = 'kpi-ripple'
  ripple.style.left = `${x}px`
  ripple.style.top = `${y}px`
  el.appendChild(ripple)
  ripple.addEventListener('animationend', () => ripple.remove())
}

// ---- ECharts：水位仪表 + 趋势小倍数 ----
const gaugeEl = ref()
const chartEl = ref()
let gaugeChart = null
let chart = null
let resizeObserver = null

const PANELS = [
  { key: 'waterLevel', name: '水位', token: '--app-chart-water', fallback: '#1e6bff', kind: 'line' },
  { key: 'rainfall', name: '雨量', token: '--app-chart-rain', fallback: '#b86714', kind: 'bar' },
  { key: 'storageCapacity', name: '库容', token: '--app-chart-storage', fallback: '#087d80', kind: 'line' },
]

function cssToken(name, fallback) {
  const value = getComputedStyle(document.documentElement).getPropertyValue(name)
  return value.trim() || fallback
}

function renderGauge() {
  if (!gaugeEl.value) return
  if (!gaugeChart) {
    gaugeChart = echarts.init(gaugeEl.value)
  }
  const cobalt = cssToken('--app-chart-water', '#1e6bff')
  const blueTint = 'rgba(8,125,128,0.32)'
  const amber = cssToken('--app-chart-rain', '#b86714')
  const red = cssToken('--app-chart-flood', '#c43b42')
  const axisColor = cssToken('--app-chart-axis', '#637675')

  const value = currentWaterLevel.value ?? 0
  const limit = floodLimit.value
  const normal = normalLevel.value
  const maxScale = Math.max(
    limit ? limit * 1.25 : 0,
    normal ? normal * 1.12 : 0,
    value * 1.1,
    10,
  )
  const max = Math.ceil(maxScale / 5) * 5 || 10

  const stops = []
  if (normal) stops.push([Math.min(normal / max, 1), blueTint])
  if (limit) stops.push([Math.min(limit / max, 1), amber])
  stops.push([1, `rgba(${hexToRgb(red)}, 0.35)`])

  gaugeChart.setOption(
    {
      animation: !window.matchMedia('(prefers-reduced-motion: reduce)').matches,
      animationDuration: 600,
      series: [
        {
          type: 'gauge',
          min: 0,
          max,
          startAngle: 210,
          endAngle: -30,
          radius: '94%',
          center: ['50%', '56%'],
          progress: { show: true, width: 10, roundCap: true, itemStyle: { color: cobalt } },
          pointer: { width: 4, length: '62%', itemStyle: { color: cobalt } },
          anchor: { show: true, size: 10, itemStyle: { color: cobalt } },
          axisLine: { lineStyle: { width: 10, color: stops } },
          axisTick: { distance: -14, length: 4, lineStyle: { color: 'rgba(255,255,255,0.7)', width: 1 } },
          splitLine: { distance: -14, length: 11, lineStyle: { color: 'rgba(255,255,255,0.85)', width: 1.5 } },
          axisLabel: { distance: 14, color: axisColor, fontSize: 10 },
          detail: {
            valueAnimation: true,
            formatter: (v) => (currentWaterLevel.value == null ? '—' : `${v.toFixed(2)}`),
            color: cssToken('--el-text-color-primary', '#173133'),
            fontSize: 24,
            fontWeight: 680,
            offsetCenter: [0, '40%'],
          },
          title: { show: false },
          data: [{ value }],
        },
      ],
    },
    { notMerge: true },
  )
}

function hexToRgb(hex) {
  const m = hex.replace('#', '')
  if (m.length !== 6) return '196,59,66'
  const n = parseInt(m, 16)
  return `${(n >> 16) & 255}, ${(n >> 8) & 255}, ${n & 255}`
}

function renderChart(points) {
  if (!chartEl.value) return
  if (!chart) {
    chart = echarts.init(chartEl.value)
  }
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const waterColor = cssToken('--app-chart-water', '#1e6bff')
  const rainColor = cssToken('--app-chart-rain', '#b86714')
  const storageColor = cssToken('--app-chart-storage', '#087d80')
  const floodColor = cssToken('--app-chart-flood', '#c43b42')
  const gridColor = cssToken('--app-chart-grid', '#dce6e3')
  const axisColor = cssToken('--app-chart-axis', '#637675')
  const axisLineColor = cssToken('--app-chart-axis-line', '#bec9c6')

  const grids = []
  const xAxes = []
  const yAxes = []
  const series = []
  PANELS.forEach((panel, i) => {
    const color = panel.key === 'rainfall' ? rainColor : panel.key === 'storageCapacity' ? storageColor : waterColor
    grids.push({ left: 78, right: 24, top: 28 + i * 132, height: 100 })
    xAxes.push({
      type: 'time',
      gridIndex: i,
      axisLabel: { show: i === PANELS.length - 1, color: axisColor, hideOverlap: true },
      axisLine: { show: i === PANELS.length - 1, lineStyle: { color: axisLineColor } },
      axisTick: { show: false },
      splitLine: { show: false },
    })
    yAxes.push({
      type: 'value',
      gridIndex: i,
      name: `${panel.name}`,
      nameTextStyle: { color: axisColor, align: 'left', padding: [0, 0, 0, -60] },
      axisLabel: { color: axisColor },
      axisLine: { show: false },
      axisTick: { show: false },
      splitLine: { lineStyle: { color: gridColor, width: 1 } },
    })

    const seriesItem = {
      name: panel.name,
      type: panel.kind,
      xAxisIndex: i,
      yAxisIndex: i,
      connectNulls: false,
      data: points.map((p) => [p.time, p[panel.key] === undefined ? null : p[panel.key]]),
      lineStyle: { width: 2, color },
      itemStyle: { color },
      showSymbol: false,
      symbol: 'circle',
      symbolSize: 8,
      emphasis: { focus: 'series' },
      barWidth: '54%',
    }

    // 水位序列：虚线汛限 markLine + 浅红超限 markArea（Attention 聚焦时加深）
    if (panel.key === 'waterLevel' && floodLimit.value != null) {
      seriesItem.markLine = {
        silent: true,
        symbol: 'none',
        lineStyle: { color: floodColor, type: 'dashed', width: 1.5 },
        label: {
          formatter: `汛限 ${floodLimit.value} m`,
          color: floodColor,
          fontSize: 11,
          position: 'insideEndTop',
        },
        data: [{ yAxis: floodLimit.value }],
      }
      seriesItem.markArea = {
        silent: true,
        itemStyle: { color: `rgba(196,59,66,${activeMetric.value === 'attention' ? 0.14 : 0.05})` },
        data: [[{ yAxis: floodLimit.value }, { yAxis: 'max' }]],
      }
      // 外推时段带：浅青竖带标出按趋势预测的临近窗口，警戒判定仍以红色 markArea 表达
      if (forecastSegment.value) {
        seriesItem.markArea.data.push([
          { xAxis: forecastSegment.value.from[0], itemStyle: { color: 'rgba(8, 125, 128, 0.08)' } },
          { xAxis: forecastSegment.value.to[0] },
        ])
      }
    }
    series.push(seriesItem)
  })

  // 外推段虚线：从最新观测值延伸到预测水位，endLabel 注明「外推」，避免被误读为实测
  if (forecastSegment.value) {
    series.push({
      name: '趋势外推',
      type: 'line',
      xAxisIndex: 0,
      yAxisIndex: 0,
      data: [forecastSegment.value.from, forecastSegment.value.to],
      lineStyle: { width: 2, color: waterColor, type: 'dashed', opacity: 0.8 },
      itemStyle: { color: waterColor },
      showSymbol: false,
      endLabel: { show: true, formatter: '外推', color: axisColor, fontSize: 10, distance: 6 },
      z: 3,
    })
  }

  chart.setOption(
    {
      animation: !reduce,
      animationDuration: 640,
      animationDurationUpdate: 320,
      animationEasing: 'cubicOut',
      animationEasingUpdate: 'cubicOut',
      axisPointer: { link: [{ xAxisIndex: 'all' }] },
      tooltip: {
        trigger: 'axis',
        axisPointer: { type: 'line', lineStyle: { color: axisLineColor } },
        backgroundColor: cssToken('--app-chart-tooltip-bg', '#ffffff'),
        borderColor: cssToken('--el-border-color', '#dce6e3'),
        borderWidth: 1,
        padding: [8, 12],
        extraCssText: 'border-radius: var(--app-radius-md); box-shadow: var(--app-shadow-raised);',
        textStyle: { color: cssToken('--el-text-color-primary', '#172421'), fontSize: 13 },
        formatter(params) {
          const rows = (Array.isArray(params) ? params : [params])
            .map((item) => {
              const value = item.value?.[1] == null ? '—' : item.value[1]
              const key = `<span style="${keyStyle}background:${item.color}"></span>`
              return `${key}<b style="margin-right:6px">${value}</b><span style="color:var(--el-text-color-secondary)">${item.seriesName}</span>`
            })
            .join('<br/>')
          const time = formatTime(params[0]?.value?.[0]) || ''
          return `<div style="color:var(--el-text-color-secondary);margin-bottom:4px">${time}</div>${rows}`
        },
      },
      grid: grids,
      xAxis: xAxes,
      yAxis: yAxes,
      series,
    },
    { notMerge: true },
  )
}

const keyStyle =
  'display:inline-block;width:12px;height:2px;vertical-align:middle;margin-right:6px;'

// 联动：点击 KPI 高亮对应序列；Attention 聚焦加深超限区。
// 先 renderChart（notMerge 会重置强调态），再 dispatch 高亮，否则高亮会被覆盖。
watch(activeMetric, () => {
  if (!chart) return
  if (trendPoints.value.length) {
    renderChart(trendPoints.value)
  }
  chart.dispatchAction({ type: 'downplay', seriesName: '水位' })
  chart.dispatchAction({ type: 'downplay', seriesName: '雨量' })
  chart.dispatchAction({ type: 'downplay', seriesName: '库容' })
  const map = { water: '水位', rain: '雨量', storage: '库容' }
  if (activeMetric.value && map[activeMetric.value]) {
    chart.dispatchAction({ type: 'highlight', seriesName: map[activeMetric.value] })
  }
})

// 水库或阈值变化时重绘仪表
watch([currentWaterLevel, floodLimit, normalLevel, query], () => {
  if (canManage.value && query.reservoirId) renderGauge()
})

// ---- 数据加载 ----
async function loadOverview() {
  overviewLoading.value = true
  try {
    const [startTime, endTime] = query.timeRange || []
    overview.value = await getStatisticsOverview({ startTime, endTime })
  } finally {
    overviewLoading.value = false
  }
}

async function loadTrend() {
  if (!query.reservoirId) {
    trendPoints.value = []
    trendEmpty.value = false
    trendHint.value = null
    return
  }
  trendLoading.value = true
  try {
    const [startTime, endTime] = query.timeRange || []
    const result = await getStatisticsTrend({ reservoirId: query.reservoirId, startTime, endTime })
    trendPoints.value = result.points || []
    trendEmpty.value = trendPoints.value.length === 0
  } finally {
    trendLoading.value = false
  }
  await loadTrendHint()
  // 水库下拉切换只触发 loadTrend，这里补齐图与仪表重绘，保持与查询按钮一致
  if (canManage.value) {
    await nextTick()
    if (trendPoints.value.length) renderChart(trendPoints.value)
    renderGauge()
  }
}

async function loadTrendHint() {
  if (!query.reservoirId) {
    trendHint.value = null
    return
  }
  trendHintLoading.value = true
  try {
    trendHint.value = await getTrendHint(query.reservoirId)
  } catch {
    // 请求失败时清空提示，界面回退到「暂不可估计」，不显示旧水库的结果
    trendHint.value = null
  } finally {
    trendHintLoading.value = false
  }
}

async function loadAll() {
  await Promise.all([loadOverview(), loadTrend()])
}

function resizeCharts() {
  gaugeChart?.resize()
  chart?.resize()
}

onMounted(async () => {
  if (!canManage.value) return
  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver((entries) => {
      const rect = entries[0]?.contentRect
      if (rect && rect.width > 0 && rect.height > 0) resizeCharts()
    })
    if (gaugeEl.value) resizeObserver.observe(gaugeEl.value)
    if (chartEl.value) resizeObserver.observe(chartEl.value)
  } else {
    window.addEventListener('resize', resizeCharts)
  }
  await loadOptions()
  query.reservoirId = reservoirOptions.value[0]?.id ?? null
  query.timeRange = rangeOfHours(24 * 7).map(formatPickerValue)
  await loadAll()
})

onBeforeUnmount(() => {
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  } else {
    window.removeEventListener('resize', resizeCharts)
  }
  gaugeChart?.dispose()
  gaugeChart = null
  chart?.dispose()
  chart = null
})
</script>

<template>
  <div v-if="!canManage" class="page">
    <el-card shadow="never">
      <el-result icon="info" title="统计看板面向管理人员开放">
        <template #sub-title>
          巡检人员可使用以下功能，如需查看统计请联系管理员
        </template>
        <template #extra>
          <el-button type="primary" @click="$router.push('/inspection')">登记巡检</el-button>
          <el-button @click="$router.push('/hazard')">上报隐患</el-button>
          <el-button @click="$router.push('/warning')">查看预警</el-button>
        </template>
      </el-result>
    </el-card>
  </div>

  <div v-else class="page">
    <!-- 范围条：水库与时间范围构成单一水平工作带 -->
    <el-card shadow="never" class="filter-card">
      <el-form class="page-filters" inline @submit.prevent="loadAll">
        <el-form-item label="水库">
          <el-select
            v-model="query.reservoirId"
            placeholder="选择趋势水库"
            filterable
            class="filter-select"
            @change="loadTrend"
          >
            <el-option
              v-for="item in reservoirOptions"
              :key="item.id"
              :label="item.reservoirName"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="时间范围">
          <div class="preset-group">
            <el-button v-for="p in presets" :key="p.hours" size="small" @click="applyPreset(p.hours)">
              {{ p.label }}
            </el-button>
          </div>
          <el-date-picker
            v-model="query.timeRange"
            type="datetimerange"
            start-placeholder="开始时间"
            end-placeholder="结束时间"
            value-format="YYYY-MM-DD HH:mm:ss"
            class="filter-range"
          />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="Search" @click="loadAll">查询</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <!-- 风险摘要：仅在确有未处理事项时出现，无风险不留空的红色区域 -->
    <el-alert v-if="hasPendingRisk" type="error" :closable="false" show-icon class="risk-band">
      <template #title>
        <div class="risk-band-inner">
          <span>
            待处置：
            <template v-if="overview.unprocessedWarningCount > 0">
              <b>{{ overview.unprocessedWarningCount }}</b> 条未处理预警
            </template>
            <template v-if="overview.unprocessedWarningCount > 0 && overview.unprocessedHazardCount > 0">、</template>
            <template v-if="overview.unprocessedHazardCount > 0">
              <b>{{ overview.unprocessedHazardCount }}</b> 条未处理隐患
            </template>
          </span>
          <span class="risk-actions">
            <el-button
              v-if="overview.unprocessedWarningCount > 0"
              link
              type="danger"
              @click="$router.push('/warning')"
            >
              去处理预警
            </el-button>
            <el-button
              v-if="overview.unprocessedHazardCount > 0"
              link
              type="danger"
              @click="$router.push('/hazard')"
            >
              去处理隐患
            </el-button>
          </span>
        </div>
      </template>
    </el-alert>

    <!-- KPI 区：一个主导水位仪表 + 三个紧凑指标（DESIGN.md §6） -->
    <div v-if="overviewLoading && !overview" class="kpi-row">
      <el-card v-for="n in 4" :key="n" shadow="never" class="kpi-tile">
        <el-skeleton animated :rows="3" />
      </el-card>
    </div>

    <div v-else class="kpi-row">
      <!-- 01 水位仪表：刻度、当前段、数值、距汛限、24h 变化、在线状态 -->
      <el-card shadow="never" class="kpi-tile kpi-gauge" :class="{ 'kpi-active': activeMetric === 'water' }"
        role="button" tabindex="0" :aria-pressed="activeMetric === 'water'"
        :aria-label="`水位指标，当前 ${currentWaterLevel ?? '—'} 米`"
        @click="activateMetric('water', $event)"
        @keydown.enter.prevent="activateMetric('water', $event)"
        @keydown.space.prevent="activateMetric('water', $event)">
        <div class="kpi-head">
          <span class="kpi-index" aria-hidden="true">01</span>
          <span class="kpi-label">实时水位</span>
        </div>
        <div ref="gaugeEl" class="kpi-gauge-canvas" />
        <div class="kpi-gauge-foot">
          <span class="kpi-gauge-value cell-numeric">
            {{ currentWaterLevel != null ? currentWaterLevel.toFixed(2) : '—' }}<i class="kpi-unit">m</i>
          </span>
          <span class="kpi-status" :class="isOnline ? 'is-online' : 'is-offline'">
            <i class="kpi-status-dot" />{{ isOnline ? '在线' : '离线' }}
          </span>
        </div>
        <div class="kpi-gauge-meta">
          <span v-if="distanceToLimit != null">
            距汛限 <b class="cell-numeric">{{ distanceToLimit }}</b> m
          </span>
          <span v-if="waterLevelChange != null" :class="waterLevelChange > 0 ? 'up' : waterLevelChange < 0 ? 'down' : ''">
            24h <b class="cell-numeric">{{ waterLevelChange > 0 ? '+' : '' }}{{ waterLevelChange }}</b> m
          </span>
        </div>
      </el-card>

      <!-- 02 / 03 / 04 紧凑指标 -->
      <div class="metric-grid">
        <!-- 02 雨量：右下低透明度 24h 迷你柱 -->
        <el-card shadow="never" class="kpi-tile metric-tile" :class="{ 'kpi-active': activeMetric === 'rain' }"
          role="button" tabindex="0" :aria-pressed="activeMetric === 'rain'" aria-label="雨量指标"
          @click="activateMetric('rain', $event)"
          @keydown.enter.prevent="activateMetric('rain', $event)"
          @keydown.space.prevent="activateMetric('rain', $event)">
          <div class="kpi-head">
            <span class="kpi-index" aria-hidden="true">02</span>
            <span class="kpi-label">雨量</span>
          </div>
          <div class="metric-value cell-numeric">
            {{ rainfallCurrent != null ? rainfallCurrent.toFixed(1) : '—' }}<i class="kpi-unit">mm</i>
          </div>
          <div class="metric-sub">近一测点累计</div>
          <svg class="metric-spark" :viewBox="`0 0 ${rainfallSpark.length * 4} 36`" preserveAspectRatio="none" aria-hidden="true">
            <rect
              v-for="(v, i) in rainfallSpark"
              :key="i"
              :x="i * 4 + 1"
              :y="36 - (v / rainfallSparkMax) * 34"
              width="2"
              :height="(v / rainfallSparkMax) * 34"
            />
          </svg>
        </el-card>

        <!-- 03 库容：32px SVG 环 -->
        <el-card shadow="never" class="kpi-tile metric-tile" :class="{ 'kpi-active': activeMetric === 'storage' }"
          role="button" tabindex="0" :aria-pressed="activeMetric === 'storage'" aria-label="库容指标"
          @click="activateMetric('storage', $event)"
          @keydown.enter.prevent="activateMetric('storage', $event)"
          @keydown.space.prevent="activateMetric('storage', $event)">
          <div class="kpi-head">
            <span class="kpi-index" aria-hidden="true">03</span>
            <span class="kpi-label">库容</span>
          </div>
          <div class="storage-row">
            <svg class="storage-ring" viewBox="0 0 36 36" aria-hidden="true">
              <circle class="storage-ring-track" cx="18" cy="18" r="14" />
              <circle
                class="storage-ring-arc"
                cx="18"
                cy="18"
                r="14"
                :stroke-dasharray="`${storageRatio != null ? storageRatio * 87.96 : 0} 87.96`"
                transform="rotate(-90 18 18)"
              />
            </svg>
            <div class="storage-read">
              <b class="cell-numeric">{{ storageCurrent != null ? storageCurrent.toFixed(0) : '—' }}</b>
              <i class="kpi-unit">万m³</i>
              <small v-if="storageRatio != null">占比 {{ Math.round(storageRatio * 100) }}%</small>
            </div>
          </div>
          <div class="metric-sub">总库容 {{ designedCapacity != null ? designedCapacity : '—' }} 万m³</div>
        </el-card>

        <!-- 04 待关注：pending>0 时琥珀内描边 -->
        <el-card shadow="never" class="kpi-tile metric-tile" :class="{ 'kpi-active': activeMetric === 'attention', 'metric-attention': pendingAttention > 0 }"
          role="button" tabindex="0" :aria-pressed="activeMetric === 'attention'" aria-label="待关注指标"
          @click="activateMetric('attention', $event)"
          @keydown.enter.prevent="activateMetric('attention', $event)"
          @keydown.space.prevent="activateMetric('attention', $event)">
          <div class="kpi-head">
            <span class="kpi-index" aria-hidden="true">04</span>
            <span class="kpi-label">待关注</span>
          </div>
          <div class="metric-value cell-numeric">{{ pendingAttention }}</div>
          <div class="metric-sub">
            未处理预警 {{ overview?.unprocessedWarningCount ?? 0 }} · 隐患 {{ overview?.unprocessedHazardCount ?? 0 }}
          </div>
        </el-card>
      </div>
    </div>

    <!-- 趋势图 + KPI 联动焦点行 -->
    <el-card shadow="never" v-loading="trendLoading">
      <template #header>
        <div class="trend-heading">
          <span class="trend-kicker">LIVE SIGNAL</span>
          <span>监测趋势</span>
          <span v-if="trendReservoirName" class="trend-reservoir">{{ trendReservoirName }}</span>
        </div>
      </template>
      <!-- 水位趋势提示（通道二）：与监测页同一视觉语言；不可估计时显示原因文本 -->
      <div v-if="query.reservoirId" v-loading="trendHintLoading" class="trend-strip">
        <span class="trend-label"><i aria-hidden="true" />水位趋势</span>
        <template v-if="trendHint && trendHint.estimable">
          <span class="trend-item"><small>变化速率</small><b class="cell-numeric">+{{ trendHint.slope }}</b><em>m/h</em></span>
          <span class="trend-item"><small>外推水位</small><b class="cell-numeric">{{ trendHint.forecastWaterLevel }}</b><em>m</em></span>
          <span class="trend-item"><small>提前量</small><b class="cell-numeric">{{ trendHint.leadHours }}</b><em>h</em></span>
          <span class="trend-item"><small>拟合优度</small><b class="cell-numeric">{{ trendHint.rSquared }}</b></span>
          <span class="trend-item"><small>估计区间</small><b class="cell-numeric">{{ trendHint.intervalLower }} ~ {{ trendHint.intervalUpper }}</b><em>m</em></span>
          <span class="trend-tag">{{ trendHint.strategy === 'QUADRATIC' ? '二次拟合' : '线性退化' }}</span>
        </template>
        <span v-else class="trend-reason">{{ trendHint?.reasonText || '暂不可估计' }}</span>
      </div>
      <p class="chart-focus-line" aria-live="polite">{{ focusText }}</p>
      <el-empty v-if="trendMessage" :description="trendMessage" :image-size="80" />
      <div v-show="!trendMessage" ref="chartEl" class="trend-chart" />
    </el-card>

    <!-- 实时测项：紧凑列表，点击打开右抽屉查看当前读数与近次遥测 -->
    <el-card shadow="never">
      <template #header>
        <span class="trend-kicker">TELEMETRY CHANNELS</span>
        <span class="panel-title">实时测项</span>
      </template>
      <div v-if="!query.reservoirId" class="channels-empty">选择水库后展示实时测项</div>
      <ul v-else class="channel-list">
        <li
          v-for="ch in channels"
          :key="ch.key"
          class="channel-row"
          role="button"
          tabindex="0"
          @click="openChannel(ch, $event)"
          @keydown.enter.prevent="openChannel(ch, $event)"
        >
          <el-icon class="channel-icon" :style="{ color: ch.color }"><component :is="ch.icon" /></el-icon>
          <span class="channel-name">{{ ch.name }}</span>
          <span class="channel-value cell-numeric">
            {{ ch.value != null ? ch.value : '—' }}<i class="kpi-unit">{{ ch.unit }}</i>
          </span>
          <el-icon class="channel-go"><ArrowRight /></el-icon>
        </li>
      </ul>
    </el-card>

    <!-- 测项抽屉：当前读数 + 近次遥测 -->
    <el-drawer
      v-model="drawerVisible"
      :title="drawerChannel ? drawerChannel.name + ' 实时读数' : '实时读数'"
      direction="rtl"
      size="360px"
      @closed="onDrawerClosed"
    >
      <div v-if="drawerChannel" class="drawer-body">
        <div class="drawer-current">
          <span class="drawer-current-value cell-numeric">
            {{ drawerChannel.value != null ? drawerChannel.value : '—' }}<i class="kpi-unit">{{ drawerChannel.unit }}</i>
          </span>
          <span class="kpi-status" :class="isOnline ? 'is-online' : 'is-offline'">
            <i class="kpi-status-dot" />{{ isOnline ? '在线' : '离线' }}
          </span>
        </div>
        <div class="drawer-sub">最近 {{ drawerRecent.length }} 条遥测</div>
        <ul class="drawer-list">
          <li v-for="(row, i) in drawerRecent" :key="i" class="drawer-item">
            <span class="cell-numeric">{{ row.value }}</span>
            <span class="drawer-time">{{ formatTime(row.time) }}</span>
          </li>
          <li v-if="!drawerRecent.length" class="drawer-empty">暂无遥测数据</li>
        </ul>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
/* 单行筛选卡片，不需要字段间的纵向留白 */
.filter-card :deep(.el-form-item) {
  margin-bottom: 0;
}

.filter-card {
  position: relative;
  overflow: hidden;
  background:
    linear-gradient(105deg, rgba(234, 246, 245, 0.9), rgba(250, 252, 249, 0.78) 44%, rgba(231, 246, 245, 0.72));
}

.preset-group {
  display: inline-flex;
  gap: var(--app-space-2);
  margin-right: var(--app-space-3);
}

/* 风险摘要：图标 + 文字 + 动作，不靠红色单独表达风险 */
.risk-band {
  align-items: center;
}

.risk-band :deep(.el-alert__content) {
  width: 100%;
}

.risk-band-inner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2) var(--app-space-4);
}

.risk-actions {
  display: inline-flex;
  gap: var(--app-space-3);
}

/* KPI 区：主导仪表 + 三指标 */
.kpi-row {
  display: grid;
  grid-template-columns: minmax(320px, 1.05fr) 2fr;
  gap: var(--app-space-4);
}

.metric-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--app-space-4);
  min-width: 0;
}

.kpi-tile {
  position: relative;
  overflow: hidden;
  min-height: 168px;
  transition:
    transform var(--app-duration) var(--app-ease),
    box-shadow var(--app-duration) var(--app-ease),
    border-color var(--app-duration) var(--app-ease);
  cursor: pointer;
}

/* 浮标响应：上浮 2px + 江水青细边界 + 向下柔影 */
.kpi-tile:hover {
  transform: translateY(-2px);
  border-color: rgba(8, 125, 128, 0.4);
  box-shadow: 0 10px 24px rgba(23, 49, 51, 0.1);
}

.kpi-tile:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}

.kpi-tile.kpi-active {
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 2px rgba(30, 107, 255, 0.16);
}

/* 点击水波：有界径向，不阻挡输入、不变卡片尺寸 */
.kpi-ripple {
  position: absolute;
  width: 12px;
  height: 12px;
  margin: -6px 0 0 -6px;
  border-radius: 50%;
  background: rgba(30, 107, 255, 0.28);
  transform: scale(1);
  animation: kpi-ripple 220ms ease-out forwards;
  pointer-events: none;
}

@keyframes kpi-ripple {
  to {
    transform: scale(26);
    opacity: 0;
  }
}

@media (prefers-reduced-motion: reduce) {
  .kpi-ripple {
    animation: none;
    opacity: 0;
  }
  .kpi-tile:hover {
    transform: none;
  }
}

.kpi-head {
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
}

.kpi-index {
  color: var(--el-color-primary);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 1.5px;
}

.kpi-label {
  font-size: var(--app-font-label);
  font-weight: 500;
  color: var(--el-text-color-secondary);
}

/* 水位仪表 */
.kpi-gauge :deep(.el-card__body) {
  display: flex;
  flex-direction: column;
}

.kpi-gauge-canvas {
  width: 100%;
  height: 200px;
  margin: var(--app-space-2) 0 0;
}

.kpi-gauge-foot {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--app-space-2);
}

.kpi-gauge-value {
  font-size: var(--app-font-kpi);
  font-weight: 680;
  line-height: 1.1;
  color: var(--el-text-color-primary);
}

.kpi-unit {
  font-style: normal;
  font-size: 11px;
  color: var(--el-text-color-secondary);
  margin-left: 4px;
}

.kpi-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: var(--app-font-caption);
  color: var(--el-text-color-secondary);
}

.kpi-status-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--app-green-600);
  box-shadow: 0 0 7px rgba(46, 125, 91, 0.6);
}

.kpi-status.is-offline .kpi-status-dot {
  background: var(--el-text-color-placeholder);
  box-shadow: none;
}

.kpi-gauge-meta {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-2) var(--app-space-4);
  margin-top: var(--app-space-2);
  font-size: var(--app-font-caption);
  color: var(--el-text-color-secondary);
}

.kpi-gauge-meta b {
  color: var(--el-text-color-primary);
}

.kpi-gauge-meta .up { color: var(--el-color-danger); }
.kpi-gauge-meta .down { color: var(--el-color-success); }

/* 紧凑指标 */
.metric-tile {
  display: flex;
  flex-direction: column;
}

.metric-value {
  margin-top: var(--app-space-2);
  font-size: var(--app-font-kpi);
  font-weight: 680;
  line-height: 1.1;
  color: var(--el-text-color-primary);
}

.metric-sub {
  margin-top: var(--app-space-1);
  font-size: var(--app-font-caption);
  color: var(--el-text-color-placeholder);
}

/* 雨量迷你柱：低透明度支撑纹理，不替代数值 */
.metric-spark {
  position: absolute;
  right: var(--app-space-4);
  bottom: var(--app-space-3);
  width: 40%;
  height: 36px;
  opacity: 0.12;
}

.metric-spark rect {
  fill: var(--app-chart-rain);
}

/* 库容环 */
.storage-row {
  display: flex;
  align-items: center;
  gap: var(--app-space-3);
  margin-top: var(--app-space-2);
}

.storage-ring {
  width: 32px;
  height: 32px;
  flex: 0 0 32px;
}

.storage-ring-track {
  fill: none;
  stroke: var(--el-border-color-lighter);
  stroke-width: 4;
}

.storage-ring-arc {
  fill: none;
  stroke: var(--app-chart-storage);
  stroke-width: 4;
  stroke-linecap: round;
  transition: stroke-dasharray var(--app-duration) var(--app-ease);
}

.storage-read {
  display: grid;
  line-height: 1.2;
}

.storage-read b {
  font-size: var(--app-font-title);
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.storage-read small {
  margin-top: 2px;
  font-size: var(--app-font-caption);
  color: var(--el-text-color-secondary);
}

/* 待关注：pending>0 时琥珀内描边，不用粗实线警告框 */
.metric-attention {
  box-shadow: inset 0 0 0 1px rgba(184, 103, 20, 0.4), 0 0 14px rgba(184, 103, 20, 0.12);
}

.metric-attention.kpi-active {
  box-shadow: inset 0 0 0 1px rgba(184, 103, 20, 0.5), 0 0 0 2px rgba(184, 103, 20, 0.2);
}

/* 趋势图焦点行 */
.chart-focus-line {
  margin: 0 0 var(--app-space-3);
  font-size: var(--app-font-caption);
  color: var(--el-text-color-secondary);
}

.trend-heading {
  display: flex;
  align-items: baseline;
  gap: var(--app-space-2);
}

.trend-kicker {
  color: var(--app-blue-700);
  font-size: 9px;
  font-weight: 700;
  letter-spacing: 1.2px;
}

.panel-title {
  font-size: var(--app-font-title);
  font-weight: 600;
}

.trend-reservoir {
  margin-left: auto;
  font-size: var(--app-font-label);
  color: var(--el-text-color-secondary);
}

.trend-chart {
  width: 100%;
  height: 420px;
}

/* 水位趋势提示条：与监测页同一语言，琥珀警示面 + 明确原因文本，不显示 0 */
.trend-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-3) var(--app-space-4);
  margin: 0 0 var(--app-space-3);
  padding: var(--app-space-3) var(--app-space-4);
  border: 1px solid rgba(8, 125, 128, 0.18);
  border-radius: var(--app-radius-lg);
  background: linear-gradient(108deg, rgba(255, 248, 232, 0.85), rgba(255, 255, 255, 0.65));
  font-size: var(--app-font-label);
}

.trend-label {
  display: inline-flex;
  align-items: center;
  gap: var(--app-space-2);
  font-weight: 600;
  white-space: nowrap;
}

.trend-label i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--el-color-warning);
}

.trend-item {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  white-space: nowrap;
}

.trend-item small {
  color: var(--el-text-color-secondary);
}

.trend-item b {
  font-size: var(--app-font-value);
  font-weight: 600;
}

.trend-item em {
  color: var(--el-text-color-secondary);
  font-style: normal;
}

.trend-tag {
  margin-left: auto;
  padding: 2px 8px;
  border-radius: var(--app-radius-sm);
  background: rgba(8, 125, 128, 0.1);
  color: var(--el-color-primary);
}

.trend-reason {
  color: var(--el-text-color-secondary);
}

/* 实时测项 */
.channels-empty {
  padding: var(--app-space-4);
  color: var(--el-text-color-placeholder);
  font-size: var(--app-font-label);
}

.channel-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.channel-row {
  display: flex;
  align-items: center;
  gap: var(--app-space-3);
  padding: var(--app-space-3) var(--app-space-2);
  border-radius: var(--app-radius-md);
  border-bottom: 1px solid var(--el-border-color-lighter);
  cursor: pointer;
  transition: background-color var(--app-duration) var(--app-ease);
}

.channel-row:last-child {
  border-bottom: 0;
}

.channel-row:hover {
  background: linear-gradient(90deg, rgba(8, 125, 128, 0.08) 0%, rgba(30, 107, 255, 0.02) 100%);
}

.channel-row:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}

.channel-icon {
  font-size: 18px;
}

.channel-name {
  font-size: var(--app-font-label);
  color: var(--el-text-color-regular);
}

.channel-value {
  margin-left: auto;
  font-size: var(--app-font-title);
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.channel-go {
  color: var(--el-text-color-placeholder);
}

.drawer-body {
  padding: var(--app-space-2);
}

.drawer-current {
  display: flex;
  align-items: baseline;
  gap: var(--app-space-3);
}

.drawer-current-value {
  font-size: 29px;
  font-weight: 680;
  color: var(--el-text-color-primary);
}

.drawer-sub {
  margin: var(--app-space-4) 0 var(--app-space-2);
  font-size: var(--app-font-caption);
  color: var(--el-text-color-secondary);
}

.drawer-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.drawer-item {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: var(--app-space-2) 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
  font-size: var(--app-font-title);
  color: var(--el-text-color-primary);
}

.drawer-time {
  font-size: var(--app-font-caption);
  color: var(--el-text-color-placeholder);
}

.drawer-empty {
  padding: var(--app-space-3) 0;
  color: var(--el-text-color-placeholder);
  font-size: var(--app-font-label);
}

/* 紧凑屏：仪表与指标转为单列序列 */
@media (max-width: 992px) {
  .kpi-row {
    grid-template-columns: minmax(0, 1fr);
  }

  .metric-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 768px) {
  .metric-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .trend-chart {
    height: 360px;
  }
}
</style>
