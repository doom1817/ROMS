<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as echarts from 'echarts'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  CircleClose,
  Collection,
  Download,
  Plus,
  Refresh,
  ScaleToOriginal,
  Upload,
  WarningFilled,
} from '@element-plus/icons-vue'
import {
  createMonitorData,
  deleteMonitorData,
  downloadMonitorTemplate,
  exportMonitorData,
  getMonitorStatistics,
  getTrendHint,
  importMonitorData,
  listMonitorData,
  updateMonitorData,
  voidMonitorData,
} from '@/api/monitor'
import { getStatisticsTrend } from '@/api/statistics'
import { listWarnings } from '@/api/warning'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useWorkspaceStore } from '@/stores/workspace'
import {
  CHART_COLORS,
  baseAxisStyle,
  baseTooltipStyle,
  bindChartResize,
  buildWaterThresholdLines,
} from '@/utils/chartTheme'
import { TREND_RISK_LEVEL_TAG, TREND_RISK_LEVEL_TEXT } from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'
import TemporalRail from '@/components/TemporalRail.vue'
import ObjectInspector from '@/components/ObjectInspector.vue'

const route = useRoute()
const router = useRouter()
const workspace = useWorkspaceStore()
const { canManage } = usePermission()

// ---- 本地视图预设与双库对比 ----
const compareMode = ref(false)
const compareIds = ref([null, null])
const compareLoading = ref([false, false])
const comparePoints = ref([[], []])
const compareChartEls = [null, null]
const compareCharts = [null, null]
const unbindCompare = [() => {}, () => {}]

function setCompareChartEl(idx, el) {
  compareChartEls[idx] = el || null
  if (!el && compareCharts[idx]) {
    unbindCompare[idx]()
    unbindCompare[idx] = () => {}
    compareCharts[idx].dispose()
    compareCharts[idx] = null
  }
}

function compareSummary(idx) {
  const reservoir = workspace.reservoirMap[compareIds.value[idx]]
  const pts = comparePoints.value[idx] || []
  const validWater = pts.filter((p) => p.waterLevel != null)
  const latest = validWater.length ? validWater[validWater.length - 1] : null
  const warn = reservoir?.warningWaterLevel ?? null
  const margin =
    latest?.waterLevel != null && warn != null
      ? Number((Number(warn) - Number(latest.waterLevel)).toFixed(2))
      : null
  return {
    count: pts.length,
    latestLevel: latest?.waterLevel ?? null,
    latestTime: latest?.time || null,
    warningLevel: warn,
    guaranteeLevel: reservoir?.guaranteeWaterLevel ?? null,
    margin,
  }
}

const visibleTracks = ref({
  water: true,
  rainfall: true,
  warning: true,
  inspection: false,
  hazard: false,
  maintenance: false,
})

// ---- 统计与趋势数据 ----
const statistics = ref(null)
const statisticsLoading = ref(false)
const trendHint = ref(null)
const trendHintLoading = ref(false)
const activeWarnings = ref([])
const chartPoints = ref([])
const chartLoading = ref(false)
const chartNotice = ref('')
const chartTruncated = ref(false)
const chartTotalCount = ref(0)
const compareTruncated = ref([false, false])
const compareTotalCount = ref([0, 0])

// ---- 3 面板对齐 ECharts 实例 ----
const chartEl = ref(null)
let chart = null
let unbindChartResize = () => {}

// ---- 右侧 Object Inspector ----
const inspectorOpen = ref(false)
const inspectorState = ref({
  title: '',
  subtitle: '',
  badge: '',
  badgeTone: 'teal',
  kind: '', // 'monitor' | 'warning' | 'inspection' | 'hazard' | 'maintenance'
  data: null,
})

// ---- 分页原始台账（与全局 workspace.reservoirId / timeRange 同步）----
const {
  loading,
  error,
  records,
  total,
  pagination,
  isFiltered,
  load,
  handlePageChange,
  handleSizeChange,
} = usePagedList((params) => {
  const [startTime, endTime] = workspace.timeRange || []
  return listMonitorData({
    ...params,
    reservoirId: workspace.reservoirId || undefined,
    startTime,
    endTime,
  })
}, {})

const selectedReservoir = computed(() => workspace.currentReservoir)

const trendRiskTone = computed(() => {
  const tag = TREND_RISK_LEVEL_TAG[trendHint.value?.riskLevel]
  if (tag === 'danger') return 'danger'
  if (tag === 'warning') return 'attention'
  return 'info'
})

function formatPickerValue(date) {
  const pad = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

const forecastSegment = computed(() => {
  const hint = trendHint.value
  if (!hint?.estimable || !hint.windowEnd || hint.currentWaterLevel == null || hint.forecastWaterLevel == null) {
    return null
  }
  const startMs = new Date(String(hint.windowEnd).replace(' ', 'T')).getTime()
  if (!Number.isFinite(startMs)) return null
  const endMs = startMs + 6 * 3600 * 1000
  return {
    fromTime: formatTime(hint.windowEnd),
    toTime: formatPickerValue(new Date(endMs)),
    fromLevel: Number(hint.currentWaterLevel),
    toLevel: Number(hint.forecastWaterLevel),
    lower: hint.intervalLower != null ? Number(hint.intervalLower) : null,
    upper: hint.intervalUpper != null ? Number(hint.intervalUpper) : null,
  }
})

// ---- 加载单库趋势点（ADMIN/MANAGER 走 /statistics/trend，INSPECTOR 走 /monitor-data 避免 403）----
async function loadChartPoints() {
  chartNotice.value = ''
  chartTruncated.value = false
  chartTotalCount.value = 0
  if (!workspace.reservoirId) {
    chartPoints.value = []
    if (chart) {
      unbindChartResize()
      unbindChartResize = () => {}
      chart.dispose()
      chart = null
    }
    return
  }
  chartLoading.value = true
  try {
    const [rawStart, rawEnd] = workspace.timeRange || []
    if (canManage.value) {
      // 全时段时直接省略 startTime/endTime，由后端返回最新最多 1000 条并携带 truncated/totalCount
      const res = await getStatisticsTrend({
        reservoirId: workspace.reservoirId,
        startTime: rawStart || undefined,
        endTime: rawEnd || undefined,
      })
      chartPoints.value = (res?.points || []).map((p) => ({
        time: p.time,
        waterLevel: p.waterLevel,
        rainfall: p.rainfall,
        storageCapacity: p.storageCapacity,
      }))
      chartTruncated.value = Boolean(res?.truncated)
      chartTotalCount.value = res?.totalCount ?? chartPoints.value.length
    } else {
      const res = await listMonitorData({
        current: 1,
        size: 100,
        reservoirId: workspace.reservoirId,
        startTime: rawStart || undefined,
        endTime: rawEnd || undefined,
      })
      const recs = res?.records || []
      chartPoints.value = [...recs]
        .sort((a, b) => new Date(String(a.monitorTime).replace(' ', 'T')).getTime() - new Date(String(b.monitorTime).replace(' ', 'T')).getTime())
        .map((p) => ({
          id: p.id,
          time: formatTime(p.monitorTime),
          waterLevel: p.waterLevel,
          rainfall: p.rainfall,
          storageCapacity: p.storageCapacity,
          raw: p,
        }))
      chartTotalCount.value = res?.total ?? chartPoints.value.length
      chartTruncated.value = chartTotalCount.value > chartPoints.value.length
    }
  } catch (e) {
    chartPoints.value = []
    const msg = e?.message || ''
    if (msg.includes('1000') || msg.includes('过多')) {
      chartNotice.value = '所选时段内监测点超过 1000 条上限，请在顶部将时间窗缩小至「7天」或「24h」后查看曲线。'
    } else {
      chartNotice.value = msg || '加载水文趋势曲线失败'
    }
  } finally {
    chartLoading.value = false
  }
  await nextTick()
  renderMultiPanelChart()
}

async function loadStatisticsAndTrend() {
  if (!workspace.reservoirId) {
    statistics.value = null
    trendHint.value = null
    activeWarnings.value = []
    return
  }
  statisticsLoading.value = true
  trendHintLoading.value = true
  const [statRes, hintRes, warnRes] = await Promise.allSettled([
    getMonitorStatistics(workspace.reservoirId),
    getTrendHint(workspace.reservoirId),
    listWarnings({ current: 1, size: 10, reservoirId: workspace.reservoirId, processStatus: '未处理' }),
  ])
  statistics.value = statRes.status === 'fulfilled' ? statRes.value : null
  trendHint.value = hintRes.status === 'fulfilled' ? hintRes.value : null
  activeWarnings.value = warnRes.status === 'fulfilled' ? warnRes.value?.records || [] : []
  statisticsLoading.value = false
  trendHintLoading.value = false
  await nextTick()
  if (chartPoints.value.length) renderMultiPanelChart()
}

function renderMultiPanelChart() {
  if (!chartEl.value || !workspace.reservoirId || !chartPoints.value.length) return
  if (!chart) {
    chart = echarts.init(chartEl.value)
    unbindChartResize = bindChartResize(chartEl.value, chart)
    chart.on('click', (params) => {
      const idx = params?.dataIndex
      const pt = chartPoints.value[idx]
      if (!pt) return
      openMonitorInspector(
        pt.raw || {
          reservoirId: workspace.reservoirId,
          monitorTime: pt.time,
          waterLevel: pt.waterLevel,
          rainfall: pt.rainfall,
          storageCapacity: pt.storageCapacity,
        },
      )
    })
  }

  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const axisStyle = baseAxisStyle()
  const points = chartPoints.value

  const warnLevel = selectedReservoir.value?.warningWaterLevel != null ? Number(selectedReservoir.value.warningWaterLevel) : null
  const warnRain = selectedReservoir.value?.warningRainfall != null ? Number(selectedReservoir.value.warningRainfall) : null

  const waterThresholdData = buildWaterThresholdLines(selectedReservoir.value)
  const waterMarkArea = []
  if (warnLevel != null) {
    waterMarkArea.push([
      { yAxis: warnLevel, itemStyle: { color: 'rgba(184, 78, 72, 0.08)' } },
      { yAxis: 'max' },
    ])
  }
  if (forecastSegment.value) {
    waterMarkArea.push([
      { xAxis: forecastSegment.value.fromTime, itemStyle: { color: CHART_COLORS.forecastBand } },
      { xAxis: forecastSegment.value.toTime },
    ])
  }

  // 超警戒水位实测点集合 + 最高超警峰值点
  const overWaterPoints =
    warnLevel != null
      ? points
          .filter((p) => p.waterLevel != null && Number(p.waterLevel) >= warnLevel)
          .map((p) => [p.time, Number(p.waterLevel)])
      : []

  const rainMarkLine =
    warnRain != null
      ? {
          silent: true,
          symbol: 'none',
          data: [
            {
              yAxis: warnRain,
              name: '预警雨量',
              lineStyle: { color: CHART_COLORS.warningLevel, type: 'dashed', width: 1.4 },
              label: {
                formatter: `预警雨量 ${warnRain} mm`,
                color: '#87541D',
                fontSize: 11,
                position: 'insideEndTop',
              },
            },
          ],
        }
      : undefined

  const series = [
    {
      name: '实测水位 (m)',
      type: 'line',
      xAxisIndex: 0,
      yAxisIndex: 0,
      connectNulls: false,
      showSymbol: points.length <= 24,
      symbolSize: 5,
      lineStyle: { color: CHART_COLORS.water, width: 2 },
      itemStyle: { color: CHART_COLORS.water },
      data: points.map((p) => [p.time, p.waterLevel ?? null]),
      markLine: waterThresholdData.length
        ? { silent: true, symbol: 'none', data: waterThresholdData }
        : undefined,
      markArea: waterMarkArea.length ? { silent: true, data: waterMarkArea } : undefined,
    },
    ...(overWaterPoints.length
      ? [
          {
            name: '超警戒水位测点',
            type: 'scatter',
            xAxisIndex: 0,
            yAxisIndex: 0,
            symbolSize: 7,
            itemStyle: {
              color: CHART_COLORS.guaranteeLevel,
              borderColor: '#FFFFFF',
              borderWidth: 1.5,
            },
            data: overWaterPoints,
            z: 5,
          },
        ]
      : []),
    {
      name: '雨量 (mm 时段累计)',
      type: 'bar',
      xAxisIndex: 1,
      yAxisIndex: 1,
      barMaxWidth: 14,
      data: points.map((p) => {
        const val = p.rainfall ?? null
        const isOver = val != null && warnRain != null && Number(val) >= warnRain
        return {
          value: [p.time, val],
          itemStyle: {
            color: isOver ? CHART_COLORS.guaranteeLevel : CHART_COLORS.rainfall,
            borderRadius: [2, 2, 0, 0],
          },
        }
      }),
      markLine: rainMarkLine,
    },
    {
      name: '库容 (万m³)',
      type: 'line',
      xAxisIndex: 2,
      yAxisIndex: 2,
      connectNulls: false,
      showSymbol: false,
      lineStyle: { color: CHART_COLORS.storage, width: 1.8 },
      itemStyle: { color: CHART_COLORS.storage },
      areaStyle: { color: CHART_COLORS.storageArea },
      data: points.map((p) => [p.time, p.storageCapacity ?? null]),
    },
  ]

  if (forecastSegment.value) {
    series.push({
      name: '6h 趋势外推 (m)',
      type: 'line',
      xAxisIndex: 0,
      yAxisIndex: 0,
      showSymbol: true,
      symbolSize: 6,
      lineStyle: { color: CHART_COLORS.forecast, width: 2, type: 'dashed' },
      itemStyle: { color: CHART_COLORS.forecast },
      data: [
        [forecastSegment.value.fromTime, forecastSegment.value.fromLevel],
        [forecastSegment.value.toTime, forecastSegment.value.toLevel],
      ],
      z: 4,
    })
  }

  chart.setOption(
    {
      animation: !reduce,
      animationDuration: 360,
      axisPointer: { link: [{ xAxisIndex: 'all' }] },
      title: [
        {
          text: `水位 (m)${overWaterPoints.length ? `  ·  超警 ${overWaterPoints.length} 点` : ''}`,
          left: 16,
          top: 10,
          textStyle: { fontSize: 12, fontWeight: 600, color: overWaterPoints.length ? '#993A35' : CHART_COLORS.ink },
        },
        {
          text: `雨量 (mm · 时段累计)${warnRain != null ? `  ·  预警阈值 ${warnRain} mm` : ''}`,
          left: 16,
          top: 204,
          textStyle: { fontSize: 12, fontWeight: 600, color: CHART_COLORS.ink },
        },
        {
          text: '库容 (万m³)',
          left: 16,
          top: 344,
          textStyle: { fontSize: 12, fontWeight: 600, color: CHART_COLORS.ink },
        },
      ],
      tooltip: baseTooltipStyle((params) => {
        const list = Array.isArray(params) ? params : [params]
        const time = formatTime(list[0]?.value?.[0]) || ''
        const rows = list
          .map((item) => {
            const val = item.value?.[1] == null ? '—' : item.value[1]
            return `<div style="display:flex;align-items:center;gap:6px;margin-top:3px"><span style="display:inline-block;width:8px;height:8px;border-radius:2px;background:${item.color}"></span><span style="color:#58665E">${item.seriesName}</span><b style="margin-left:auto;font-variant-numeric:tabular-nums">${val}</b></div>`
          })
          .join('')
        return `<div style="color:#58665E;font-size:11px;margin-bottom:4px;font-variant-numeric:tabular-nums">${time}</div>${rows}`
      }),
      grid: [
        { left: 68, right: 28, top: 38, height: 146 },
        { left: 68, right: 28, top: 232, height: 92 },
        { left: 68, right: 28, top: 372, height: 92 },
      ],
      xAxis: [
        { type: 'time', gridIndex: 0, ...axisStyle, axisLabel: { show: false }, axisLine: { show: false }, axisTick: { show: false }, splitLine: { show: false } },
        { type: 'time', gridIndex: 1, ...axisStyle, axisLabel: { show: false }, axisLine: { show: false }, axisTick: { show: false }, splitLine: { show: false } },
        {
          type: 'time',
          gridIndex: 2,
          ...axisStyle,
          splitLine: { show: false },
          axisLabel: {
            color: CHART_COLORS.axis,
            fontSize: 11,
            hideOverlap: true,
            formatter: (val) => {
              const d = new Date(val)
              const m = String(d.getMonth() + 1).padStart(2, '0')
              const day = String(d.getDate()).padStart(2, '0')
              return `${m}-${day}`
            },
          },
        },
      ],
      yAxis: [
        { type: 'value', gridIndex: 0, scale: true, splitNumber: 4, ...axisStyle, axisLine: { show: false }, axisTick: { show: false } },
        { type: 'value', gridIndex: 1, splitNumber: 3, ...axisStyle, axisLine: { show: false }, axisTick: { show: false } },
        { type: 'value', gridIndex: 2, scale: true, splitNumber: 3, ...axisStyle, axisLine: { show: false }, axisTick: { show: false } },
      ],
      series,
    },
    { notMerge: true },
  )
}

// ---- 双库并排对比图表 ----
async function loadCompareSlot(idx) {
  const id = compareIds.value[idx]
  compareTruncated.value[idx] = false
  compareTotalCount.value[idx] = 0
  if (!id) {
    comparePoints.value[idx] = []
    return
  }
  compareLoading.value[idx] = true
  try {
    const [rawStart, rawEnd] = workspace.timeRange || []
    if (canManage.value) {
      const res = await getStatisticsTrend({
        reservoirId: id,
        startTime: rawStart || undefined,
        endTime: rawEnd || undefined,
      })
      comparePoints.value[idx] = res?.points || []
      compareTruncated.value[idx] = Boolean(res?.truncated)
      compareTotalCount.value[idx] = res?.totalCount ?? comparePoints.value[idx].length
    } else {
      const res = await listMonitorData({
        current: 1,
        size: 100,
        reservoirId: id,
        startTime: rawStart || undefined,
        endTime: rawEnd || undefined,
      })
      comparePoints.value[idx] = [...(res?.records || [])]
        .sort((a, b) => new Date(String(a.monitorTime).replace(' ', 'T')).getTime() - new Date(String(b.monitorTime).replace(' ', 'T')).getTime())
        .map((r) => ({ time: formatTime(r.monitorTime), waterLevel: r.waterLevel }))
      compareTotalCount.value[idx] = res?.total ?? comparePoints.value[idx].length
      compareTruncated.value[idx] = compareTotalCount.value[idx] > comparePoints.value[idx].length
    }
  } catch {
    comparePoints.value[idx] = []
  } finally {
    compareLoading.value[idx] = false
  }
  await nextTick()
  renderCompareChart(idx)
}

function renderCompareChart(idx) {
  const el = compareChartEls[idx]
  if (!el) return
  const pts = comparePoints.value[idx] || []
  if (!pts.length) {
    if (compareCharts[idx]) {
      unbindCompare[idx]()
      unbindCompare[idx] = () => {}
      compareCharts[idx].dispose()
      compareCharts[idx] = null
    }
    return
  }
  let instance = compareCharts[idx]
  if (!instance || instance.isDisposed()) {
    instance = echarts.init(el)
    compareCharts[idx] = instance
    unbindCompare[idx] = bindChartResize(el, instance)
  }
  const reservoir = workspace.reservoirMap[compareIds.value[idx]]
  const axisStyle = baseAxisStyle()
  const lines = buildWaterThresholdLines(reservoir)
  instance.setOption(
    {
      animation: false,
      tooltip: baseTooltipStyle((params) => {
        const item = Array.isArray(params) ? params[0] : params
        const time = formatTime(item?.value?.[0]) || ''
        const val = item?.value?.[1] == null ? '—' : `${item.value[1]} m`
        return `<div style="color:#58665E;font-size:11px;margin-bottom:3px">${time}</div><div>水位：<b style="font-variant-numeric:tabular-nums">${val}</b></div>`
      }),
      grid: { left: 56, right: 20, top: 26, bottom: 28 },
      xAxis: { type: 'time', ...axisStyle, splitLine: { show: false }, axisLabel: { color: CHART_COLORS.axis, fontSize: 11, hideOverlap: true } },
      yAxis: { type: 'value', scale: true, name: '水位 (m)', nameTextStyle: { color: CHART_COLORS.axis, fontSize: 11 }, ...axisStyle, axisLine: { show: false }, axisTick: { show: false } },
      series: [
        {
          name: '水位 (m)',
          type: 'line',
          connectNulls: false,
          showSymbol: pts.length <= 24,
          symbolSize: 4,
          lineStyle: { color: CHART_COLORS.water, width: 2 },
          itemStyle: { color: CHART_COLORS.water },
          data: pts.map((p) => [p.time, p.waterLevel ?? null]),
          markLine: lines.length ? { silent: true, symbol: 'none', data: lines } : undefined,
        },
      ],
    },
    { notMerge: true },
  )
}

function disposeCompareCharts() {
  for (const idx of [0, 1]) {
    unbindCompare[idx]()
    unbindCompare[idx] = () => {}
    if (compareCharts[idx] && !compareCharts[idx].isDisposed()) {
      compareCharts[idx].dispose()
    }
    compareCharts[idx] = null
  }
}

async function toggleCompareMode() {
  compareMode.value = !compareMode.value
  if (!compareMode.value) {
    disposeCompareCharts()
    return
  }
  if (workspace.reservoirs.length) {
    if (!compareIds.value[0]) compareIds.value[0] = workspace.reservoirId || workspace.reservoirs[0]?.id || null
    if (!compareIds.value[1]) {
      const other = workspace.reservoirs.find((r) => r.id !== compareIds.value[0])
      compareIds.value[1] = other?.id || compareIds.value[0]
    }
    await nextTick()
    loadCompareSlot(0)
    loadCompareSlot(1)
  }
}

// ---- 本地视图预设 ----
async function handleSavePreset() {
  try {
    const { value } = await ElMessageBox.prompt('请输入视图名称（仅保存在当前浏览器本地）', '保存本地观测视图', {
      confirmButtonText: '保存',
      cancelButtonText: '取消',
      inputPlaceholder: '例如：主库近7天水位+预警',
      inputValidator: (v) => (v && v.trim() ? true : '请输入视图名称'),
    })
    workspace.saveWorkspacePreset(value, {
      reservoirId: workspace.reservoirId,
      timePreset: workspace.timePreset,
      visibleTracks: { ...visibleTracks.value },
    })
    ElMessage.success('已保存为本地视图')
  } catch {
    // cancelled
  }
}

function applyPreset(preset) {
  if (!preset?.config) return
  workspace.setReservoirId(preset.config.reservoirId ?? null)
  if (preset.config.timePreset && preset.config.timePreset !== 'custom') {
    workspace.setTimePreset(preset.config.timePreset)
  }
  if (preset.config.visibleTracks) {
    visibleTracks.value = { ...visibleTracks.value, ...preset.config.visibleTracks }
  }
  ElMessage.success(`已切换至本地视图「${preset.name}」`)
}

// ---- Inspector 联动 ----
function openMonitorInspector(row) {
  inspectorState.value = {
    title: `${workspace.nameOf(row.reservoirId)} · 监测记录`,
    subtitle: formatTime(row.monitorTime),
    badge: isOverGuarantee(row) ? '超保证水位' : isOverThreshold(row, 'waterLevel', 'warningWaterLevel') ? '超警戒水位' : '实测数据',
    badgeTone: isOverGuarantee(row) ? 'danger' : isOverThreshold(row, 'waterLevel', 'warningWaterLevel') ? 'attention' : 'teal',
    kind: 'monitor',
    data: row,
  }
  inspectorOpen.value = true
}

function handleTimelineSelect({ track, item, time, label }) {
  if (track === 'water' || track === 'rainfall') {
    openMonitorInspector(item?.raw || item)
    return
  }
  const titles = {
    warning: '预警事件详情',
    inspection: '巡检记录详情',
    hazard: '隐患记录详情',
    maintenance: '设备维修记录',
  }
  inspectorState.value = {
    title: titles[track] || '事件详情',
    subtitle: formatTime(time),
    badge: label,
    badgeTone: track === 'warning' ? 'danger' : track === 'hazard' ? 'attention' : 'info',
    kind: track,
    data: item,
  }
  inspectorOpen.value = true
}

// ---- 阈值判定（支持警戒水位与保证水位两级）----
function isOverGuarantee(row) {
  const g = workspace.reservoirMap[row.reservoirId]?.guaranteeWaterLevel
  return g != null && row.waterLevel != null && Number(row.waterLevel) >= Number(g)
}

function isOverThreshold(row, valueKey, thresholdKey) {
  const threshold = workspace.reservoirMap[row.reservoirId]?.[thresholdKey]
  return threshold != null && row[valueKey] != null && Number(row[valueKey]) >= Number(threshold)
}

function overThresholdHint(row, thresholdKey, unit) {
  if (thresholdKey === 'warningWaterLevel' && isOverGuarantee(row)) {
    const g = workspace.reservoirMap[row.reservoirId]?.guaranteeWaterLevel
    return `已达到或超过保证水位 ${g} m（高危）`
  }
  const threshold = workspace.reservoirMap[row.reservoirId]?.[thresholdKey]
  return `已达到或超过警戒值 ${threshold} ${unit}，系统已自动生成预警`
}

// ---- 录入 / 编辑（严格保留 version 透传）----
const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref()
const form = reactive({
  id: null,
  version: null,
  reservoirId: null,
  monitorTime: '',
  dataSource: '',
  waterLevel: null,
  rainfall: null,
  storageCapacity: null,
  remark: '',
})

const rules = {
  reservoirId: [{ required: true, message: '请选择水库', trigger: 'change' }],
  monitorTime: [{ required: true, message: '请选择监测时间', trigger: 'change' }],
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, {
    id: null,
    version: null,
    reservoirId: workspace.reservoirId,
    monitorTime: '',
    dataSource: '',
    waterLevel: null,
    rainfall: null,
    storageCapacity: null,
    remark: '',
  })
  dialogVisible.value = true
}

function openEdit(row) {
  isEdit.value = true
  Object.assign(form, {
    id: row.id,
    version: row.version ?? null,
    reservoirId: row.reservoirId,
    monitorTime: formatTime(row.monitorTime),
    dataSource: row.dataSource || '',
    waterLevel: row.waterLevel,
    rainfall: row.rainfall,
    storageCapacity: row.storageCapacity,
    remark: row.remark || '',
  })
  dialogVisible.value = true
}

async function handleSave() {
  await formRef.value.validate()
  if (form.waterLevel == null && form.rainfall == null && form.storageCapacity == null) {
    ElMessage.warning('水位、雨量、库容至少填写一项')
    return
  }
  saving.value = true
  try {
    const data = {
      reservoirId: form.reservoirId,
      monitorTime: form.monitorTime,
      dataSource: form.dataSource || null,
      waterLevel: form.waterLevel,
      rainfall: form.rainfall,
      storageCapacity: form.storageCapacity,
      remark: form.remark || null,
    }
    if (isEdit.value) {
      await updateMonitorData(form.id, { ...data, version: form.version })
      ElMessage.success('修改成功，已按新值重算预警')
    } else {
      await createMonitorData(data)
      ElMessage.success('录入成功')
    }
    dialogVisible.value = false
    await reloadAll()
  } finally {
    saving.value = false
  }
}

async function handleVoid(row) {
  try {
    const { value } = await ElMessageBox.prompt(
      `作废后该监测数据将不再参与统计与趋势拟合（保留审计留痕）。请输入作废原因：`,
      '逻辑作废确认',
      {
        type: 'warning',
        confirmButtonText: '确认作废',
        cancelButtonText: '取消',
        inputPlaceholder: '例如：传感器漂移异常读数 / 录入时刻错误',
        inputValidator: (v) => (v && v.trim() ? true : '请填写作废原因'),
      },
    )
    await voidMonitorData(row.id, { reason: value.trim() })
    ElMessage.success('已作废该监测记录')
    inspectorOpen.value = false
    await reloadAll()
  } catch {
    // cancelled
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除 ${workspace.nameOf(row.reservoirId)} 在 ${formatTime(row.monitorTime)} 的监测数据？其未处理预警将一并删除。`,
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteMonitorData(row.id)
  ElMessage.success('删除成功')
  inspectorOpen.value = false
  await reloadAll()
}

// ---- CSV 模板 / 导入 / 导出 ----
function saveBlob(blob, fileName) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

async function handleDownloadTemplate() {
  const blob = await downloadMonitorTemplate()
  saveBlob(blob, '水情监测数据导入模板.csv')
}

async function handleExport() {
  const [startTime, endTime] = workspace.timeRange || []
  const blob = await exportMonitorData({
    reservoirId: workspace.reservoirId || undefined,
    startTime,
    endTime,
  })
  const stamp = new Date().toISOString().slice(0, 10).replace(/-/g, '')
  const scopeName = workspace.reservoirId ? workspace.nameOf(workspace.reservoirId) : '全部水库'
  saveBlob(blob, `${scopeName}-水情监测数据-${stamp}.csv`)
  ElMessage.success('导出成功')
}

const importVisible = ref(false)
const importing = ref(false)
const importResult = ref(null)
const importUploadRef = ref()

function openImport() {
  importResult.value = null
  importVisible.value = true
}

async function handleFileChange(uploadFile) {
  const file = uploadFile.raw
  if (!file) return
  if (!/\.csv$/i.test(file.name)) {
    ElMessage.warning('请选择 .csv 文件')
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('CSV 文件不能超过 5MB')
    return
  }
  importing.value = true
  try {
    importResult.value = await importMonitorData(file)
    if (importResult.value.successCount > 0) {
      await reloadAll()
    }
  } finally {
    importing.value = false
    importUploadRef.value?.clearFiles()
  }
}

async function reloadAll() {
  await Promise.all([load(), loadStatisticsAndTrend(), loadChartPoints()])
  if (compareMode.value) {
    loadCompareSlot(0)
    loadCompareSlot(1)
  }
}

watch(
  [() => workspace.reservoirId, () => workspace.timePreset, () => workspace.customTimeRange],
  () => {
    pagination.current = 1
    reloadAll()
  },
)

onMounted(async () => {
  await workspace.ensureReservoirs()
  await reloadAll()
  if (route.query.action === 'create' && canManage.value) {
    openCreate()
    router.replace({ path: '/monitor' })
  }
})

onBeforeUnmount(() => {
  unbindChartResize()
  chart?.dispose()
  disposeCompareCharts()
})
</script>

<template>
  <div class="observe-workspace">
    <div class="observe-main">
      <!-- 紧凑工作区操作带（标题已由顶栏承载） -->
      <header class="observe-header">
        <div class="observe-title-wrap">
          <span class="observe-scope-title">
            {{ selectedReservoir ? selectedReservoir.reservoirName : '全部水库台账' }}
          </span>
        </div>

        <div class="observe-actions">
          <el-dropdown trigger="click">
            <el-button :icon="Collection">
              本地保存视图
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="handleSavePreset">保存当前视图到本地…</el-dropdown-item>
                <el-dropdown-item
                  v-for="p in workspace.savedWorkspaces"
                  :key="p.name"
                  divided
                  @click="applyPreset(p)"
                >
                  <div class="preset-menu-item">
                    <span>{{ p.name }}</span>
                    <el-button
                      link
                      type="danger"
                      size="small"
                      @click.stop="workspace.removeWorkspacePreset(p.name)"
                    >
                      删除
                    </el-button>
                  </div>
                </el-dropdown-item>
                <el-dropdown-item v-if="!workspace.savedWorkspaces.length" disabled divided>
                  暂无本地保存视图
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <el-button
            v-if="workspace.reservoirs.length >= 2"
            :icon="ScaleToOriginal"
            :type="compareMode ? 'primary' : 'default'"
            @click="toggleCompareMode"
          >
            {{ compareMode ? '退出对比' : '双库对比' }}
          </el-button>
          <el-button :icon="Refresh" @click="reloadAll">刷新</el-button>
          <el-button :icon="Download" @click="handleExport">导出 CSV</el-button>
          <el-button v-if="canManage" :icon="Upload" @click="openImport">导入</el-button>
          <el-button v-if="canManage" type="primary" :icon="Plus" @click="openCreate">录入数据</el-button>
        </div>
      </header>

      <!-- 双库水位并排对比 -->
      <section v-if="compareMode" class="compare-grid">
        <div v-for="idx in [0, 1]" :key="idx" class="surface-box" v-loading="compareLoading[idx]">
          <div class="box-head">
            <span class="box-title">对比水库 {{ idx === 0 ? 'A' : 'B' }}</span>
            <el-select
              v-model="compareIds[idx]"
              filterable
              size="small"
              style="width: 210px"
              @change="loadCompareSlot(idx)"
            >
              <el-option
                v-for="r in workspace.reservoirs"
                :key="r.id"
                :label="r.reservoirName"
                :value="r.id"
              />
            </el-select>
          </div>
          <div class="compare-metrics">
            <span>最新水位 <b class="cell-numeric">{{ compareSummary(idx).latestLevel ?? '—' }}</b> m</span>
            <span>警戒水位 <b class="cell-numeric">{{ compareSummary(idx).warningLevel ?? '—' }}</b> m</span>
            <span v-if="compareSummary(idx).margin != null">
              距警戒
              <b class="cell-numeric" :class="compareSummary(idx).margin <= 0 ? 'spec-crit' : ''">
                {{ compareSummary(idx).margin > 0 ? `+${compareSummary(idx).margin}` : compareSummary(idx).margin }}
              </b> m
            </span>
            <span>
              样本 <b class="cell-numeric">{{ compareSummary(idx).count }}</b> 条
              <template v-if="compareTruncated[idx]">
                <em class="trunc-pill">仅展示最新 {{ compareSummary(idx).count }} / 共 {{ compareTotalCount[idx] }} 条</em>
              </template>
            </span>
          </div>
          <div v-if="!comparePoints[idx].length && !compareLoading[idx]" class="compare-empty">
            该水库在当前时间窗内暂无监测数据（可在顶部切换「全部」时段查看历史数据）
          </div>
          <div v-else :ref="(el) => setCompareChartEl(idx, el)" class="compare-chart" />
        </div>
      </section>

      <!-- 单库模式：趋势提示条 + 统计条 + 3面板同步水文图表 -->
      <template v-if="workspace.reservoirId">
        <section class="summary-ribbon" v-loading="statisticsLoading || trendHintLoading">
          <div v-if="statistics" class="ribbon-block">
            <span class="ribbon-label">累计监测</span>
            <span class="ribbon-metric"><small>样本</small><b class="cell-numeric">{{ statistics.dataCount }}</b><em>条</em></span>
            <span class="ribbon-metric"><small>最高水位</small><b class="cell-numeric">{{ statistics.maxWaterLevel ?? '—' }}</b><em>m</em></span>
            <span class="ribbon-metric"><small>平均雨量</small><b class="cell-numeric">{{ statistics.averageRainfall ?? '—' }}</b><em>mm</em></span>
          </div>

          <div class="ribbon-block ribbon-trend">
            <span class="ribbon-label">水位趋势</span>
            <template v-if="trendHint?.estimable">
              <span class="atlas-pill" :class="`atlas-pill--${trendRiskTone}`">
                <i class="atlas-pill-dot" aria-hidden="true" />
                {{ TREND_RISK_LEVEL_TEXT[trendHint.riskLevel] || trendHint.riskLevel }}
              </span>
              <span class="ribbon-metric"><small>速率</small><b class="cell-numeric">+{{ trendHint.slope }}</b><em>m/h</em></span>
              <span class="ribbon-metric"><small>6h外推</small><b class="cell-numeric">{{ trendHint.forecastWaterLevel }}</b><em>m</em></span>
              <span class="ribbon-metric"><small>估计区间</small><b class="cell-numeric">{{ trendHint.intervalLower }}~{{ trendHint.intervalUpper }}</b><em>m</em></span>
              <span class="ribbon-metric"><small>R²</small><b class="cell-numeric">{{ trendHint.rSquared }}</b></span>
              <span class="ribbon-tag">{{ trendHint.strategy === 'QUADRATIC' ? '二次拟合' : '线性退化' }}</span>
            </template>
            <span v-else class="ribbon-reason">{{ trendHint?.reasonText || '暂不可估计' }}</span>
          </div>
        </section>

        <!-- 本库活跃未处理预警显著提示带 -->
        <section v-if="activeWarnings.length" class="active-warning-banner" role="alert">
          <div class="aw-left">
            <el-icon class="aw-icon"><WarningFilled /></el-icon>
            <div class="aw-content">
              <div class="aw-head">
                <strong>本水库当前有 <span class="cell-numeric">{{ activeWarnings.length }}</span> 条未处理预警</strong>
                <span class="atlas-pill" :class="activeWarnings[0].warningType === '水位趋势提示' ? 'atlas-pill--info' : 'atlas-pill--danger'">
                  {{ activeWarnings[0].warningType === '水位趋势提示' ? '通道二 · 趋势提示' : `通道一 · ${activeWarnings[0].warningType}` }}
                </span>
                <span v-if="activeWarnings[0].triggerCount > 1" class="atlas-pill atlas-pill--danger cell-numeric">
                  持续越限 ×{{ activeWarnings[0].triggerCount }}
                </span>
              </div>
              <p class="aw-desc">
                最新预警（{{ formatTime(activeWarnings[0].lastTriggerTime || activeWarnings[0].createTime) }}）：{{ activeWarnings[0].warningContent }}
              </p>
            </div>
          </div>
          <div class="aw-actions">
            <el-button
              size="small"
              @click="handleTimelineSelect({ track: 'warning', item: activeWarnings[0], time: activeWarnings[0].lastTriggerTime || activeWarnings[0].createTime, label: activeWarnings[0].warningType })"
            >
              查看详情
            </el-button>
            <el-button size="small" type="danger" plain @click="router.push('/warning')">
              前往预警处置
            </el-button>
          </div>
        </section>

        <!-- 3 面板同步 ECharts 画布 -->
        <section class="surface-box" v-loading="chartLoading">
          <div class="box-head">
            <div class="box-title-group">
              <h2 class="box-title">水位 · 雨量 · 库容同步曲线</h2>
            </div>
            <div class="chart-legend-inline" aria-label="图例说明">
              <span><i class="lg-line lg-water" />实测水位</span>
              <span><i class="lg-dot lg-over" />超警测点</span>
              <span><i class="lg-dash lg-forecast" />6h 外推</span>
              <span><i class="lg-dash lg-warn" />警戒/预警线</span>
              <span><i class="lg-bar lg-rain" />正常雨量</span>
              <span><i class="lg-bar lg-over" />超警雨量</span>
            </div>
          </div>

          <div v-if="chartTruncated && !chartNotice" class="chart-truncation-bar">
            <el-alert
              type="info"
              :closable="false"
              show-icon
              :title="`当前时段共 ${chartTotalCount} 条监测数据，曲线仅展示最新 ${chartPoints.length} 个测点；缩小顶部时间窗可查看更早区间的完整曲线，或在下表分页查阅全部记录。`"
            />
          </div>

          <div v-if="chartNotice" class="chart-notice">
            <el-alert type="warning" :closable="false" show-icon :title="chartNotice" />
          </div>
          <div v-else-if="!chartPoints.length && !chartLoading" class="chart-empty">
            所选时间范围内暂无监测数据，可切换顶部时间窗或点击「录入数据」。
          </div>
          <div v-else ref="chartEl" class="multi-panel-chart" />
        </section>
      </template>

      <!-- 多轨同步事件时间轴 -->
      <TemporalRail
        v-model:visible-tracks="visibleTracks"
        :reservoir-id="workspace.reservoirId"
        :time-range="workspace.timeRange"
        :monitor-points="chartPoints.length ? chartPoints : records"
        @select-event="handleTimelineSelect"
      />

      <!-- 原始监测台账表格 -->
      <section class="surface-box">
        <div class="box-head">
          <div class="box-title-group">
            <h2 class="box-title">监测记录</h2>
          </div>
          <span class="box-count cell-numeric">共 {{ total }} 条</span>
        </div>

        <div class="table-wrap">
          <el-table :data="records" v-loading="loading" @row-click="openMonitorInspector">
            <el-table-column label="监测时间" min-width="156" fixed="left" class-name="cell-numeric">
              <template #default="{ row }">{{ formatTime(row.monitorTime) }}</template>
            </el-table-column>
            <el-table-column label="水库" min-width="124">
              <template #default="{ row }">{{ workspace.nameOf(row.reservoirId) }}</template>
            </el-table-column>
            <el-table-column label="水位 (m)" min-width="128" align="right">
              <template #default="{ row }">
                <span
                  v-if="isOverThreshold(row, 'waterLevel', 'warningWaterLevel')"
                  class="cell-over-threshold cell-numeric"
                  :title="overThresholdHint(row, 'warningWaterLevel', 'm')"
                >
                  <el-icon><WarningFilled /></el-icon>
                  {{ row.waterLevel }}
                </span>
                <span v-else-if="row.waterLevel != null" class="cell-numeric">{{ row.waterLevel }}</span>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <el-table-column label="雨量 (mm)" min-width="120" align="right">
              <template #default="{ row }">
                <span
                  v-if="isOverThreshold(row, 'rainfall', 'warningRainfall')"
                  class="cell-over-threshold cell-numeric"
                  :title="overThresholdHint(row, 'warningRainfall', 'mm')"
                >
                  <el-icon><WarningFilled /></el-icon>
                  {{ row.rainfall }}
                </span>
                <span v-else-if="row.rainfall != null" class="cell-numeric">{{ row.rainfall }}</span>
                <span v-else>—</span>
              </template>
            </el-table-column>
            <el-table-column label="库容 (万m³)" min-width="112" align="right" class-name="cell-numeric">
              <template #default="{ row }">
                {{ row.storageCapacity != null ? row.storageCapacity : '—' }}
              </template>
            </el-table-column>
            <el-table-column prop="dataSource" label="数据来源" min-width="104" />
            <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
            <el-table-column v-if="canManage" label="操作" width="168" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click.stop="openEdit(row)">编辑</el-button>
                <el-button link type="warning" @click.stop="handleVoid(row)">作废</el-button>
                <el-button link type="danger" @click.stop="handleDelete(row)">删除</el-button>
              </template>
            </el-table-column>

            <template #empty>
              <TableState
                :loading="loading"
                :error="error"
                :is-filtered="isFiltered || workspace.reservoirId != null || workspace.timePreset !== 'all'"
                :can-create="canManage"
                empty-text="当前时间窗内暂无监测数据"
                create-text="录入数据"
                @retry="reloadAll"
                @reset="workspace.setReservoirId(null); workspace.setTimePreset('all')"
                @create="openCreate"
              />
            </template>
          </el-table>

          <div class="page-pagination">
            <el-pagination
              :current-page="pagination.current"
              :page-size="pagination.size"
              :page-sizes="[10, 20, 50]"
              :total="total"
              layout="total, sizes, prev, pager, next, jumper"
              @current-change="handlePageChange"
              @size-change="handleSizeChange"
            />
          </div>
        </div>
      </section>
    </div>

    <!-- 右侧可复用 ObjectInspector -->
    <ObjectInspector
      v-model="inspectorOpen"
      :title="inspectorState.title"
      :subtitle="inspectorState.subtitle"
      :badge="inspectorState.badge"
      :badge-tone="inspectorState.badgeTone"
    >
      <template v-if="inspectorState.kind === 'monitor' && inspectorState.data">
        <div class="wo-section">
          <div class="wo-section-title">实测读数</div>
          <div class="wo-meta-grid">
            <div class="wo-meta-item">
              <label>水位</label>
              <span class="cell-numeric">{{ inspectorState.data.waterLevel ?? '—' }} m</span>
            </div>
            <div class="wo-meta-item">
              <label>雨量</label>
              <span class="cell-numeric">{{ inspectorState.data.rainfall ?? '—' }} mm</span>
            </div>
            <div class="wo-meta-item">
              <label>库容</label>
              <span class="cell-numeric">{{ inspectorState.data.storageCapacity ?? '—' }} 万m³</span>
            </div>
            <div class="wo-meta-item">
              <label>数据来源</label>
              <span>{{ inspectorState.data.dataSource || '未标注' }}</span>
            </div>
          </div>
        </div>
        <div v-if="inspectorState.data.remark" class="wo-section">
          <div class="wo-section-title">备注</div>
          <p class="inspector-note">{{ inspectorState.data.remark }}</p>
        </div>
      </template>

      <template v-else-if="inspectorState.data">
        <div class="wo-section">
          <div class="wo-section-title">关联事件摘要</div>
          <p class="inspector-note">
            {{
              inspectorState.data.warningContent ||
              inspectorState.data.hazardTitle ||
              inspectorState.data.remark ||
              inspectorState.data.content ||
              '点击下方按钮前往对应业务工作区查看完整档案。'
            }}
          </p>
        </div>
      </template>

      <template #footer>
        <el-button @click="inspectorOpen = false">关闭</el-button>
        <template v-if="inspectorState.kind === 'monitor' && canManage && inspectorState.data?.id">
          <el-button type="warning" plain :icon="CircleClose" @click="handleVoid(inspectorState.data)">作废</el-button>
          <el-button type="primary" @click="openEdit(inspectorState.data)">编辑</el-button>
        </template>
        <el-button
          v-else-if="inspectorState.kind === 'warning'"
          type="primary"
          @click="router.push('/warning')"
        >
          前往预警处置
        </el-button>
        <el-button
          v-else-if="inspectorState.kind === 'inspection'"
          type="primary"
          @click="router.push('/inspection')"
        >
          前往巡检记录
        </el-button>
        <el-button
          v-else-if="inspectorState.kind === 'hazard'"
          type="primary"
          @click="router.push('/hazard')"
        >
          前往隐患整治
        </el-button>
        <el-button
          v-else-if="inspectorState.kind === 'maintenance'"
          type="primary"
          @click="router.push('/equipment')"
        >
          前往设备设施
        </el-button>
      </template>
    </ObjectInspector>

    <!-- 录入 / 编辑监测数据对话框（保留 version 乐观锁透传） -->
    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑监测数据' : '录入监测数据'"
      width="520px"
      destroy-on-close
    >
      <p class="dialog-hint">水位、雨量、库容至少填写一项；达到水库警戒或保证阈值时将自动触发预警。</p>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="104px">
        <el-form-item label="水库" prop="reservoirId">
          <el-select v-model="form.reservoirId" placeholder="请选择水库" filterable style="width: 100%">
            <el-option
              v-for="item in workspace.reservoirs"
              :key="item.id"
              :label="item.reservoirName"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="监测时间" prop="monitorTime">
          <el-date-picker
            v-model="form.monitorTime"
            type="datetime"
            placeholder="选择监测时间"
            value-format="YYYY-MM-DD HH:mm:ss"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="水位（m）">
          <el-input-number v-model="form.waterLevel" :min="0" :precision="2" :controls="false" class="number-input" placeholder="至少填一项" />
        </el-form-item>
        <el-form-item label="雨量（mm）">
          <el-input-number v-model="form.rainfall" :min="0" :precision="2" :controls="false" class="number-input" />
        </el-form-item>
        <el-form-item label="库容（万m³）">
          <el-input-number v-model="form.storageCapacity" :min="0" :precision="2" :controls="false" class="number-input" />
        </el-form-item>
        <el-form-item label="数据来源">
          <el-input v-model="form.dataSource" maxlength="30" placeholder="如：人工录入、自动监测站" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- CSV 导入对话框 -->
    <el-dialog v-model="importVisible" title="导入监测数据" width="600px" destroy-on-close>
      <p class="dialog-hint">
        仅支持 UTF-8 编码的 CSV，单文件不超过 5MB、单次不超过 2000 行；
        水库名称需与系统内完全一致，时间格式为 <code>yyyy-MM-dd HH:mm:ss</code>，且不得晚于当前时间。
      </p>
      <div class="import-actions">
        <el-button :icon="Download" @click="handleDownloadTemplate">下载导入模板</el-button>
        <span class="import-tip">建议先下载模板填写；导出的文件也可原样导回</span>
      </div>

      <el-upload
        ref="importUploadRef"
        drag
        action="#"
        accept=".csv"
        :auto-upload="false"
        :show-file-list="false"
        :on-change="handleFileChange"
      >
        <el-icon class="import-upload-icon"><Upload /></el-icon>
        <div class="el-upload__text">将 CSV 文件拖到此处，或<em>点击选择</em></div>
      </el-upload>

      <div v-if="importing" v-loading="importing" class="import-loading">正在逐行校验并导入…</div>

      <div v-if="importResult" class="import-result">
        <div class="import-summary">
          <span>共处理 <b class="cell-numeric">{{ importResult.successCount + importResult.failCount }}</b> 行</span>
          <span class="import-ok">成功 <b class="cell-numeric">{{ importResult.successCount }}</b> 行</span>
          <span v-if="importResult.failCount" class="import-fail">失败 <b class="cell-numeric">{{ importResult.failCount }}</b> 行</span>
        </div>
        <el-alert
          v-if="importResult.overThresholdCount"
          type="warning"
          :closable="false"
          show-icon
          class="import-alert"
          :title="`本次导入的 ${importResult.successCount} 条数据中，有 ${importResult.overThresholdCount} 条达到警戒阈值`"
          description="导入不会自动生成预警，避免一次涌入过多记录淹没预警列表。如需生成预警，可在列表中对这条数据点「编辑」再保存。"
        />
        <div v-if="importResult.errors?.length" class="import-errors">
          <div class="import-errors-title">
            <span>错误明细（行号为文件实际行号，表头为第 1 行）</span>
            <span v-if="importResult.failCount > importResult.errors.length">
              仅显示前 {{ importResult.errors.length }} 条
            </span>
          </div>
          <ul>
            <li v-for="item in importResult.errors" :key="item.row">
              <span class="import-row">第 {{ item.row }} 行</span>
              <span>{{ item.message }}</span>
            </li>
          </ul>
        </div>
      </div>

      <template #footer>
        <el-button @click="importVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.observe-workspace {
  display: flex;
  align-items: stretch;
  min-height: calc(100vh - var(--atlas-topbar-height) - 40px);
}

.observe-main {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--app-space-4);
}

.observe-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-3);
}

.observe-title-wrap {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--app-space-3);
}

.observe-scope-title {
  font-size: var(--app-font-section);
  font-weight: 600;
  color: var(--atlas-ink);
}

.observe-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-2);
}

.preset-menu-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-4);
  min-width: 170px;
}

.surface-box {
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.box-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2);
  padding: 10px var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.box-title-group {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--app-space-3);
}

.box-title {
  margin: 0;
  font-size: var(--app-font-body);
  font-weight: 600;
  color: var(--atlas-ink);
}

.box-sub {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.box-count {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

/* ---- 汇总与趋势条 ---- */
.summary-ribbon {
  display: flex;
  flex-wrap: wrap;
  align-items: stretch;
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.ribbon-block {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-4);
  padding: 10px var(--app-space-4);
  border-right: 1px solid var(--contour-line-light);
}

.ribbon-block:last-child {
  border-right: 0;
  flex: 1 1 320px;
}

.ribbon-label {
  font-size: var(--app-font-caption);
  font-weight: 600;
  color: var(--basin-green);
}

.ribbon-metric {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  font-size: var(--app-font-caption);
}

.ribbon-metric small,
.ribbon-metric em {
  color: var(--atlas-ink-muted);
  font-style: normal;
}

.ribbon-metric b {
  font-size: var(--app-font-value);
  color: var(--atlas-ink);
}

.ribbon-tag {
  margin-left: auto;
  padding: 2px 8px;
  border-radius: var(--app-radius-sm);
  border: 1px solid var(--contour-line);
  background: var(--paper-subtle);
  color: var(--atlas-ink-muted);
  font-size: 11px;
}

.ribbon-reason {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.multi-panel-chart {
  width: 100%;
  height: 500px;
}

.active-warning-banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-3);
  padding: var(--app-space-3) var(--app-space-4);
  background: var(--status-danger-bg);
  border: 1px solid rgba(184, 78, 72, 0.32);
  border-radius: var(--app-radius-lg);
}

.aw-left {
  display: flex;
  align-items: flex-start;
  gap: var(--app-space-3);
  min-width: 0;
  flex: 1 1 360px;
}

.aw-icon {
  font-size: 18px;
  color: var(--status-danger-text);
  margin-top: 2px;
  flex-shrink: 0;
}

.aw-content {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.aw-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-2);
  font-size: var(--app-font-body);
  color: var(--status-danger-text);
}

.aw-desc {
  margin: 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink);
  line-height: 1.5;
}

.aw-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-2);
  flex-shrink: 0;
}

.chart-legend-inline {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  font-size: 11px;
  color: var(--atlas-ink-muted);
}

.chart-legend-inline span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.lg-line,
.lg-dash {
  display: inline-block;
  width: 14px;
  height: 0;
}

.lg-water {
  border-top: 2px solid #2E746B;
}

.lg-forecast {
  border-top: 2px dashed #AD6D2B;
}

.lg-warn {
  border-top: 1.5px dashed #B3433D;
}

.lg-dot {
  display: inline-block;
  width: 7px;
  height: 7px;
  border-radius: 50%;
}

.lg-bar {
  display: inline-block;
  width: 6px;
  height: 10px;
  border-radius: 1px;
}

.lg-rain {
  background: #4C6B7F;
}

.lg-over {
  background: #B3433D;
}

.chart-truncation-bar {
  padding: var(--app-space-3) var(--app-space-4) 0;
}

.trunc-pill {
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: var(--app-radius-pill);
  background: var(--status-attention-bg);
  color: var(--status-attention-text);
  font-style: normal;
  font-size: 11px;
}

.chart-notice,
.chart-empty {
  padding: var(--app-space-5) var(--app-space-4);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  text-align: center;
}

.compare-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--app-space-4);
}

.compare-chart {
  width: 100%;
  height: 236px;
}

.compare-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 16px;
  padding: 8px var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.compare-metrics b {
  color: var(--atlas-ink);
}

.compare-metrics .spec-crit {
  color: var(--status-danger-text);
}

.compare-empty {
  height: 236px;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--app-space-4);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  text-align: center;
}

.table-wrap {
  padding: 0 var(--app-space-4) var(--app-space-4);
}

.table-wrap :deep(.el-table__row) {
  cursor: pointer;
}

.inspector-note {
  margin: 0;
  font-size: var(--app-font-label);
  color: var(--atlas-ink);
  line-height: 1.6;
}

.import-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-3);
  margin-bottom: var(--app-space-4);
}

.import-tip {
  color: var(--atlas-ink-muted);
  font-size: var(--app-font-caption);
}

.import-upload-icon {
  margin-bottom: var(--app-space-2);
  color: var(--atlas-ink-subtle);
}

.import-loading {
  min-height: 48px;
  margin-top: var(--app-space-4);
  color: var(--atlas-ink-muted);
  font-size: var(--app-font-label);
}

.import-result {
  margin-top: var(--app-space-4);
}

.import-summary {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-4);
  padding: var(--app-space-3) var(--app-space-4);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-md);
  font-size: var(--app-font-label);
}

.import-ok b { color: var(--status-normal); }
.import-fail b { color: var(--status-critical); }
.import-alert { margin-top: var(--app-space-3); }
.import-errors { margin-top: var(--app-space-3); }

.import-errors-title {
  display: flex;
  justify-content: space-between;
  margin-bottom: var(--app-space-2);
  color: var(--atlas-ink-muted);
  font-size: var(--app-font-caption);
}

.import-errors ul {
  max-height: 200px;
  margin: 0;
  padding: 0;
  overflow-y: auto;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-md);
  list-style: none;
  font-size: var(--app-font-caption);
}

.import-errors li {
  display: flex;
  gap: var(--app-space-3);
  padding: 6px var(--app-space-3);
  border-bottom: 1px solid var(--contour-line-light);
}

.import-errors li:last-child { border-bottom: 0; }

.import-row {
  flex: none;
  min-width: 68px;
  color: var(--status-critical);
  font-variant-numeric: tabular-nums;
}

@media (max-width: 1024px) {
  .compare-grid {
    grid-template-columns: 1fr;
  }

  .ribbon-block {
    border-right: 0;
    border-bottom: 1px solid var(--contour-line-light);
    width: 100%;
  }

  .ribbon-block:last-child {
    border-bottom: 0;
  }
}
</style>
