<script setup>
import { computed, ref, watch } from 'vue'
import { listWarnings } from '@/api/warning'
import { listInspections } from '@/api/inspection'
import { listHazards } from '@/api/hazard'
import { listEquipment, listMaintenances } from '@/api/equipment'
import { formatTime } from '@/utils/format'

const props = defineProps({
  reservoirId: { type: Number, default: null },
  timeRange: { type: Array, default: () => [] },
  monitorPoints: { type: Array, default: () => [] },
  visibleTracks: {
    type: Object,
    default: () => ({
      water: true,
      rainfall: true,
      warning: true,
      inspection: false,
      hazard: false,
      maintenance: false,
    }),
  },
})

const emit = defineEmits(['update:visibleTracks', 'select-event'])

const TRACK_META = [
  { key: 'water', label: '水位监测', symbol: 'line', color: '#2E746B', defaultOn: true },
  { key: 'rainfall', label: '雨量监测', symbol: 'bar', color: '#436275', defaultOn: true },
  { key: 'warning', label: '预警事件', symbol: 'triangle', color: '#B3433D', defaultOn: true },
  { key: 'inspection', label: '巡检记录', symbol: 'diamond', color: '#1F3D34', defaultOn: false },
  { key: 'hazard', label: '隐患处置', symbol: 'circle', color: '#AD6D2B', defaultOn: false },
  { key: 'maintenance', label: '设备维修', symbol: 'diamond', color: '#56645E', defaultOn: false },
]

const warnings = ref([])
const inspections = ref([])
const hazards = ref([])
const equipments = ref([])
const selectedEquipmentId = ref(null)
const maintenances = ref([])
const trackTotals = ref({
  warning: 0,
  inspection: 0,
  hazard: 0,
  maintenance: 0,
})
const loadingMap = ref({
  warning: false,
  inspection: false,
  hazard: false,
  maintenance: false,
})

const windowBounds = computed(() => {
  const [s, e] = props.timeRange || []
  const startMs = s ? new Date(String(s).replace(' ', 'T')).getTime() : NaN
  const endMs = e ? new Date(String(e).replace(' ', 'T')).getTime() : NaN
  if (Number.isFinite(startMs) && Number.isFinite(endMs) && endMs > startMs) {
    return { startMs, endMs }
  }
  // “全部时段”时自动按当前轨道真实记录的最早/最晚时间对齐标尺
  const allTimes = [
    ...(props.monitorPoints || []).map((p) => parseTimeMs(p.time || p.monitorTime)),
    ...warnings.value.map((w) => parseTimeMs(w.lastTriggerTime || w.createTime)),
    ...inspections.value.map((i) => parseTimeMs(i.inspectionTime || i.createTime)),
    ...hazards.value.map((h) => parseTimeMs(h.reportTime || h.createTime)),
    ...maintenances.value.map((m) => parseTimeMs(m.maintenanceTime || m.createTime)),
  ].filter((ms) => Number.isFinite(ms))
  if (allTimes.length >= 2) {
    const min = Math.min(...allTimes)
    const max = Math.max(...allTimes)
    if (max > min) {
      const pad = Math.max((max - min) * 0.04, 3600 * 1000)
      return { startMs: min - pad, endMs: max + pad }
    }
  }
  if (allTimes.length === 1) {
    return { startMs: allTimes[0] - 12 * 3600 * 1000, endMs: allTimes[0] + 12 * 3600 * 1000 }
  }
  const now = Date.now()
  return { startMs: now - 7 * 24 * 3600 * 1000, endMs: now }
})

const windowLabel = computed(() => {
  if (props.timeRange?.length === 2) {
    return `${formatTime(props.timeRange[0])} — ${formatTime(props.timeRange[1])}`
  }
  return '全部时段'
})

function parseTimeMs(val) {
  if (!val) return NaN
  return new Date(String(val).replace(' ', 'T')).getTime()
}

function posPercent(timeVal) {
  const ms = parseTimeMs(timeVal)
  if (!Number.isFinite(ms)) return null
  const { startMs, endMs } = windowBounds.value
  if (ms < startMs || ms > endMs) return null
  return Number((((ms - startMs) / (endMs - startMs)) * 100).toFixed(2))
}

function toggleTrack(key) {
  const next = { ...props.visibleTracks, [key]: !props.visibleTracks[key] }
  emit('update:visibleTracks', next)
}

async function fetchWarnings() {
  if (!props.visibleTracks.warning) return
  loadingMap.value.warning = true
  try {
    const [startTime, endTime] = props.timeRange || []
    const res = await listWarnings({
      current: 1,
      size: 50,
      reservoirId: props.reservoirId || undefined,
      startTime,
      endTime,
    })
    warnings.value = res?.records || []
    trackTotals.value.warning = res?.total ?? warnings.value.length
  } catch {
    warnings.value = []
    trackTotals.value.warning = 0
  } finally {
    loadingMap.value.warning = false
  }
}

async function fetchInspections() {
  if (!props.visibleTracks.inspection) return
  loadingMap.value.inspection = true
  try {
    const [startTime, endTime] = props.timeRange || []
    const res = await listInspections({
      current: 1,
      size: 50,
      reservoirId: props.reservoirId || undefined,
      startTime,
      endTime,
    })
    inspections.value = res?.records || []
    trackTotals.value.inspection = res?.total ?? inspections.value.length
  } catch {
    inspections.value = []
    trackTotals.value.inspection = 0
  } finally {
    loadingMap.value.inspection = false
  }
}

async function fetchHazards() {
  if (!props.visibleTracks.hazard) return
  loadingMap.value.hazard = true
  try {
    const res = await listHazards({
      current: 1,
      size: 50,
      reservoirId: props.reservoirId || undefined,
    })
    hazards.value = res?.records || []
    trackTotals.value.hazard = res?.total ?? hazards.value.length
  } catch {
    hazards.value = []
    trackTotals.value.hazard = 0
  } finally {
    loadingMap.value.hazard = false
  }
}

// 设备维修轨道遵循 DESIGN §3.2：默认关闭，按需先拉水库设备列表，再按所选单个设备（或首台设备）查询维修记录，绝不 N+1 轮询全库
async function fetchMaintenances() {
  if (!props.visibleTracks.maintenance) return
  loadingMap.value.maintenance = true
  try {
    const eqRes = await listEquipment({
      current: 1,
      size: 20,
      reservoirId: props.reservoirId || undefined,
    })
    equipments.value = eqRes?.records || []
    if (!equipments.value.length) {
      selectedEquipmentId.value = null
      maintenances.value = []
      return
    }
    if (!equipments.value.some((e) => e.id === selectedEquipmentId.value)) {
      selectedEquipmentId.value = equipments.value[0].id
    }
    const list = await listMaintenances(selectedEquipmentId.value)
    maintenances.value = Array.isArray(list) ? list : list?.records || []
    trackTotals.value.maintenance = Array.isArray(list) ? list.length : list?.total ?? maintenances.value.length
  } catch {
    maintenances.value = []
    trackTotals.value.maintenance = 0
  } finally {
    loadingMap.value.maintenance = false
  }
}

async function onEquipmentChange() {
  if (!selectedEquipmentId.value) {
    maintenances.value = []
    return
  }
  loadingMap.value.maintenance = true
  try {
    const list = await listMaintenances(selectedEquipmentId.value)
    maintenances.value = Array.isArray(list) ? list : list?.records || []
    trackTotals.value.maintenance = Array.isArray(list) ? list.length : list?.total ?? maintenances.value.length
  } catch {
    maintenances.value = []
    trackTotals.value.maintenance = 0
  } finally {
    loadingMap.value.maintenance = false
  }
}

watch(
  [() => props.reservoirId, () => props.timeRange, () => props.visibleTracks],
  () => {
    fetchWarnings()
    fetchInspections()
    fetchHazards()
    fetchMaintenances()
  },
  { immediate: true, deep: true },
)

const allWaterCandidates = computed(() =>
  (props.monitorPoints || [])
    .filter((p) => p.waterLevel != null)
    .map((p, idx) => ({
      id: p.id || `w-${idx}`,
      left: posPercent(p.time || p.monitorTime),
      time: p.time || p.monitorTime,
      label: `水位 ${p.waterLevel} m`,
      raw: p,
    }))
    .filter((m) => m.left != null),
)

const waterMarkers = computed(() => allWaterCandidates.value.slice(-40))

const allRainCandidates = computed(() =>
  (props.monitorPoints || [])
    .filter((p) => p.rainfall != null && Number(p.rainfall) > 0)
    .map((p, idx) => ({
      id: p.id || `r-${idx}`,
      left: posPercent(p.time || p.monitorTime),
      time: p.time || p.monitorTime,
      label: `雨量 ${p.rainfall} mm`,
      raw: p,
    }))
    .filter((m) => m.left != null),
)

const rainMarkers = computed(() => allRainCandidates.value.slice(-40))

const warningMarkers = computed(() =>
  warnings.value
    .map((w) => {
      // 遵循 DESIGN §3.2 诚实原则：只绘制真实 createTime / lastTriggerTime，绝不伪造中间触发点
      const anchor = w.lastTriggerTime || w.createTime
      const count = w.triggerCount && w.triggerCount > 1 ? ` ×${w.triggerCount}` : ''
      return {
        id: w.id,
        left: posPercent(anchor),
        time: anchor,
        label: `${w.warningType || '预警'}${count}（${w.processStatus || '未处理'}）`,
        isTrend: w.warningType === '水位趋势提示',
        triggerCount: w.triggerCount || 1,
        raw: w,
      }
    })
    .filter((m) => m.left != null),
)

const inspectionMarkers = computed(() =>
  inspections.value
    .map((item) => ({
      id: item.id,
      left: posPercent(item.inspectionTime || item.createTime),
      time: item.inspectionTime || item.createTime,
      label: `巡检 ${item.status || ''}`,
      abnormal: item.status === '异常',
      raw: item,
    }))
    .filter((m) => m.left != null),
)

const hazardMarkers = computed(() =>
  hazards.value
    .map((h) => ({
      id: h.id,
      left: posPercent(h.reportTime || h.createTime),
      time: h.reportTime || h.createTime,
      label: `${h.hazardTitle || '隐患'}（${h.processStatus || ''}）`,
      raw: h,
    }))
    .filter((m) => m.left != null),
)

const maintenanceMarkers = computed(() =>
  maintenances.value
    .map((m) => ({
      id: m.id,
      left: posPercent(m.maintenanceTime || m.createTime),
      time: m.maintenanceTime || m.createTime,
      label: `维修：${m.maintenanceContent || m.remark || ''}`,
      raw: m,
    }))
    .filter((m) => m.left != null),
)

function trackItems(key) {
  if (key === 'water') return waterMarkers.value
  if (key === 'rainfall') return rainMarkers.value
  if (key === 'warning') return warningMarkers.value
  if (key === 'inspection') return inspectionMarkers.value
  if (key === 'hazard') return hazardMarkers.value
  if (key === 'maintenance') return maintenanceMarkers.value
  return []
}

function trackTotal(key) {
  if (key === 'water') return allWaterCandidates.value.length
  if (key === 'rainfall') return allRainCandidates.value.length
  return trackTotals.value[key] ?? trackItems(key).length
}

function isTrackTruncated(key) {
  return trackTotal(key) > trackItems(key).length
}

const truncatedTrackNames = computed(() =>
  TRACK_META.filter((t) => props.visibleTracks[t.key] && isTrackTruncated(t.key)).map((t) => t.label),
)
</script>

<template>
  <section class="temporal-rail" aria-label="多轨同步事件时间轴">
    <header class="rail-header">
      <div class="rail-title-wrap">
        <h3 class="rail-title">事件时间轴</h3>
        <span class="rail-window cell-numeric">
          {{ windowLabel }}
        </span>
      </div>
      <div class="rail-toggles" role="group" aria-label="轨道开关">
        <button
          v-for="t in TRACK_META"
          :key="t.key"
          type="button"
          class="track-toggle"
          :class="{ 'is-on': visibleTracks[t.key] }"
          :aria-pressed="Boolean(visibleTracks[t.key])"
          @click="toggleTrack(t.key)"
        >
          <span class="track-dot" :style="{ background: t.color }" aria-hidden="true" />
          {{ t.label }}
        </button>
      </div>
    </header>

    <div v-if="truncatedTrackNames.length" class="rail-truncation-notice">
      <span>
        已截断：{{ truncatedTrackNames.join('、') }}（上限 40 点 / 50 条）
      </span>
    </div>

    <div class="rail-tracks">
      <template v-for="t in TRACK_META" :key="t.key">
        <div v-if="visibleTracks[t.key]" class="rail-row">
          <div class="rail-row-label">
            <span>{{ t.label }}</span>
            <span
              class="rail-row-count cell-numeric"
              :class="{ 'is-truncated': isTrackTruncated(t.key) }"
              :title="isTrackTruncated(t.key) ? `仅显示最新 ${trackItems(t.key).length} 条，共 ${trackTotal(t.key)} 条` : ''"
            >
              {{ isTrackTruncated(t.key) ? `${trackItems(t.key).length}/${trackTotal(t.key)}` : trackItems(t.key).length }}
            </span>
          </div>

          <div class="rail-row-lane" v-loading="loadingMap[t.key]">
            <div v-if="t.key === 'maintenance' && equipments.length" class="rail-eq-picker">
              <el-select
                v-model="selectedEquipmentId"
                size="small"
                placeholder="选择设备查看维修记录"
                style="width: 210px"
                @change="onEquipmentChange"
              >
                <el-option
                  v-for="eq in equipments"
                  :key="eq.id"
                  :label="`${eq.equipmentName}（${eq.status}）`"
                  :value="eq.id"
                />
              </el-select>
              <span class="rail-eq-hint">按单台设备按需加载，避免全库轮询</span>
            </div>

            <div class="lane-line" aria-hidden="true" />
            <span v-if="!trackItems(t.key).length && !loadingMap[t.key]" class="lane-empty">
              当前时段无记录
            </span>

            <button
              v-for="item in trackItems(t.key)"
              :key="item.id"
              type="button"
              class="lane-marker"
              :class="[
                `lane-marker--${t.symbol}`,
                {
                  'is-trend': item.isTrend,
                  'is-abnormal': item.abnormal,
                },
              ]"
              :style="{ left: `${item.left}%`, '--marker-color': item.isTrend ? '#AD6D2B' : t.color }"
              :title="`${formatTime(item.time)} · ${item.label}`"
              :aria-label="`${t.label} ${formatTime(item.time)} ${item.label}`"
              @click="emit('select-event', { track: t.key, item: item.raw, time: item.time, label: item.label })"
            >
              <span class="marker-shape" aria-hidden="true" />
              <span v-if="item.triggerCount > 1" class="marker-fold cell-numeric">×{{ item.triggerCount }}</span>
            </button>
          </div>
        </div>
      </template>
    </div>
  </section>
</template>

<style scoped>
.temporal-rail {
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.rail-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2);
  padding: var(--app-space-3) var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.rail-title-wrap {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--app-space-3);
}

.rail-title {
  margin: 0;
  font-size: var(--app-font-body);
  font-weight: 600;
  color: var(--atlas-ink);
}

.rail-window {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.rail-toggles {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.track-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 9px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-pill);
  background: var(--paper-surface);
  color: var(--atlas-ink-muted);
  font-size: 11px;
  cursor: pointer;
  transition: background-color var(--app-duration-fast) var(--app-ease), border-color var(--app-duration-fast) var(--app-ease);
}

.track-toggle.is-on {
  border-color: var(--basin-green);
  background: var(--water-mist);
  color: var(--atlas-ink);
  font-weight: 500;
}

.track-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}

.rail-tracks {
  display: flex;
  flex-direction: column;
}

.rail-row {
  display: grid;
  grid-template-columns: 148px 1fr;
  align-items: center;
  min-height: 38px;
  border-bottom: 1px solid var(--contour-line-light);
}

.rail-row:last-child {
  border-bottom: 0;
}

.rail-row-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2);
  padding: 6px var(--app-space-3) 6px var(--app-space-4);
  border-right: 1px solid var(--contour-line-light);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  background: var(--paper-subtle);
  height: 100%;
}

.rail-row-count {
  font-size: 11px;
  color: var(--atlas-ink-subtle);
}

.rail-row-count.is-truncated {
  padding: 0 5px;
  border-radius: var(--app-radius-pill);
  background: var(--status-attention-bg);
  color: var(--status-attention-text);
  font-weight: 600;
}

.rail-truncation-notice {
  padding: 6px var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--status-attention-bg);
  color: var(--status-attention-text);
  font-size: 11.5px;
}

.rail-row-lane {
  position: relative;
  min-height: 36px;
  padding: 4px 16px;
  display: flex;
  align-items: center;
}

.rail-eq-picker {
  position: relative;
  z-index: 3;
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
  margin-right: var(--app-space-3);
}

.rail-eq-hint {
  font-size: 11px;
  color: var(--atlas-ink-subtle);
}

.lane-line {
  position: absolute;
  left: 16px;
  right: 16px;
  top: 50%;
  height: 1px;
  background: var(--contour-line-light);
}

.lane-empty {
  position: relative;
  z-index: 1;
  font-size: 11px;
  color: var(--atlas-ink-subtle);
  background: var(--paper-surface);
  padding: 0 6px;
}

.lane-marker {
  position: absolute;
  top: 50%;
  transform: translate(-50%, -50%);
  z-index: 2;
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 3px;
  border: 0;
  background: transparent;
  cursor: pointer;
}

.lane-marker:hover .marker-shape {
  transform: scale(1.28);
}

.marker-shape {
  display: block;
  width: 9px;
  height: 9px;
  background: var(--marker-color, var(--basin-green));
  border: 1.5px solid var(--paper-surface);
  transition: transform var(--app-duration-fast) var(--app-ease);
}

.lane-marker--circle .marker-shape {
  border-radius: 50%;
}

.lane-marker--line .marker-shape {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}

.lane-marker--bar .marker-shape {
  width: 6px;
  height: 12px;
  border-radius: 1px;
}

.lane-marker--diamond .marker-shape {
  width: 8px;
  height: 8px;
  transform: rotate(45deg);
}

.lane-marker--diamond:hover .marker-shape {
  transform: rotate(45deg) scale(1.28);
}

.lane-marker--triangle .marker-shape {
  width: 0;
  height: 0;
  background: transparent;
  border-left: 5.5px solid transparent;
  border-right: 5.5px solid transparent;
  border-bottom: 10px solid var(--marker-color, #B3433D);
  border-top: 0;
}

.marker-fold {
  font-size: 10px;
  font-weight: 600;
  color: var(--status-danger-text);
  background: var(--status-danger-bg);
  padding: 0 4px;
  border-radius: var(--app-radius-pill);
}

@media (max-width: 768px) {
  .rail-row {
    grid-template-columns: 1fr;
  }

  .rail-row-label {
    border-right: 0;
    border-bottom: 1px solid var(--contour-line-light);
  }
}
</style>
