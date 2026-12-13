<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowDown, Expand, Search } from '@element-plus/icons-vue'
import { logout } from '@/api/auth'
import { ROLE_NAMES } from '@/constants/dict'
import { useMediaQuery } from '@/composables/useMediaQuery'
import { usePermission } from '@/composables/usePermission'
import { useUserStore } from '@/stores/user'
import { useWorkspaceStore } from '@/stores/workspace'
import AppMenu from './AppMenu.vue'
import CommandPalette from '@/components/CommandPalette.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const workspace = useWorkspaceStore()
const { canManage, isAdmin } = usePermission()

const compact = useMediaQuery('(max-width: 991px)')
const drawerVisible = ref(false)

// 五大核心工作模式 + 底部 ADMIN 治理入口（DESIGN.md §4.1）
const WORK_MODES = computed(() => {
  const modes = [
    {
      key: 'atlas',
      shortLabel: '图志',
      title: '水库图志',
      icon: 'Compass',
      defaultPath: '/dashboard',
      routes: [
        { path: '/dashboard', label: '观测台', icon: 'Compass' },
        { path: '/reservoir', label: '水库档案', icon: 'OfficeBuilding' },
      ],
    },
    {
      key: 'observe',
      shortLabel: '观测',
      title: '水情观测',
      icon: 'TrendCharts',
      defaultPath: '/monitor',
      routes: [{ path: '/monitor', label: '监测与趋势', icon: 'TrendCharts' }],
    },
    {
      key: 'response',
      shortLabel: '处置',
      title: '风险处置',
      icon: 'Bell',
      defaultPath: '/warning',
      routes: [
        { path: '/warning', label: '预警队列', icon: 'Bell' },
        { path: '/hazard', label: '隐患闭环', icon: 'WarnTriangleFilled' },
      ],
    },
    {
      key: 'maintain',
      shortLabel: '巡维',
      title: '巡维台账',
      icon: 'Notebook',
      defaultPath: '/equipment',
      routes: [
        { path: '/equipment', label: '设备档案', icon: 'Cpu' },
        { path: '/inspection', label: '日常巡检', icon: 'Notebook' },
      ],
    },
    {
      key: 'journal',
      shortLabel: '研判',
      title: '研判日志',
      icon: 'DataAnalysis',
      defaultPath: '/ai-report',
      routes: canManage.value
        ? [
            { path: '/ai-report', label: '报告与问答', icon: 'DataAnalysis' },
            { path: '/logs', label: '操作审计', icon: 'Document' },
          ]
        : [{ path: '/ai-report', label: '报告与问答', icon: 'DataAnalysis' }],
    },
  ]
  return modes
})

const drawerModes = computed(() => {
  const list = [...WORK_MODES.value]
  if (isAdmin.value) {
    list.push({
      key: 'system',
      shortLabel: '用户',
      title: '系统与账号',
      icon: 'User',
      defaultPath: '/user',
      routes: [{ path: '/user', label: '用户管理', icon: 'User' }],
    })
  }
  return list
})

const activeModeKey = computed(() => route.meta.mode || 'atlas')

const activeMode = computed(() =>
  drawerModes.value.find((m) => m.key === activeModeKey.value) || WORK_MODES.value[0],
)

const operatorName = computed(() => userStore.realName || userStore.userInfo?.username || '')
const operatorRoleLabel = computed(() => ROLE_NAMES[userStore.roleCode] || userStore.roleCode || '')
const showOperatorRole = computed(
  () => operatorRoleLabel.value && operatorRoleLabel.value !== operatorName.value,
)

const showTimePresets = computed(() =>
  ['/dashboard', '/monitor', '/warning', '/inspection'].includes(route.path),
)

const TIME_PRESETS = [
  { key: 'all', label: '全部' },
  { key: '24h', label: '24h' },
  { key: '7d', label: '7天' },
  { key: '30d', label: '30天' },
]

function selectMode(mode) {
  if (activeModeKey.value === mode.key) return
  router.push(mode.defaultPath)
}

function handleReservoirChange(value) {
  workspace.setReservoirId(value === '__ALL__' ? null : value)
}

const selectedReservoirModel = computed({
  get: () => (workspace.reservoirId == null ? '__ALL__' : workspace.reservoirId),
  set: (val) => handleReservoirChange(val),
})

watch(
  () => route.path,
  () => {
    drawerVisible.value = false
    workspace.closeInspector()
  },
)

watch(compact, () => {
  drawerVisible.value = false
})

onMounted(() => {
  workspace.ensureReservoirs()
})

async function handleCommand(command) {
  if (command !== 'logout') return
  try {
    await logout()
  } catch {
    // Token 过期时照常清理本地状态
  }
  workspace.resetForSessionChange()
  userStore.clear()
  ElMessage.success('已退出登录')
  router.push('/login')
}
</script>

<template>
  <div class="atlas-shell">
    <!-- 左侧 64px Instrument Rail（桌面端常驻） -->
    <aside v-if="!compact" class="instrument-rail" aria-label="工作模式导航">
      <button
        type="button"
        class="rail-brand"
        title="水库图志 · ROMS"
        aria-label="返回水库图志首页"
        @click="router.push('/dashboard')"
      >
        <svg class="rail-crest" viewBox="0 0 28 28" fill="none" aria-hidden="true">
          <path d="M4 20 L10 8 L18 8 L24 20" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
          <path d="M6 15.5 C9.5 14 12.5 17 16 15.5 C19.5 14 21 15.5 22 15.5" stroke="#A7D4CD" stroke-width="1.6" stroke-linecap="round" />
          <line x1="3" y1="22.5" x2="25" y2="22.5" stroke="currentColor" stroke-width="1.4" opacity="0.65" />
        </svg>
      </button>

      <nav class="rail-modes">
        <button
          v-for="mode in WORK_MODES"
          :key="mode.key"
          type="button"
          class="rail-btn"
          :class="{ 'is-active': activeModeKey === mode.key }"
          :aria-current="activeModeKey === mode.key ? 'page' : undefined"
          :title="mode.title"
          @click="selectMode(mode)"
        >
          <el-icon class="rail-btn-icon"><component :is="mode.icon" /></el-icon>
          <span class="rail-btn-label">{{ mode.shortLabel }}</span>
        </button>
      </nav>

      <div class="rail-utilities">
        <button
          v-if="isAdmin"
          type="button"
          class="rail-btn"
          :class="{ 'is-active': activeModeKey === 'system' }"
          :aria-current="activeModeKey === 'system' ? 'page' : undefined"
          title="用户与角色管理"
          @click="router.push('/user')"
        >
          <el-icon class="rail-btn-icon"><User /></el-icon>
          <span class="rail-btn-label">用户</span>
        </button>
        <button
          type="button"
          class="rail-btn"
          title="命令面板 (Ctrl+K)"
          aria-label="打开命令面板"
          @click="workspace.commandPaletteOpen = true"
        >
          <el-icon class="rail-btn-icon"><Search /></el-icon>
          <span class="rail-btn-label">命令</span>
        </button>
      </div>
    </aside>

    <!-- 窄屏导航抽屉 (<992px) -->
    <el-drawer
      v-else
      v-model="drawerVisible"
      direction="ltr"
      size="248px"
      :with-header="false"
      class="atlas-nav-drawer"
    >
      <div class="drawer-brand">
        <svg class="rail-crest" viewBox="0 0 28 28" fill="none" aria-hidden="true">
          <path d="M4 20 L10 8 L18 8 L24 20" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
          <path d="M6 15.5 C9.5 14 12.5 17 16 15.5 C19.5 14 21 15.5 22 15.5" stroke="#A7D4CD" stroke-width="1.6" stroke-linecap="round" />
        </svg>
        <div class="drawer-brand-text">
          <strong>ROMS 水库图志</strong>
          <span>运行观测工作台</span>
        </div>
      </div>
      <AppMenu :modes="drawerModes" @navigate="drawerVisible = false" />
    </el-drawer>

    <!-- 右侧主体：56px Global Context Bar + 主工作画布 -->
    <div class="atlas-body">
      <header class="context-bar">
        <div class="context-left">
          <el-button
            v-if="compact"
            text
            :icon="Expand"
            class="context-menu-btn"
            aria-label="打开导航菜单"
            @click="drawerVisible = true"
          />

          <h1 class="context-title">{{ activeMode.title }}</h1>

          <!-- 模式内二级视图分段切换，与 Vue Router 双向同步 -->
          <div v-if="activeMode.routes.length > 1" class="mode-switcher" role="tablist" aria-label="子视图切换">
            <button
              v-for="sub in activeMode.routes"
              :key="sub.path"
              type="button"
              role="tab"
              :aria-selected="route.path === sub.path"
              class="mode-tab"
              :class="{ 'is-active': route.path === sub.path }"
              @click="router.push(sub.path)"
            >
              {{ sub.label }}
            </button>
          </div>
        </div>

        <div class="context-right">
          <!-- 全局水库范围选择器：永远保留“全部水库”一等选项 -->
          <div class="context-scope">
            <el-select
              v-model="selectedReservoirModel"
              size="small"
              filterable
              class="scope-select"
              aria-label="水库范围"
            >
              <el-option value="__ALL__" label="全部水库" />
              <el-option
                v-for="r in workspace.reservoirs"
                :key="r.id"
                :value="r.id"
                :label="r.reservoirName"
              />
            </el-select>
          </div>

          <!-- 全局时间窗预设（在时间序列类工作区显示） -->
          <div v-if="showTimePresets && !compact" class="time-presets" role="group" aria-label="快捷时间范围">
            <button
              v-for="preset in TIME_PRESETS"
              :key="preset.key"
              type="button"
              class="time-pill"
              :class="{ 'is-active': workspace.timePreset === preset.key }"
              @click="workspace.setTimePreset(preset.key)"
            >
              {{ preset.label }}
            </button>
          </div>

          <!-- Ctrl/Cmd + K 命令面板触发钮 -->
          <button
            v-if="!compact"
            type="button"
            class="cmd-trigger"
            aria-label="打开全局命令面板"
            @click="workspace.commandPaletteOpen = true"
          >
            <el-icon><Search /></el-icon>
            <span>快速跳转</span>
            <kbd>Ctrl K</kbd>
          </button>

          <!-- 操作员身份与角色菜单（姓名与角色相同时去重） -->
          <el-dropdown @command="handleCommand">
            <button type="button" class="operator-btn">
              <span class="operator-name">{{ operatorName }}</span>
              <span v-if="showOperatorRole" class="operator-role">{{ operatorRoleLabel }}</span>
              <el-icon class="operator-caret"><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <main class="atlas-canvas">
        <router-view />
      </main>
    </div>

    <CommandPalette />
  </div>
</template>

<style scoped>
.atlas-shell {
  display: flex;
  height: 100%;
  width: 100%;
  overflow: hidden;
  background: var(--stone-canvas);
}

/* ---- 64px Instrument Rail ---- */
.instrument-rail {
  width: var(--atlas-rail-width);
  flex: 0 0 var(--atlas-rail-width);
  height: 100%;
  background: var(--atlas-rail-bg);
  color: var(--atlas-rail-text);
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: var(--app-space-2) 0 var(--app-space-3);
  box-sizing: border-box;
  border-right: 1px solid var(--atlas-rail-divider);
  z-index: 30;
}

.rail-brand {
  width: 40px;
  height: 40px;
  margin-bottom: var(--app-space-3);
  border: 1px solid rgba(255, 255, 255, 0.16);
  border-radius: 4px;
  background: rgba(255, 255, 255, 0.06);
  color: #FFFFFF;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: background-color var(--app-duration-fast) var(--app-ease);
}

.rail-brand:hover {
  background: rgba(255, 255, 255, 0.12);
}

.rail-brand:focus-visible,
.rail-btn:focus-visible {
  outline: none;
  box-shadow: var(--app-focus-ring-dark);
}

.rail-crest {
  width: 24px;
  height: 24px;
}

.rail-modes {
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
  align-items: center;
  flex: 1 1 auto;
}

.rail-utilities {
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
  align-items: center;
  padding-top: var(--app-space-3);
  border-top: 1px solid var(--atlas-rail-divider);
}

.rail-btn {
  position: relative;
  width: 52px;
  height: 48px;
  border: 0;
  border-radius: var(--app-radius-md);
  background: transparent;
  color: var(--atlas-rail-text);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 3px;
  cursor: pointer;
  font: inherit;
  transition:
    background-color var(--app-duration-fast) var(--app-ease),
    color var(--app-duration-fast) var(--app-ease);
}

.rail-btn:hover {
  background: var(--atlas-rail-hover);
  color: var(--atlas-rail-text-active);
}

.rail-btn.is-active {
  background: var(--atlas-rail-active-bg);
  color: var(--atlas-rail-text-active);
}

.rail-btn.is-active::before {
  content: '';
  position: absolute;
  left: -6px;
  top: 8px;
  bottom: 8px;
  width: 3px;
  border-radius: 0 2px 2px 0;
  background: var(--atlas-rail-accent);
}

.rail-btn-icon {
  font-size: 18px;
}

.rail-btn-label {
  font-size: 11px;
  line-height: 1;
  font-weight: 500;
}

.rail-btn.is-active .rail-btn-label {
  font-weight: 600;
}

/* ---- 窄屏抽屉品牌头 ---- */
.drawer-brand {
  display: flex;
  align-items: center;
  gap: var(--app-space-3);
  padding: var(--app-space-4);
  color: #FFFFFF;
  border-bottom: 1px solid var(--atlas-rail-divider);
}

.drawer-brand-text {
  display: flex;
  flex-direction: column;
  line-height: 1.25;
}

.drawer-brand-text strong {
  font-size: 14px;
}

.drawer-brand-text span {
  font-size: 11px;
  color: var(--atlas-rail-text);
}

/* ---- 右侧主体 + 56px Global Context Bar ---- */
.atlas-body {
  flex: 1 1 auto;
  min-width: 0;
  height: 100%;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.context-bar {
  height: var(--atlas-context-height);
  flex: 0 0 var(--atlas-context-height);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-3);
  padding: 0 var(--app-space-5);
  background: var(--paper-surface);
  border-bottom: 1px solid var(--contour-line);
  z-index: 20;
}

.context-left {
  display: flex;
  align-items: center;
  gap: var(--app-space-3);
  min-width: 0;
}

.context-menu-btn {
  padding: 6px;
}

.context-title {
  margin: 0;
  font-size: var(--app-font-headline);
  font-weight: 600;
  color: var(--atlas-ink);
  white-space: nowrap;
}

.mode-switcher {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  border: 1px solid var(--contour-line);
  border-radius: 4px;
  background: var(--paper-subtle);
}

.mode-tab {
  border: 0;
  background: transparent;
  padding: 3px 10px;
  border-radius: 2px;
  font: inherit;
  font-size: var(--app-font-label);
  font-weight: 500;
  color: var(--atlas-ink-muted);
  cursor: pointer;
  white-space: nowrap;
  transition: background-color var(--app-duration-fast) var(--app-ease), color var(--app-duration-fast) var(--app-ease);
}

.mode-tab:hover {
  color: var(--atlas-ink);
}

.mode-tab.is-active {
  background: var(--paper-surface);
  color: var(--atlas-ink);
  font-weight: 600;
  box-shadow: 0 1px 0 rgba(19, 32, 28, 0.06);
}

.context-right {
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
  flex-shrink: 0;
}

.scope-select {
  width: 152px;
}

.time-presets {
  display: inline-flex;
  align-items: center;
  gap: 1px;
  padding: 2px;
  border: 1px solid var(--contour-line);
  border-radius: 4px;
  background: var(--paper-subtle);
}

.time-pill {
  border: 0;
  background: transparent;
  padding: 3px 8px;
  border-radius: 2px;
  font: inherit;
  font-size: 11px;
  font-weight: 500;
  color: var(--atlas-ink-muted);
  cursor: pointer;
  white-space: nowrap;
}

.time-pill.is-active {
  background: var(--paper-surface);
  color: var(--basin-green);
  font-weight: 600;
  box-shadow: 0 1px 0 rgba(19, 32, 28, 0.06);
}

.cmd-trigger {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 10px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-sm);
  background: var(--paper-subtle);
  color: var(--atlas-ink-muted);
  font: inherit;
  font-size: var(--app-font-label);
  cursor: pointer;
  white-space: nowrap;
}

.cmd-trigger:hover {
  border-color: var(--water-teal);
  color: var(--atlas-ink);
}

.cmd-trigger kbd {
  padding: 1px 5px;
  border: 1px solid var(--contour-line);
  border-radius: 3px;
  background: var(--paper-surface);
  font-family: var(--app-font-mono);
  font-size: 10px;
  color: var(--atlas-ink-muted);
}

.operator-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 10px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-sm);
  background: var(--paper-surface);
  color: var(--atlas-ink-regular);
  font: inherit;
  font-size: var(--app-font-label);
  cursor: pointer;
}

.operator-btn:hover {
  border-color: var(--basin-green);
}

.operator-name {
  max-width: 10ch;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 500;
  color: var(--atlas-ink);
}

.operator-role {
  padding: 1px 7px;
  border-radius: var(--app-radius-pill);
  background: var(--paper-subtle);
  color: var(--atlas-ink-muted);
  font-size: 11px;
}

.operator-caret {
  color: var(--atlas-ink-faint);
}

.atlas-canvas {
  flex: 1 1 auto;
  min-width: 0;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  padding: var(--app-space-4);
}

@media (max-width: 1180px) {
  .context-bar {
    padding: 0 var(--app-space-3);
    gap: var(--app-space-2);
  }
  .context-title {
    font-size: 16px;
  }
  .scope-select {
    width: 132px;
  }
  .cmd-trigger span {
    display: none;
  }
  .operator-role {
    display: none;
  }
}

@media (max-width: 991px) {
  .context-bar {
    height: auto;
    min-height: var(--atlas-context-height);
    flex-wrap: wrap;
    padding: var(--app-space-2) var(--app-space-3);
  }
  .context-title {
    font-size: 16px;
  }
  .scope-select {
    width: 132px;
  }
  .operator-role {
    display: none;
  }
  .atlas-canvas {
    padding: var(--app-space-3);
  }
}
</style>

<style>
.atlas-nav-drawer .el-drawer__body {
  padding: 0;
  background: var(--atlas-rail-bg);
}
</style>
