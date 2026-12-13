<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { Search } from '@element-plus/icons-vue'
import { usePermission } from '@/composables/usePermission'
import { useWorkspaceStore } from '@/stores/workspace'

const router = useRouter()
const { canManage, isAdmin } = usePermission()
const workspace = useWorkspaceStore()

const keyword = ref('')
const activeIndex = ref(0)
const inputRef = ref(null)
let previouslyFocused = null

const allItems = computed(() => {
  const nav = [
    { group: '工作区导航', label: '水库图志 · 观测台', hint: '/dashboard', icon: 'Compass', run: () => router.push('/dashboard') },
    { group: '工作区导航', label: '水库图志 · 水库档案', hint: '/reservoir', icon: 'OfficeBuilding', run: () => router.push('/reservoir') },
    { group: '工作区导航', label: '水情观测 · 监测与趋势', hint: '/monitor', icon: 'TrendCharts', run: () => router.push('/monitor') },
    { group: '工作区导航', label: '风险处置 · 预警队列', hint: '/warning', icon: 'Bell', run: () => router.push('/warning') },
    { group: '工作区导航', label: '风险处置 · 隐患闭环', hint: '/hazard', icon: 'WarnTriangleFilled', run: () => router.push('/hazard') },
    { group: '工作区导航', label: '巡维台账 · 设备档案', hint: '/equipment', icon: 'Cpu', run: () => router.push('/equipment') },
    { group: '工作区导航', label: '巡维台账 · 日常巡检', hint: '/inspection', icon: 'Notebook', run: () => router.push('/inspection') },
    { group: '工作区导航', label: '研判日志 · AI 报告与问答', hint: '/ai-report', icon: 'DataAnalysis', run: () => router.push('/ai-report') },
  ]
  if (canManage.value) {
    nav.push({ group: '工作区导航', label: '研判日志 · 系统操作审计', hint: '/logs', icon: 'Document', run: () => router.push('/logs') })
  }
  if (isAdmin.value) {
    nav.push({ group: '系统治理', label: '用户与角色管理', hint: '/user', icon: 'User', run: () => router.push('/user') })
  }

  const actions = [
    { group: '快捷动作', label: '登记巡检记录', hint: '跳转巡检页', icon: 'Plus', run: () => router.push({ path: '/inspection', query: { action: 'create' } }) },
    { group: '快捷动作', label: '上报安全隐患', hint: '跳转隐患页', icon: 'Plus', run: () => router.push({ path: '/hazard', query: { action: 'create' } }) },
  ]
  if (canManage.value) {
    actions.unshift({
      group: '快捷动作',
      label: '录入监测数据',
      hint: '跳转水情观测',
      icon: 'Plus',
      run: () => router.push({ path: '/monitor', query: { action: 'create' } }),
    })
    actions.push({
      group: '快捷动作',
      label: '生成 AI 周期运行报告',
      hint: '跳转研判日志',
      icon: 'DataAnalysis',
      run: () => router.push('/ai-report'),
    })
  }

  const scopes = [
    {
      group: '切换水库范围',
      label: '全部水库（全局汇总）',
      hint: workspace.reservoirId == null ? '当前' : '切换',
      icon: 'Grid',
      run: () => workspace.setReservoirId(null),
    },
    ...workspace.reservoirs.map((r) => ({
      group: '切换水库范围',
      label: r.reservoirName,
      hint: workspace.reservoirId === r.id ? '当前' : (r.location || `水库 #${r.id}`),
      icon: 'Location',
      run: () => workspace.setReservoirId(r.id),
    })),
  ]

  return [...nav, ...actions, ...scopes]
})

const filteredItems = computed(() => {
  const q = keyword.value.trim().toLowerCase()
  if (!q) return allItems.value
  return allItems.value.filter(
    (item) => item.label.toLowerCase().includes(q) || item.hint.toLowerCase().includes(q) || item.group.includes(q),
  )
})

const groupedItems = computed(() => {
  const map = new Map()
  filteredItems.value.forEach((item, flatIndex) => {
    if (!map.has(item.group)) map.set(item.group, [])
    map.get(item.group).push({ ...item, flatIndex })
  })
  return Array.from(map.entries()).map(([group, items]) => ({ group, items }))
})

function close() {
  workspace.commandPaletteOpen = false
}

function executeItem(item) {
  close()
  item?.run?.()
}

function onGlobalKeydown(event) {
  if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    workspace.commandPaletteOpen = !workspace.commandPaletteOpen
  }
}

function onPaletteKeydown(event) {
  const len = filteredItems.value.length
  if (event.key === 'Escape') {
    event.preventDefault()
    close()
    return
  }
  if (!len) return
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    activeIndex.value = (activeIndex.value + 1) % len
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    activeIndex.value = (activeIndex.value - 1 + len) % len
  } else if (event.key === 'Enter') {
    event.preventDefault()
    executeItem(filteredItems.value[activeIndex.value])
  }
}

watch(
  () => workspace.commandPaletteOpen,
  async (open) => {
    if (open) {
      previouslyFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null
      keyword.value = ''
      activeIndex.value = 0
      workspace.ensureReservoirs()
      await nextTick()
      inputRef.value?.focus?.()
    } else if (previouslyFocused && typeof previouslyFocused.focus === 'function') {
      previouslyFocused.focus({ preventScroll: true })
      previouslyFocused = null
    }
  },
)

watch(keyword, () => {
  activeIndex.value = 0
})

onMounted(() => {
  window.addEventListener('keydown', onGlobalKeydown)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onGlobalKeydown)
})
</script>

<template>
  <teleport to="body">
    <div
      v-if="workspace.commandPaletteOpen"
      class="palette-scrim"
      role="dialog"
      aria-modal="true"
      aria-label="全局命令面板"
      @mousedown.self="close"
      @keydown="onPaletteKeydown"
    >
      <div class="palette-box">
        <div class="palette-search">
          <el-icon class="palette-search-icon"><Search /></el-icon>
          <input
            ref="inputRef"
            v-model="keyword"
            type="text"
            class="palette-input"
            placeholder="搜索工作区、水库范围或快捷操作…"
            aria-label="搜索命令"
          />
          <kbd class="palette-kbd">Esc</kbd>
        </div>

        <div class="palette-list" role="listbox">
          <template v-if="groupedItems.length">
            <div v-for="section in groupedItems" :key="section.group" class="palette-group">
              <div class="palette-group-title">{{ section.group }}</div>
              <button
                v-for="item in section.items"
                :key="`${section.group}-${item.label}`"
                type="button"
                role="option"
                :aria-selected="item.flatIndex === activeIndex"
                class="palette-item"
                :class="{ 'is-active': item.flatIndex === activeIndex }"
                @mouseenter="activeIndex = item.flatIndex"
                @click="executeItem(item)"
              >
                <el-icon class="palette-item-icon"><component :is="item.icon" /></el-icon>
                <span class="palette-item-label">{{ item.label }}</span>
                <span class="palette-item-hint">{{ item.hint }}</span>
              </button>
            </div>
          </template>
          <div v-else class="palette-empty">未找到匹配的工作区、水库或操作</div>
        </div>

        <footer class="palette-footer">
          <span>↑↓ 选择</span>
          <span>Enter 执行</span>
          <span>Esc 关闭</span>
        </footer>
      </div>
    </div>
  </teleport>
</template>

<style scoped>
.palette-scrim {
  position: fixed;
  inset: 0;
  z-index: 3000;
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding: 12vh var(--app-space-4) var(--app-space-4);
  background: rgba(23, 41, 35, 0.42);
}

.palette-box {
  width: min(560px, 100%);
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  box-shadow: var(--app-shadow-overlay);
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.palette-search {
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
  padding: var(--app-space-3) var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.palette-search-icon {
  color: var(--atlas-ink-muted);
  font-size: 16px;
}

.palette-input {
  flex: 1;
  border: 0;
  outline: none;
  background: transparent;
  font: inherit;
  font-size: 14px;
  color: var(--atlas-ink);
}

.palette-input::placeholder {
  color: var(--atlas-ink-faint);
}

.palette-kbd {
  padding: 2px 6px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-sm);
  background: var(--paper-surface);
  font-family: var(--app-font-mono);
  font-size: 11px;
  color: var(--atlas-ink-muted);
}

.palette-list {
  max-height: 380px;
  overflow-y: auto;
  padding: var(--app-space-2);
}

.palette-group + .palette-group {
  margin-top: var(--app-space-2);
  padding-top: var(--app-space-2);
  border-top: 1px solid var(--contour-line-light);
}

.palette-group-title {
  padding: var(--app-space-1) var(--app-space-2);
  font-size: var(--app-font-micro);
  font-weight: 600;
  color: var(--atlas-ink-muted);
}

.palette-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
  padding: var(--app-space-2) var(--app-space-3);
  border: 0;
  border-radius: var(--app-radius-sm);
  background: transparent;
  font: inherit;
  text-align: left;
  color: var(--atlas-ink-regular);
  cursor: pointer;
}

.palette-item.is-active {
  background: var(--water-mist);
  color: var(--atlas-ink);
}

.palette-item-icon {
  color: var(--water-teal-text);
  flex-shrink: 0;
}

.palette-item-label {
  flex: 1;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.palette-item-hint {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  flex-shrink: 0;
}

.palette-empty {
  padding: var(--app-space-6);
  text-align: center;
  color: var(--atlas-ink-muted);
}

.palette-footer {
  display: flex;
  gap: var(--app-space-4);
  padding: var(--app-space-2) var(--app-space-4);
  border-top: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
  font-size: var(--app-font-micro);
  color: var(--atlas-ink-muted);
}
</style>
