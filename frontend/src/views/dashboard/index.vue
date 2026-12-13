<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowRight,
  Close,
  DataLine,
  DocumentChecked,
  Expand,
  Fold,
  Refresh,
  ScaleToOriginal,
  WarningFilled,
} from '@element-plus/icons-vue'
import { getWorkbenchTodos } from '@/api/workbench'
import { getStatisticsOverview } from '@/api/statistics'
import { getTrendHint, listMonitorData } from '@/api/monitor'
import { listWarnings } from '@/api/warning'
import { listInspectionsByZone } from '@/api/inspection'
import { listHazards } from '@/api/hazard'
import { listEquipment } from '@/api/equipment'
import { usePermission } from '@/composables/usePermission'
import { useWorkspaceStore } from '@/stores/workspace'
import {
  HAZARD_LEVEL_TAG,
  TREND_RISK_LEVEL_TAG,
  TREND_RISK_LEVEL_TEXT,
  WARNING_TYPE_TAG,
} from '@/constants/dict'
import { formatTime } from '@/utils/format'
import DamDiagram from '@/components/DamDiagram.vue'
import ObjectInspector from '@/components/ObjectInspector.vue'

const router = useRouter()
const workspace = useWorkspaceStore()
const { canManage } = usePermission()

// ---- 工作台待办（全角色均调用 GET /workbench/todos）----
const todos = ref(null)
const todosLoading = ref(false)
const todosError = ref('')

// ---- 单库 / 全库态势数据 ----
const overview = ref(null)
const overviewLoading = ref(false)
const latestMonitor = ref(null)
const trendHint = ref(null)
const trendLoading = ref(false)
const recentWarnings = ref([])
const reservoirEquipments = ref([])
const reservoirHazards = ref([])
const zoneCounts = ref({})

// ---- 可调分栏与右栏折叠 ----
const leftRatio = ref(63)
const rightCollapsed = ref(false)
const splitContainerRef = ref(null)
let draggingSplit = false

function startSplitDrag(event) {
  draggingSplit = true
  event.preventDefault()
  window.addEventListener('pointermove', onSplitMove)
  window.addEventListener('pointerup', stopSplitDrag)
}

function onSplitMove(event) {
  if (!draggingSplit || !splitContainerRef.value) return
  const rect = splitContainerRef.value.getBoundingClientRect()
  if (rect.width <= 0) return
  const pct = ((event.clientX - rect.left) / rect.width) * 100
  leftRatio.value = Math.max(46, Math.min(76, Math.round(pct)))
}

function stopSplitDrag() {
  draggingSplit = false
  window.removeEventListener('pointermove', onSplitMove)
  window.removeEventListener('pointerup', stopSplitDrag)
}

onBeforeUnmount(stopSplitDrag)

// ---- 双库并排对比（全部水库视图下可开启）----
const compareMode = ref(false)
const compareIds = ref([null, null])
const compareData = ref([
  { loading: false, latest: null, trend: null, warningCount: 0 },
  { loading: false, latest: null, trend: null, warningCount: 0 },
])

// ---- 分区点击探查 Inspector ----
const inspectorOpen = ref(false)
const inspectorMode = ref('zone') // 'zone' | 'warning'
const activeZone = ref('')
const zoneInspectorLoading = ref(false)
const zoneAuthInspections = ref([]) // 权威匹配：按 inspection_item.item_type 匹配
const zoneTextEquipments = ref([])  // 位置文本匹配，仅供参考
const zoneTextHazards = ref([])     // 位置文本匹配，仅供参考

const ZONE_KEYWORDS = {
  坝体坝坡: ['坝体', '坝坡', '坝顶', '大坝', '主坝', '副坝', '防浪墙'],
  泄水建筑物: ['泄洪', '溢洪', '闸门', '启闭', '泄水', '涵洞', '放水'],
  库岸边坡: ['库岸', '边坡', '岸坡', '滑坡', '库区'],
  周边排水通道: ['排水', '截水', '明渠', '沟渠', '观测孔', '渗透'],
}

const currentReservoir = computed(() => workspace.currentReservoir)

const managerSummary = computed(() => todos.value?.managerSummary || null)
const inspectorSummary = computed(() => todos.value?.inspectorSummary || null)

const hasManagerUrgents = computed(() => {
  const m = managerSummary.value
  if (!m) return false
  return (
    m.unprocessedWarningCount > 0 ||
    m.pendingAssignHazardCount > 0 ||
    m.pendingRecheckHazardCount > 0 ||
    m.overdueHazardCount > 0 ||
    m.faultEquipmentCount > 0
  )
})

const hasInspectorUrgents = computed(() => {
  const ins = inspectorSummary.value
  if (!ins) return false
  return (
    ins.myProcessingHazardCount > 0 ||
    ins.myReturnedHazardCount > 0 ||
    ins.myDueSoonOrOverdueCount > 0
  )
})

const equipmentSummaryList = computed(() => {
  const map = overview.value?.equipmentStatusSummary || {}
  return [
    { label: '正常', count: map['正常'] ?? 0, tone: 'success' },
    { label: '故障', count: map['故障'] ?? 0, tone: 'danger' },
    { label: '维修中', count: map['维修中'] ?? 0, tone: 'attention' },
    { label: '停用', count: map['停用'] ?? 0, tone: 'neutral' },
  ]
})

const trendRiskTone = computed(() => {
  const tag = TREND_RISK_LEVEL_TAG[trendHint.value?.riskLevel]
  if (tag === 'danger') return 'danger'
  if (tag === 'warning') return 'attention'
  return 'info'
})

async function loadTodos() {
  todosLoading.value = true
  todosError.value = ''
  try {
    todos.value = await getWorkbenchTodos()
  } catch (e) {
    todosError.value = e?.message || '加载待办工作台失败'
  } finally {
    todosLoading.value = false
  }
}

async function loadOverview() {
  if (!canManage.value) {
    overview.value = null
    return
  }
  overviewLoading.value = true
  try {
    const [startTime, endTime] = workspace.timeRange || []
    overview.value = await getStatisticsOverview({ startTime, endTime })
  } catch {
    overview.value = null
  } finally {
    overviewLoading.value = false
  }
}

async function loadSingleReservoirData(reservoirId) {
  if (!reservoirId) {
    latestMonitor.value = null
    trendHint.value = null
    recentWarnings.value = []
    reservoirEquipments.value = []
    reservoirHazards.value = []
    zoneCounts.value = {}
    return
  }
  trendLoading.value = true
  try {
    const [monitorRes, hintRes, warnRes, eqRes, hazRes] = await Promise.allSettled([
      listMonitorData({ current: 1, size: 1, reservoirId }),
      getTrendHint(reservoirId),
      listWarnings({ current: 1, size: 10, reservoirId }),
      listEquipment({ current: 1, size: 30, reservoirId }),
      listHazards({ current: 1, size: 20, reservoirId }),
    ])

    latestMonitor.value =
      monitorRes.status === 'fulfilled' ? monitorRes.value?.records?.[0] || null : null
    trendHint.value = hintRes.status === 'fulfilled' ? hintRes.value : null
    recentWarnings.value =
      warnRes.status === 'fulfilled' ? warnRes.value?.records || [] : []
    reservoirEquipments.value =
      eqRes.status === 'fulfilled' ? eqRes.value?.records || [] : []
    reservoirHazards.value =
      hazRes.status === 'fulfilled' ? hazRes.value?.records || [] : []

    // 粗略统计各分区关联异常与文本匹配提醒数，用于示意图小圆点提示
    const counts = { 坝体坝坡: 0, 泄水建筑物: 0, 库岸边坡: 0, 周边排水通道: 0 }
    for (const h of reservoirHazards.value) {
      if (h.processStatus === '已处理') continue
      const loc = `${h.location || ''} ${h.hazardTitle || ''}`
      for (const [z, kws] of Object.entries(ZONE_KEYWORDS)) {
        if (kws.some((kw) => loc.includes(kw))) counts[z] += 1
      }
    }
    for (const eq of reservoirEquipments.value) {
      if (eq.status === '正常') continue
      const loc = `${eq.location || ''} ${eq.equipmentName || ''}`
      for (const [z, kws] of Object.entries(ZONE_KEYWORDS)) {
        if (kws.some((kw) => loc.includes(kw))) counts[z] += 1
      }
    }
    zoneCounts.value = counts
  } finally {
    trendLoading.value = false
  }
}

async function openZoneInspector(zoneId) {
  if (!workspace.reservoirId) return
  inspectorMode.value = 'zone'
  activeZone.value = zoneId
  inspectorOpen.value = true
  zoneInspectorLoading.value = true
  zoneAuthInspections.value = []

  try {
    // 1. 权威匹配：单次调用后端按工程分区批量查询接口（GET /inspections/by-zone），彻底消除 N+1
    const list = await listInspectionsByZone({
      reservoirId: workspace.reservoirId,
      itemType: zoneId,
      limit: 10,
    })
    zoneAuthInspections.value = (Array.isArray(list) ? list : []).map((detail) => ({
      id: detail.id,
      inspectionTime: detail.inspectionTime,
      status: detail.status,
      items: detail.items || [],
    }))

    // 2. 位置文本匹配（严格与权威检查项分开渲染，并显式注明“位置文本匹配，仅供参考”）
    const kws = ZONE_KEYWORDS[zoneId] || [zoneId]
    zoneTextEquipments.value = reservoirEquipments.value.filter((eq) => {
      const txt = `${eq.location || ''} ${eq.equipmentName || ''}`
      return kws.some((kw) => txt.includes(kw))
    })
    zoneTextHazards.value = reservoirHazards.value.filter((h) => {
      const txt = `${h.location || ''} ${h.hazardTitle || ''}`
      return kws.some((kw) => txt.includes(kw))
    })
  } finally {
    zoneInspectorLoading.value = false
  }
}

function openWarningInspector() {
  inspectorMode.value = 'warning'
  activeZone.value = ''
  inspectorOpen.value = true
}

function handleInspectorClose() {
  activeZone.value = ''
}

async function loadCompareSlot(slotIndex) {
  const id = compareIds.value[slotIndex]
  if (!id) {
    compareData.value[slotIndex] = { loading: false, latest: null, trend: null, warningCount: 0 }
    return
  }
  compareData.value[slotIndex].loading = true
  try {
    const [mRes, tRes, wRes] = await Promise.allSettled([
      listMonitorData({ current: 1, size: 1, reservoirId: id }),
      getTrendHint(id),
      listWarnings({ current: 1, size: 1, reservoirId: id, processStatus: '未处理' }),
    ])
    compareData.value[slotIndex] = {
      loading: false,
      latest: mRes.status === 'fulfilled' ? mRes.value?.records?.[0] || null : null,
      trend: tRes.status === 'fulfilled' ? tRes.value : null,
      warningCount: wRes.status === 'fulfilled' ? wRes.value?.total ?? 0 : 0,
    }
  } catch {
    compareData.value[slotIndex].loading = false
  }
}

function toggleCompareMode() {
  compareMode.value = !compareMode.value
  if (compareMode.value && workspace.reservoirs.length >= 1) {
    if (!compareIds.value[0]) compareIds.value[0] = workspace.reservoirs[0]?.id ?? null
    if (!compareIds.value[1]) compareIds.value[1] = workspace.reservoirs[1]?.id ?? workspace.reservoirs[0]?.id ?? null
    loadCompareSlot(0)
    loadCompareSlot(1)
  }
}

async function refreshAll() {
  await workspace.ensureReservoirs()
  await Promise.all([
    loadTodos(),
    loadOverview(),
    loadSingleReservoirData(workspace.reservoirId),
  ])
  if (compareMode.value) {
    loadCompareSlot(0)
    loadCompareSlot(1)
  }
}

watch(
  () => workspace.reservoirId,
  (id) => {
    inspectorOpen.value = false
    activeZone.value = ''
    loadSingleReservoirData(id)
  },
)

watch(
  () => workspace.timeRange,
  () => {
    loadOverview()
  },
)

onMounted(async () => {
  await workspace.ensureReservoirs()
  await refreshAll()
})

const unprocessedForReservoir = computed(() =>
  recentWarnings.value.filter((w) => w.processStatus === '未处理').length,
)

function focusReservoir(id) {
  compareMode.value = false
  workspace.setReservoirId(id)
}
</script>

<template>
  <div class="atlas-workspace">
    <div class="atlas-main-column">
      <!-- 紧凑工作区动作条（主标题已由顶栏承载，避免双层标题重复） -->
      <header class="atlas-header">
        <div class="atlas-header-left">
          <span class="atlas-scope-title">
            {{ currentReservoir ? currentReservoir.reservoirName : `全部水库 · ${workspace.reservoirs.length}` }}
          </span>
        </div>
        <div class="atlas-header-actions">
          <el-button
            v-if="!currentReservoir && workspace.reservoirs.length >= 2"
            size="small"
            :icon="ScaleToOriginal"
            :type="compareMode ? 'primary' : 'default'"
            @click="toggleCompareMode"
          >
            {{ compareMode ? '退出对比' : '双库对比' }}
          </el-button>
          <el-button v-if="currentReservoir" size="small" @click="workspace.setReservoirId(null)">
            全部水库
          </el-button>
          <el-button size="small" :icon="Refresh" @click="refreshAll">刷新</el-button>
          <el-button
            v-if="currentReservoir"
            size="small"
            type="primary"
            :icon="DataLine"
            @click="router.push('/monitor')"
          >
            水情观测
          </el-button>
        </div>
      </header>

      <!-- 第一段：角色驱动待办优先带（GET /workbench/todos） -->
      <section class="todo-band" v-loading="todosLoading" aria-label="角色值守待办">
        <div v-if="todosError" class="todo-error">
          <span>{{ todosError }}</span>
          <el-button link type="primary" @click="loadTodos">重试</el-button>
        </div>

        <!-- 管理人员待办汇总 -->
        <template v-else-if="managerSummary">
          <div class="todo-summary-strip">
            <button
              type="button"
              class="todo-stat"
              :class="{ 'is-critical': managerSummary.unprocessedWarningCount > 0 }"
              @click="router.push('/warning')"
            >
              <span class="todo-stat-label">未处理预警</span>
              <strong class="todo-stat-val cell-numeric">{{ managerSummary.unprocessedWarningCount }}</strong>
            </button>
            <button
              type="button"
              class="todo-stat"
              :class="{ 'is-attention': managerSummary.pendingAssignHazardCount > 0 }"
              @click="router.push('/hazard')"
            >
              <span class="todo-stat-label">待指派隐患</span>
              <strong class="todo-stat-val cell-numeric">{{ managerSummary.pendingAssignHazardCount }}</strong>
            </button>
            <button
              type="button"
              class="todo-stat"
              :class="{ 'is-attention': managerSummary.pendingRecheckHazardCount > 0 }"
              @click="router.push('/hazard')"
            >
              <span class="todo-stat-label">待复核隐患</span>
              <strong class="todo-stat-val cell-numeric">{{ managerSummary.pendingRecheckHazardCount }}</strong>
            </button>
            <button
              type="button"
              class="todo-stat"
              :class="{ 'is-critical': managerSummary.overdueHazardCount > 0 }"
              @click="router.push('/hazard')"
            >
              <span class="todo-stat-label">超期未闭环</span>
              <strong class="todo-stat-val cell-numeric">{{ managerSummary.overdueHazardCount }}</strong>
            </button>
            <button
              type="button"
              class="todo-stat"
              :class="{ 'is-attention': managerSummary.faultEquipmentCount > 0 }"
              @click="router.push('/equipment')"
            >
              <span class="todo-stat-label">故障设备</span>
              <strong class="todo-stat-val cell-numeric">{{ managerSummary.faultEquipmentCount }}</strong>
            </button>
          </div>

          <div
            v-if="managerSummary.overdueHazards?.length || managerSummary.pendingRecheckHazards?.length"
            class="todo-urgent-list"
          >
            <div
              v-for="item in (managerSummary.overdueHazards || []).slice(0, 3)"
              :key="`od-${item.id}`"
              class="todo-row"
              @click="router.push('/hazard')"
            >
              <span class="atlas-pill atlas-pill--danger">超期</span>
              <span class="todo-row-title">{{ item.hazardTitle }}</span>
              <span class="todo-row-meta">{{ workspace.nameOf(item.reservoirId) }} · 截止 {{ item.dueDate || '—' }}</span>
              <el-icon class="todo-row-arrow"><ArrowRight /></el-icon>
            </div>
            <div
              v-for="item in (managerSummary.pendingRecheckHazards || []).slice(0, 3)"
              :key="`rc-${item.id}`"
              class="todo-row"
              @click="router.push('/hazard')"
            >
              <span class="atlas-pill atlas-pill--attention">待复核</span>
              <span class="todo-row-title">{{ item.hazardTitle }}</span>
              <span class="todo-row-meta">{{ workspace.nameOf(item.reservoirId) }} · {{ item.hazardLevel }}</span>
              <el-icon class="todo-row-arrow"><ArrowRight /></el-icon>
            </div>
          </div>
          <div v-else-if="!hasManagerUrgents" class="todo-calm">
            当前暂无待处置预警、超期隐患或故障设备，运行态平稳。
          </div>
        </template>

        <!-- 巡检人员专属工作台 -->
        <template v-else-if="inspectorSummary">
          <div class="todo-summary-strip">
            <button
              type="button"
              class="todo-stat"
              :class="{ 'is-attention': inspectorSummary.myProcessingHazardCount > 0 }"
              @click="router.push('/hazard')"
            >
              <span class="todo-stat-label">名下待整改隐患</span>
              <strong class="todo-stat-val cell-numeric">{{ inspectorSummary.myProcessingHazardCount }}</strong>
            </button>
            <button
              type="button"
              class="todo-stat"
              :class="{ 'is-critical': inspectorSummary.myReturnedHazardCount > 0 }"
              @click="router.push('/hazard')"
            >
              <span class="todo-stat-label">复核退回重改</span>
              <strong class="todo-stat-val cell-numeric">{{ inspectorSummary.myReturnedHazardCount }}</strong>
            </button>
            <button
              type="button"
              class="todo-stat"
              :class="{ 'is-critical': inspectorSummary.myDueSoonOrOverdueCount > 0 }"
              @click="router.push('/hazard')"
            >
              <span class="todo-stat-label">临期 / 超期</span>
              <strong class="todo-stat-val cell-numeric">{{ inspectorSummary.myDueSoonOrOverdueCount }}</strong>
            </button>
            <button type="button" class="todo-stat" @click="router.push('/inspection')">
              <span class="todo-stat-label">今日已登记巡检</span>
              <strong class="todo-stat-val cell-numeric">{{ inspectorSummary.myTodayInspectionCount }}</strong>
            </button>
            <div class="todo-inspector-actions">
              <el-button type="primary" size="small" :icon="DocumentChecked" @click="router.push({ path: '/inspection', query: { action: 'create' } })">
                新建巡检
              </el-button>
              <el-button size="small" @click="router.push({ path: '/hazard', query: { action: 'create' } })">
                上报隐患
              </el-button>
            </div>
          </div>

          <div v-if="inspectorSummary.myAssignedHazards?.length" class="todo-urgent-list">
            <div
              v-for="item in inspectorSummary.myAssignedHazards.slice(0, 5)"
              :key="`my-${item.id}`"
              class="todo-row"
              @click="router.push('/hazard')"
            >
              <span
                class="atlas-pill"
                :class="item.returned ? 'atlas-pill--danger' : item.overdue ? 'atlas-pill--danger' : item.dueSoon ? 'atlas-pill--attention' : 'atlas-pill--info'"
              >
                {{ item.returned ? '已退回' : item.overdue ? '已超期' : item.dueSoon ? '临期' : item.processStatus }}
              </span>
              <span class="todo-row-title">{{ item.hazardTitle }}</span>
              <span class="todo-row-meta">{{ workspace.nameOf(item.reservoirId) }} · 截止 {{ item.dueDate || '未设定' }}</span>
              <el-icon class="todo-row-arrow"><ArrowRight /></el-icon>
            </div>
          </div>
          <div v-else-if="!hasInspectorUrgents" class="todo-calm">
            当前名下暂无未闭环整改任务，可在顶部切换水库查看工程结构与现场记录。
          </div>
        </template>
      </section>

      <!-- 第二段：主画布（单库：可探查工程结构示意图 + 可调右栏证据；全库：水库图志索引或双库对比） -->
      <section v-if="currentReservoir" ref="splitContainerRef" class="atlas-split">
        <div
          class="atlas-split-left"
          :style="rightCollapsed || inspectorOpen ? { flex: '1 1 100%' } : { flex: `0 0 ${leftRatio}%` }"
        >
          <DamDiagram
            :reservoir="currentReservoir"
            :latest-monitor="latestMonitor"
            :trend-hint="trendHint"
            :zone-counts="zoneCounts"
            :active-zone="activeZone"
            :unprocessed-warning-count="unprocessedForReservoir"
            @select-zone="openZoneInspector"
            @select-water="router.push('/monitor')"
            @select-forecast="router.push('/monitor')"
            @select-warning="openWarningInspector"
          />

          <!-- 水库工程参数摘要条（真实表字段） -->
          <div class="spec-strip">
            <div class="spec-item">
              <span>正常蓄水位</span>
              <b class="cell-numeric">{{ currentReservoir.normalWaterLevel != null ? `${currentReservoir.normalWaterLevel} m` : '—' }}</b>
            </div>
            <div class="spec-item">
              <span>警戒水位</span>
              <b class="cell-numeric spec-warn">{{ currentReservoir.warningWaterLevel != null ? `${currentReservoir.warningWaterLevel} m` : '—' }}</b>
            </div>
            <div class="spec-item">
              <span>保证水位</span>
              <b class="cell-numeric spec-crit">{{ currentReservoir.guaranteeWaterLevel != null ? `${currentReservoir.guaranteeWaterLevel} m` : '未设定' }}</b>
            </div>
            <div class="spec-item">
              <span>预警雨量阈值</span>
              <b class="cell-numeric">{{ currentReservoir.warningRainfall != null ? `${currentReservoir.warningRainfall} mm` : '—' }}</b>
            </div>
            <div class="spec-item">
              <span>最新监测时间</span>
              <b class="cell-numeric">{{ latestMonitor?.monitorTime ? formatTime(latestMonitor.monitorTime) : '暂无记录' }}</b>
            </div>
          </div>
        </div>

        <!-- 拖拽分栏把手 -->
        <div
          v-if="!rightCollapsed && !inspectorOpen"
          class="atlas-splitter"
          role="separator"
          aria-orientation="vertical"
          aria-label="拖动调整左右工作区宽度"
          @pointerdown="startSplitDrag"
        />

        <!-- 右侧证据与趋势分析栏（打开分区检查器或手动折叠时让位） -->
        <aside v-if="!rightCollapsed && !inspectorOpen" class="atlas-split-right">
          <div class="evidence-panel">
            <header class="panel-head">
              <h3 class="panel-title">水位趋势研判（通道二）</h3>
              <button
                type="button"
                class="panel-collapse-btn"
                title="折叠右侧分析栏"
                aria-label="折叠右侧分析栏"
                @click="rightCollapsed = true"
              >
                <el-icon><Fold /></el-icon>
              </button>
            </header>

            <div v-loading="trendLoading" class="panel-body">
              <template v-if="trendHint?.estimable">
                <div class="trend-headline">
                  <span class="atlas-pill" :class="`atlas-pill--${trendRiskTone}`">
                    <i class="atlas-pill-dot" aria-hidden="true" />
                    {{ TREND_RISK_LEVEL_TEXT[trendHint.riskLevel] || trendHint.riskLevel }}
                  </span>
                  <span class="trend-strategy">
                    {{ trendHint.strategy === 'QUADRATIC' ? '加权二次拟合' : '线性退化' }}
                  </span>
                </div>
                <dl class="kv-grid">
                  <div>
                    <dt>涨水速率</dt>
                    <dd class="cell-numeric">+{{ trendHint.slope }} m/h</dd>
                  </div>
                  <div>
                    <dt>6h 外推水位</dt>
                    <dd class="cell-numeric">{{ trendHint.forecastWaterLevel }} m</dd>
                  </div>
                  <div>
                    <dt>估计区间</dt>
                    <dd class="cell-numeric">{{ trendHint.intervalLower }} ~ {{ trendHint.intervalUpper }} m</dd>
                  </div>
                  <div>
                    <dt>拟合优度 R²</dt>
                    <dd class="cell-numeric">{{ trendHint.rSquared }}</dd>
                  </div>
                  <div>
                    <dt>预计达警提前量</dt>
                    <dd class="cell-numeric">{{ trendHint.leadHours != null ? `${trendHint.leadHours} h` : '—' }}</dd>
                  </div>
                  <div>
                    <dt>窗口样本数</dt>
                    <dd class="cell-numeric">{{ trendHint.sampleCount }} 条</dd>
                  </div>
                </dl>
              </template>
              <p v-else class="panel-muted">
                {{ trendHint?.reasonText || '当前监测样本不足或未出现持续上涨，暂不可估计趋势。' }}
              </p>
            </div>
          </div>

          <div class="evidence-panel">
            <header class="panel-head">
              <h3 class="panel-title">本库近期预警</h3>
              <el-button link type="primary" size="small" @click="router.push('/warning')">全部预警</el-button>
            </header>
            <div class="panel-body">
              <ul v-if="recentWarnings.length" class="compact-feed">
                <li v-for="w in recentWarnings.slice(0, 5)" :key="w.id" class="feed-item">
                  <div class="feed-top">
                    <el-tag size="small" :type="WARNING_TYPE_TAG[w.warningType] || 'info'">
                      {{ w.warningType }}
                    </el-tag>
                    <span v-if="w.triggerCount > 1" class="atlas-pill atlas-pill--danger cell-numeric">
                      持续越限 ×{{ w.triggerCount }}
                    </span>
                    <span class="feed-time cell-numeric">{{ formatTime(w.lastTriggerTime || w.createTime) }}</span>
                  </div>
                  <p class="feed-desc">{{ w.warningContent }}</p>
                </li>
              </ul>
              <p v-else class="panel-muted">本水库近期无预警记录。</p>
            </div>
          </div>

          <div v-if="canManage && overview" class="evidence-panel" v-loading="overviewLoading">
            <header class="panel-head">
              <h3 class="panel-title">全系统设施状态</h3>
              <el-button link type="primary" size="small" @click="router.push('/equipment')">设施台账</el-button>
            </header>
            <div class="panel-body eq-pill-row">
              <span
                v-for="item in equipmentSummaryList"
                :key="item.label"
                class="atlas-pill"
                :class="`atlas-pill--${item.tone}`"
              >
                <i class="atlas-pill-dot" aria-hidden="true" />
                {{ item.label }} <b class="cell-numeric">{{ item.count }}</b>
              </span>
            </div>
          </div>
        </aside>

        <button
          v-else-if="!inspectorOpen"
          type="button"
          class="expand-right-btn"
          title="展开右侧分析栏"
          @click="rightCollapsed = false"
        >
          <el-icon><Expand /></el-icon>
          <span>展开趋势与证据</span>
        </button>
      </section>

      <!-- 全部水库：双库并排对比视图 -->
      <section v-else-if="compareMode" class="compare-grid" aria-label="双库并排对比">
        <div v-for="idx in [0, 1]" :key="idx" class="compare-card" v-loading="compareData[idx].loading">
          <header class="compare-card-head">
            <span class="compare-slot-label">对比水库 {{ idx === 0 ? 'A' : 'B' }}</span>
            <el-select
              v-model="compareIds[idx]"
              filterable
              size="small"
              placeholder="选择水库"
              style="width: 220px"
              @change="loadCompareSlot(idx)"
            >
              <el-option
                v-for="r in workspace.reservoirs"
                :key="r.id"
                :label="r.reservoirName"
                :value="r.id"
              />
            </el-select>
          </header>

          <template v-if="compareIds[idx] && workspace.reservoirMap[compareIds[idx]]">
            <dl class="kv-grid compare-kv">
              <div>
                <dt>最新实测水位</dt>
                <dd class="cell-numeric">
                  {{ compareData[idx].latest?.waterLevel != null ? `${compareData[idx].latest.waterLevel} m` : '暂无' }}
                </dd>
              </div>
              <div>
                <dt>最新时段雨量</dt>
                <dd class="cell-numeric">
                  {{ compareData[idx].latest?.rainfall != null ? `${compareData[idx].latest.rainfall} mm` : '暂无' }}
                </dd>
              </div>
              <div>
                <dt>正常 / 警戒 / 保证水位</dt>
                <dd class="cell-numeric">
                  {{ workspace.reservoirMap[compareIds[idx]].normalWaterLevel ?? '—' }} /
                  {{ workspace.reservoirMap[compareIds[idx]].warningWaterLevel ?? '—' }} /
                  {{ workspace.reservoirMap[compareIds[idx]].guaranteeWaterLevel ?? '—' }} m
                </dd>
              </div>
              <div>
                <dt>未处理预警</dt>
                <dd class="cell-numeric">{{ compareData[idx].warningCount }} 条</dd>
              </div>
              <div>
                <dt>趋势评估</dt>
                <dd>
                  <template v-if="compareData[idx].trend?.estimable">
                    {{ TREND_RISK_LEVEL_TEXT[compareData[idx].trend.riskLevel] || compareData[idx].trend.riskLevel }}
                    （6h 外推 {{ compareData[idx].trend.forecastWaterLevel }} m）
                  </template>
                  <template v-else>{{ compareData[idx].trend?.reasonText || '暂不可估计' }}</template>
                </dd>
              </div>
              <div>
                <dt>最近监测时刻</dt>
                <dd class="cell-numeric">
                  {{ compareData[idx].latest?.monitorTime ? formatTime(compareData[idx].latest.monitorTime) : '—' }}
                </dd>
              </div>
            </dl>
            <div class="compare-card-foot">
              <el-button link type="primary" @click="focusReservoir(compareIds[idx])">
                进入该水库结构图志
              </el-button>
            </div>
          </template>
        </div>
      </section>

      <!-- 全部水库：水库图志索引 -->
      <section v-else class="reservoir-index-section" aria-label="全部水库索引">
        <div class="section-bar">
          <h2 class="section-title">辖区水库</h2>
        </div>

        <div v-if="workspace.reservoirs.length" class="reservoir-index-grid">
          <button
            v-for="r in workspace.reservoirs"
            :key="r.id"
            type="button"
            class="reservoir-card"
            @click="focusReservoir(r.id)"
          >
            <div class="reservoir-card-head">
              <strong class="reservoir-card-name">{{ r.reservoirName }}</strong>
              <span class="reservoir-card-code cell-numeric">#{{ r.id }}</span>
            </div>
            <p class="reservoir-card-loc">{{ r.location || '未填写地理位置' }}</p>
            <div class="reservoir-card-metrics">
              <span>正常 <b class="cell-numeric">{{ r.normalWaterLevel ?? '—' }}</b> m</span>
              <span>警戒 <b class="cell-numeric">{{ r.warningWaterLevel ?? '—' }}</b> m</span>
              <span>保证 <b class="cell-numeric">{{ r.guaranteeWaterLevel ?? '—' }}</b> m</span>
              <span>库容 <b class="cell-numeric">{{ r.designedCapacity ?? '—' }}</b> 万m³</span>
            </div>
          </button>
        </div>
        <div v-else class="panel-muted">暂无水库档案，请先在水库管理中创建水库。</div>

        <!-- 管理员全系统设备分布简报 -->
        <div v-if="canManage && overview" class="system-strip" v-loading="overviewLoading">
          <span class="system-strip-label">全系统台账概况</span>
          <span>水库 <b class="cell-numeric">{{ overview.reservoirCount ?? workspace.reservoirs.length }}</b> 座</span>
          <span>监测记录 <b class="cell-numeric">{{ overview.monitorDataCount ?? 0 }}</b> 条</span>
          <span
            v-for="item in equipmentSummaryList"
            :key="item.label"
            class="atlas-pill"
            :class="`atlas-pill--${item.tone}`"
          >
            <i class="atlas-pill-dot" aria-hidden="true" />
            设备{{ item.label }} <b class="cell-numeric">{{ item.count }}</b>
          </span>
        </div>
      </section>
    </div>

    <!-- 右侧可复用 ObjectInspector：分区探查（权威检查项 vs 文本匹配严格分层）或预警简览 -->
    <ObjectInspector
      v-model="inspectorOpen"
      :title="inspectorMode === 'zone' ? `工程分区：${activeZone}` : '本库未处理预警'"
      :subtitle="currentReservoir?.reservoirName || ''"
      :badge="inspectorMode === 'zone' ? '分区探查' : `${unprocessedForReservoir} 条待处置`"
      :badge-tone="inspectorMode === 'zone' ? 'teal' : 'danger'"
      :loading="zoneInspectorLoading"
      @close="handleInspectorClose"
    >
      <template v-if="inspectorMode === 'zone'">
        <!-- 第一层：按检查项分类匹配 -->
        <div class="wo-section">
          <div class="wo-section-title">分区巡检记录</div>
          <template v-if="zoneAuthInspections.length">
            <div v-for="insp in zoneAuthInspections" :key="insp.id" class="zone-record">
              <div class="zone-record-head">
                <span class="cell-numeric">{{ formatTime(insp.inspectionTime) }}</span>
                <span
                  class="atlas-pill"
                  :class="insp.status === '异常' ? 'atlas-pill--danger' : insp.status === '无法检查' ? 'atlas-pill--attention' : 'atlas-pill--success'"
                >
                  {{ insp.status }}
                </span>
              </div>
              <div v-for="it in insp.items" :key="it.id || it.itemType" class="zone-item-row">
                <span class="zone-item-name">{{ it.location || it.itemType }}</span>
                <span :class="it.result === '异常' ? 'spec-crit' : 'panel-muted'">{{ it.result }}</span>
              </div>
            </div>
          </template>
          <p v-else class="panel-muted">近期巡检明细中暂无该分区的检查项记录。</p>
        </div>

        <!-- 第二层：自由文本位置匹配 -->
        <div class="wo-section">
          <div class="wo-section-title">
            关联设施与隐患
            <span class="text-match-tag">位置匹配</span>
          </div>

          <div v-if="zoneTextHazards.length" class="zone-sublist">
            <div v-for="h in zoneTextHazards" :key="`hz-${h.id}`" class="zone-record">
              <div class="zone-record-head">
                <strong>{{ h.hazardTitle }}</strong>
                <el-tag size="small" :type="HAZARD_LEVEL_TAG[h.hazardLevel] || 'info'">{{ h.hazardLevel }}</el-tag>
              </div>
              <div class="zone-record-meta">位置：{{ h.location || '未填写' }} · {{ h.processStatus }}</div>
            </div>
          </div>

          <div v-if="zoneTextEquipments.length" class="zone-sublist">
            <div v-for="eq in zoneTextEquipments" :key="`eq-${eq.id}`" class="zone-record">
              <div class="zone-record-head">
                <strong>{{ eq.equipmentName }}</strong>
                <span class="atlas-pill" :class="eq.status === '故障' ? 'atlas-pill--danger' : 'atlas-pill--neutral'">
                  {{ eq.status }}
                </span>
              </div>
              <div class="zone-record-meta">位置：{{ eq.location || '未填写' }} · {{ eq.equipmentType || '—' }}</div>
            </div>
          </div>

          <p v-if="!zoneTextHazards.length && !zoneTextEquipments.length" class="panel-muted">
            暂无位置描述匹配该分区的设施或隐患。
          </p>
        </div>
      </template>

      <template v-else>
        <div v-if="recentWarnings.length" class="wo-section">
          <div v-for="w in recentWarnings" :key="w.id" class="zone-record">
            <div class="zone-record-head">
              <el-tag size="small" :type="WARNING_TYPE_TAG[w.warningType] || 'info'">{{ w.warningType }}</el-tag>
              <span class="cell-numeric panel-muted">{{ formatTime(w.lastTriggerTime || w.createTime) }}</span>
            </div>
            <p class="feed-desc">{{ w.warningContent }}</p>
            <div class="zone-record-meta">
              状态：{{ w.processStatus }}
              <template v-if="w.triggerCount > 1"> · 持续越限 ×{{ w.triggerCount }}</template>
            </div>
          </div>
        </div>
        <p v-else class="panel-muted">暂无预警记录。</p>
      </template>

      <template #footer>
        <el-button @click="inspectorOpen = false">关闭</el-button>
        <el-button
          v-if="inspectorMode === 'zone'"
          type="primary"
          @click="router.push('/inspection')"
        >
          前往巡检记录
        </el-button>
        <el-button v-else type="primary" @click="router.push('/warning')">
          前往预警处置
        </el-button>
      </template>
    </ObjectInspector>
  </div>
</template>

<style scoped>
.atlas-workspace {
  display: flex;
  align-items: stretch;
  min-height: calc(100vh - var(--atlas-topbar-height) - 40px);
  gap: 0;
}

.atlas-main-column {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--app-space-4);
}

.atlas-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-3);
}

.atlas-header-left {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--app-space-3);
}

.atlas-scope-title {
  font-size: var(--app-font-section);
  font-weight: 600;
  color: var(--atlas-ink);
}

.atlas-header-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-2);
}

/* ---- 角色驱动待办带 ---- */
.todo-band {
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.todo-summary-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: stretch;
  border-bottom: 1px solid var(--contour-line-light);
}

.todo-stat {
  flex: 1 1 130px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  padding: var(--app-space-3) var(--app-space-4);
  border: 0;
  border-right: 1px solid var(--contour-line-light);
  background: transparent;
  cursor: pointer;
  text-align: left;
  transition: background-color var(--app-duration-fast) var(--app-ease);
}

.todo-stat:last-child {
  border-right: 0;
}

.todo-stat:hover {
  background: var(--paper-subtle);
}

.todo-stat-label {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.todo-stat-val {
  font-size: 20px;
  font-weight: 600;
  line-height: 1.2;
  color: var(--atlas-ink-faint);
}

.todo-stat.is-critical .todo-stat-val {
  color: var(--status-critical);
}

.todo-stat.is-attention .todo-stat-val {
  color: var(--status-attention);
}

.todo-inspector-actions {
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
  padding: var(--app-space-3) var(--app-space-4);
}

.todo-urgent-list {
  display: flex;
  flex-direction: column;
}

.todo-row {
  display: flex;
  align-items: center;
  gap: var(--app-space-3);
  padding: 9px var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  cursor: pointer;
  font-size: var(--app-font-label);
  transition: background-color var(--app-duration-fast) var(--app-ease);
}

.todo-row:last-child {
  border-bottom: 0;
}

.todo-row:hover {
  background: var(--water-mist);
}

.todo-row-title {
  flex: 1;
  min-width: 0;
  font-weight: 500;
  color: var(--atlas-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.todo-row-meta {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  white-space: nowrap;
}

.todo-row-arrow {
  color: var(--atlas-ink-subtle);
}

.todo-calm,
.todo-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px var(--app-space-4);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

/* ---- 可调分栏主画布 ---- */
.atlas-split {
  display: flex;
  align-items: flex-start;
  gap: 0;
  min-width: 0;
}

.atlas-split-left {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: var(--app-space-3);
}

.atlas-split-right {
  flex: 1 1 0;
  min-width: 280px;
  display: flex;
  flex-direction: column;
  gap: var(--app-space-3);
}

.expand-right-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-left: var(--app-space-3);
  padding: 8px 12px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-md);
  background: var(--paper-surface);
  color: var(--basin-green);
  font-size: var(--app-font-caption);
  cursor: pointer;
  white-space: nowrap;
}

.spec-strip {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(136px, 1fr));
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.spec-item {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 10px var(--app-space-4);
  border-right: 1px solid var(--contour-line-light);
}

.spec-item:last-child {
  border-right: 0;
}

.spec-item span {
  font-size: 11px;
  color: var(--atlas-ink-muted);
}

.spec-item b {
  font-size: var(--app-font-body);
  font-weight: 600;
  color: var(--atlas-ink);
}

.spec-warn {
  color: var(--status-attention-text) !important;
}

.spec-crit {
  color: var(--status-danger-text) !important;
}

/* ---- 右侧证据面板 ---- */
.evidence-panel {
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.panel-title {
  margin: 0;
  font-size: var(--app-font-body);
  font-weight: 600;
  color: var(--atlas-ink);
}

.panel-collapse-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border: 1px solid transparent;
  border-radius: var(--app-radius-sm);
  background: transparent;
  color: var(--atlas-ink-muted);
  cursor: pointer;
}

.panel-collapse-btn:hover {
  background: var(--water-mist);
  color: var(--atlas-ink);
}

.panel-body {
  padding: var(--app-space-3) var(--app-space-4);
}

.panel-muted {
  margin: 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  line-height: 1.55;
}

.trend-headline {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2);
  margin-bottom: var(--app-space-3);
}

.trend-strategy {
  font-size: 11px;
  color: var(--atlas-ink-muted);
}

.kv-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px var(--app-space-3);
  margin: 0;
}

.kv-grid dt {
  font-size: 11px;
  color: var(--atlas-ink-muted);
  margin-bottom: 2px;
}

.kv-grid dd {
  margin: 0;
  font-size: var(--app-font-label);
  font-weight: 600;
  color: var(--atlas-ink);
}

.compact-feed {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: var(--app-space-3);
}

.feed-item {
  padding-bottom: var(--app-space-2);
  border-bottom: 1px solid var(--contour-line-light);
}

.feed-item:last-child {
  padding-bottom: 0;
  border-bottom: 0;
}

.feed-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-bottom: 4px;
}

.feed-time {
  margin-left: auto;
  font-size: 11px;
  color: var(--atlas-ink-subtle);
}

.feed-desc {
  margin: 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink);
  line-height: 1.5;
}

.eq-pill-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-2);
}

/* ---- 全部水库图志索引 & 双库对比 ---- */
.reservoir-index-section {
  display: flex;
  flex-direction: column;
  gap: var(--app-space-3);
}

.section-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--app-space-2);
}

.section-title {
  margin: 0;
  font-size: var(--app-font-section);
  font-weight: 600;
  color: var(--atlas-ink);
}

.section-hint {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.reservoir-index-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(290px, 1fr));
  gap: var(--app-space-3);
}

.reservoir-card {
  display: flex;
  flex-direction: column;
  gap: var(--app-space-2);
  padding: var(--app-space-4);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  background: var(--paper-surface);
  text-align: left;
  cursor: pointer;
  transition: border-color var(--app-duration-fast) var(--app-ease), background-color var(--app-duration-fast) var(--app-ease);
}

.reservoir-card:hover {
  border-color: var(--basin-green);
  background: var(--water-mist);
}

.reservoir-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2);
}

.reservoir-card-name {
  font-size: var(--app-font-section);
  font-weight: 600;
  color: var(--atlas-ink);
}

.reservoir-card-code {
  font-size: 11px;
  color: var(--atlas-ink-subtle);
}

.reservoir-card-loc {
  margin: 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.reservoir-card-metrics {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 14px;
  padding-top: var(--app-space-2);
  border-top: 1px solid var(--contour-line-light);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.reservoir-card-metrics b {
  color: var(--atlas-ink);
}

.system-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-3);
  padding: var(--app-space-3) var(--app-space-4);
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.system-strip-label {
  font-weight: 600;
  color: var(--atlas-ink);
}

.compare-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: var(--app-space-4);
}

.compare-card {
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  padding: var(--app-space-4);
  display: flex;
  flex-direction: column;
  gap: var(--app-space-3);
}

.compare-card-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2);
  padding-bottom: var(--app-space-3);
  border-bottom: 1px solid var(--contour-line-light);
}

.compare-slot-label {
  font-size: var(--app-font-body);
  font-weight: 600;
  color: var(--basin-green);
}

.compare-card-foot {
  padding-top: var(--app-space-2);
  border-top: 1px solid var(--contour-line-light);
  text-align: right;
}

/* ---- Inspector 内部分区记录 ---- */
.zone-record {
  padding: 10px 12px;
  border: 1px solid var(--contour-line-light);
  border-radius: var(--app-radius-md);
  background: var(--paper-subtle);
  margin-bottom: var(--app-space-2);
}

.zone-record-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2);
  font-size: var(--app-font-caption);
  margin-bottom: 6px;
}

.zone-item-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--app-font-caption);
  padding: 3px 0;
  border-top: 1px dashed var(--contour-line-light);
}

.zone-item-name {
  color: var(--atlas-ink);
}

.zone-record-meta {
  font-size: 11px;
  color: var(--atlas-ink-muted);
}

.text-match-tag {
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: var(--app-radius-sm);
  background: var(--status-attention-bg);
  color: var(--status-attention-text);
  font-size: 10px;
  font-weight: 500;
}

@media (max-width: 1120px) {
  .atlas-split {
    flex-direction: column;
    gap: var(--app-space-4);
  }

  .atlas-split-left,
  .atlas-split-right {
    flex: 1 1 auto !important;
    width: 100%;
    min-width: 0;
  }

  .atlas-splitter {
    display: none;
  }

  .compare-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 768px) {
  .todo-stat {
    flex: 1 1 50%;
    border-bottom: 1px solid var(--contour-line-light);
  }

  .todo-row {
    flex-wrap: wrap;
  }
}
</style>
