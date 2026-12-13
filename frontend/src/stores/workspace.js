import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { listReservoirs } from '@/api/reservoir'

const WORKSPACES_STORAGE_KEY = 'roms_atlas_saved_workspaces_v2'

function pad(n) {
  return String(n).padStart(2, '0')
}

export function formatApiDateTime(date) {
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

export function buildPresetRange(preset) {
  const end = new Date()
  const hoursMap = { '24h': 24, '7d': 24 * 7, '30d': 24 * 30 }
  const hours = hoursMap[preset] || 24 * 7
  const start = new Date(end.getTime() - hours * 3600 * 1000)
  return [formatApiDateTime(start), formatApiDateTime(end)]
}

function loadLocalWorkspaces() {
  try {
    const raw = localStorage.getItem(WORKSPACES_STORAGE_KEY)
    const parsed = raw ? JSON.parse(raw) : []
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}

export const useWorkspaceStore = defineStore('workspace', () => {
  // null 表示“全部水库”（DESIGN §4.2 一等公民选项）
  const reservoirId = ref(null)
  const reservoirs = ref([])
  const reservoirsLoading = ref(false)
  const reservoirsLoaded = ref(false)

  // 全局时间窗预设：all / 24h / 7d / 30d / custom（默认 all，确保历史演示与存量数据首屏可见）
  const timePreset = ref('all')
  const customTimeRange = ref(null)

  // 全局命令面板状态（Ctrl/Cmd + K）
  const commandPaletteOpen = ref(false)

  // 右侧可复用 Object Inspector 状态
  const inspector = ref({
    open: false,
    type: '', // 'zone' | 'warning' | 'hazard' | 'monitor' | 'inspection' | 'equipment' | 'reservoir' | 'custom'
    title: '',
    subtitle: '',
    payload: null,
  })

  // 本地保存的工作区视图预设（DERIVED_PRESENTATION，显式标注“本地保存视图”）
  const savedWorkspaces = ref(loadLocalWorkspaces())

  const reservoirMap = computed(() => {
    const map = {}
    for (const r of reservoirs.value) {
      map[r.id] = r
    }
    return map
  })

  const currentReservoir = computed(() =>
    reservoirId.value != null ? reservoirMap.value[reservoirId.value] || null : null,
  )

  const timeRange = computed(() => {
    if (timePreset.value === 'all') return []
    if (timePreset.value === 'custom' && Array.isArray(customTimeRange.value) && customTimeRange.value.length === 2) {
      return customTimeRange.value
    }
    return buildPresetRange(timePreset.value)
  })

  async function ensureReservoirs(force = false) {
    if (reservoirsLoaded.value && !force) return reservoirs.value
    reservoirsLoading.value = true
    try {
      const page = await listReservoirs({ current: 1, size: 100 })
      reservoirs.value = page?.records || []
      reservoirsLoaded.value = true
      // 若当前选中的水库已被删除，自动回到“全部水库”
      if (reservoirId.value != null && !reservoirMap.value[reservoirId.value]) {
        reservoirId.value = null
      }
      return reservoirs.value
    } finally {
      reservoirsLoading.value = false
    }
  }

  function setReservoirId(id) {
    reservoirId.value = id == null || id === '' ? null : Number(id)
    // 切换水库范围时自动清理过期 Inspector 上下文（DESIGN §5）
    closeInspector()
  }

  function setTimePreset(preset) {
    timePreset.value = preset
    if (preset !== 'custom') {
      customTimeRange.value = null
    }
  }

  function setCustomTimeRange(range) {
    if (Array.isArray(range) && range.length === 2) {
      timePreset.value = 'custom'
      customTimeRange.value = range
    } else {
      timePreset.value = '7d'
      customTimeRange.value = null
    }
  }

  function openInspector({ type, title, subtitle = '', payload = null }) {
    inspector.value = { open: true, type, title, subtitle, payload }
  }

  function closeInspector() {
    inspector.value = { open: false, type: '', title: '', subtitle: '', payload: null }
  }

  function saveWorkspacePreset(name, config) {
    const trimmed = String(name || '').trim()
    if (!trimmed) return
    const next = savedWorkspaces.value.filter((item) => item.name !== trimmed)
    next.unshift({ name: trimmed, updatedAt: new Date().toISOString(), config })
    savedWorkspaces.value = next.slice(0, 8)
    try {
      localStorage.setItem(WORKSPACES_STORAGE_KEY, JSON.stringify(savedWorkspaces.value))
    } catch {
      // 存储配额不足时保持内存态可用
    }
  }

  function removeWorkspacePreset(name) {
    savedWorkspaces.value = savedWorkspaces.value.filter((item) => item.name !== name)
    try {
      localStorage.setItem(WORKSPACES_STORAGE_KEY, JSON.stringify(savedWorkspaces.value))
    } catch {
      // ignore
    }
  }

  function nameOf(id) {
    return reservoirMap.value[id]?.reservoirName || (id != null ? `#${id}` : '全部水库')
  }

  /** 登出或角色切换时清理全部跨页上下文，防止越权残留 */
  function resetForSessionChange() {
    reservoirId.value = null
    reservoirs.value = []
    reservoirsLoaded.value = false
    commandPaletteOpen.value = false
    closeInspector()
  }

  return {
    reservoirId,
    reservoirs,
    reservoirsLoading,
    reservoirsLoaded,
    reservoirMap,
    currentReservoir,
    timePreset,
    customTimeRange,
    timeRange,
    commandPaletteOpen,
    inspector,
    savedWorkspaces,
    ensureReservoirs,
    setReservoirId,
    setTimePreset,
    setCustomTimeRange,
    openInspector,
    closeInspector,
    saveWorkspacePreset,
    removeWorkspacePreset,
    nameOf,
    resetForSessionChange,
  }
})
