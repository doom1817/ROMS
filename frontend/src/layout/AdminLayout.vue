<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowDown, Expand } from '@element-plus/icons-vue'
import { logout } from '@/api/auth'
import { ROLE_NAMES } from '@/constants/dict'
import { useMediaQuery } from '@/composables/useMediaQuery'
import { useUserStore } from '@/stores/user'
import AppMenu from './AppMenu.vue'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

// 断点与 tokens.css 的 --app-breakpoint-compact（992px）保持一致。
// 窄屏不再挤压内容区，而是把侧栏收进抽屉，顶栏留出开关。
const compact = useMediaQuery('(max-width: 991px)')
const drawerVisible = ref(false)

// 完整路由表；导航按 DESIGN.md §5 四个水业务域 + 系统组分组成，
// 角色过滤保持既有权限（用户管理仅 ADMIN）。
const ALL_ROUTES = [
  { path: '/dashboard', title: '运行态势', icon: 'Odometer' },
  { path: '/reservoir', title: '水库管理', icon: 'OfficeBuilding' },
  { path: '/monitor', title: '监测数据', icon: 'TrendCharts' },
  { path: '/equipment', title: '设备管理', icon: 'Cpu' },
  { path: '/inspection', title: '巡检管理', icon: 'Notebook' },
  { path: '/hazard', title: '隐患管理', icon: 'WarnTriangleFilled' },
  { path: '/warning', title: '预警管理', icon: 'Bell' },
  { path: '/ai-report', title: 'AI 报告', icon: 'MagicStick' },
  { path: '/user', title: '用户管理', icon: 'User', roles: ['ADMIN'] },
]

// 域 → 成员路径；顺序与路由一致，便于菜单权限与顺序稳定。
const DOMAIN_GROUPS = [
  {
    domain: 'TELEMETRY',
    label: '实时测控',
    items: ['/dashboard', '/monitor'],
  },
  {
    domain: 'INFRASTRUCTURE',
    label: '枢纽资产',
    items: ['/reservoir', '/equipment'],
  },
  {
    domain: 'OPERATIONS',
    label: '运维防汛',
    items: ['/inspection', '/hazard', '/warning'],
  },
  {
    domain: 'INTELLIGENCE',
    label: '决策辅助',
    items: ['/ai-report'],
  },
  {
    domain: 'SYSTEM',
    label: '系统',
    items: ['/user'],
  },
]

// 当前路由所属域，供顶栏 eyebrow 回显（DESIGN.md §5 顶栏水江青眉题）
const DOMAIN_EYEBROW = {
  '/dashboard': 'TELEMETRY · 实时测控',
  '/monitor': 'TELEMETRY · 实时测控',
  '/reservoir': 'INFRASTRUCTURE · 枢纽资产',
  '/equipment': 'INFRASTRUCTURE · 枢纽资产',
  '/inspection': 'OPERATIONS · 运维防汛',
  '/hazard': 'OPERATIONS · 运维防汛',
  '/warning': 'OPERATIONS · 运维防汛',
  '/ai-report': 'INTELLIGENCE · 决策辅助',
  '/user': 'SYSTEM · 系统',
}

const navGroups = computed(() =>
  DOMAIN_GROUPS.map((group) => ({
    domain: group.domain,
    label: group.label,
    items: group.items
      .map((path) => ALL_ROUTES.find((route) => route.path === path))
      .filter((item) => item && (!item.roles || item.roles.includes(userStore.roleCode))),
  })).filter((group) => group.items.length > 0),
)

const kickerText = computed(() => DOMAIN_EYEBROW[route.path] || '')

// 跳转后收起抽屉，下方内容不再被遮住
watch(
  () => route.path,
  () => {
    drawerVisible.value = false
  },
)

watch(compact, () => {
  drawerVisible.value = false
})

async function handleCommand(command) {
  if (command !== 'logout') {
    return
  }
  try {
    await logout()
  } catch {
    // token 已失效时后端会返回 401，本地状态照常清理
  }
  userStore.clear()
  ElMessage.success('已退出登录')
  router.push('/login')
}
</script>

<template>
  <el-container class="layout">
    <el-aside v-if="!compact" class="layout-aside">
      <div class="layout-brand">
        <span class="layout-brand-mark" aria-hidden="true"><i /><i /></span>
        <span class="layout-brand-copy">
          <b>水库运行管理</b>
          <small>RESERVOIR OPS CONSOLE</small>
        </span>
      </div>
      <AppMenu :groups="navGroups" />

      <!-- 网络状态：有界运行状态区，声纳环在 2.5s 周期内扩散淡出（DESIGN.md §5） -->
      <div class="layout-beacon" aria-hidden="true">
        <span class="layout-beacon-dot" />
        <span class="layout-beacon-ring" />
        <span class="layout-beacon-ring layout-beacon-ring--delay" />
        <span class="layout-beacon-text">数据链路正常</span>
      </div>
    </el-aside>

    <el-drawer
      v-else
      v-model="drawerVisible"
      class="layout-drawer"
      direction="ltr"
      size="240px"
      :with-header="false"
      title="导航菜单"
    >
      <div class="layout-brand">
        <span class="layout-brand-mark" aria-hidden="true"><i /><i /></span>
        <span class="layout-brand-copy"><b>水库运行管理</b><small>RESERVOIR OPS CONSOLE</small></span>
      </div>
      <AppMenu :groups="navGroups" />
    </el-drawer>

    <el-container class="layout-body">
      <el-header class="layout-header">
        <div class="layout-header-main">
          <el-button
            v-if="compact"
            text
            :icon="Expand"
            aria-label="打开导航菜单"
            @click="drawerVisible = true"
          />
          <span class="layout-title-group">
            <transition name="title-fade" mode="out-in">
              <span :key="route.path" class="layout-title-inner">
                <span class="layout-kicker">{{ kickerText }}</span>
                <span class="layout-title">{{ route.meta.title }}</span>
              </span>
            </transition>
          </span>
        </div>

        <el-dropdown @command="handleCommand">
          <button class="layout-user" type="button">
            <span class="layout-user-name">
              {{ userStore.realName || userStore.userInfo?.username }}
            </span>
            <el-tag size="small" type="info">
              {{ ROLE_NAMES[userStore.roleCode] || userStore.roleCode }}
            </el-tag>
            <el-icon class="layout-user-caret"><ArrowDown /></el-icon>
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="logout">退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </el-header>

      <el-main class="layout-main">
        <router-view v-slot="{ Component }">
          <transition name="route-drift" mode="out-in">
            <component :is="Component" :key="route.path" />
          </transition>
        </router-view>
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.layout {
  height: 100%;
}

.layout-aside {
  width: var(--app-aside-width);
  flex-shrink: 0;
  position: relative;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  /* 深墨青基座 + 极低透明度蓝青方向光，不向黑色发展 */
  background:
    radial-gradient(130% 70% at 0% 0%, rgba(8, 125, 128, 0.18), transparent 56%),
    linear-gradient(158deg, rgba(30, 107, 255, 0.1), transparent 42%),
    linear-gradient(200deg, rgba(8, 125, 128, 0.08), transparent 60%),
    var(--app-aside-bg);
  border-right: 1px solid rgba(255, 255, 255, 0.08);
}

/* 抽屉内沿用侧栏配色与内边距 */
.layout-drawer:deep(.el-drawer__body) {
  padding: 0;
  background-color: var(--app-aside-bg);
}

.layout-brand {
  height: var(--app-header-height);
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: var(--app-space-3);
  padding: 0 var(--app-space-5);
  color: var(--app-aside-text-active);
  font-size: 15px;
  border-bottom: 1px solid var(--app-aside-divider);
  flex-shrink: 0;
}

.layout-brand-mark {
  position: relative;
  width: 32px;
  height: 32px;
  flex: 0 0 32px;
  border: 1px solid rgba(255, 255, 255, 0.34);
  border-radius: var(--app-radius-md);
  background: rgba(255, 255, 255, 0.08);
  box-shadow: inset 0 0 18px rgba(8, 125, 128, 0.32);
}

.layout-brand-mark i {
  position: absolute;
  left: 7px;
  width: 18px;
  height: 1px;
  background: var(--app-on-action);
  transform: rotate(-12deg);
}

.layout-brand-mark i:first-child { top: 12px; }
.layout-brand-mark i:last-child { top: 19px; opacity: 0.55; }

.layout-brand-copy {
  display: grid;
  line-height: 1.2;
}

.layout-brand-copy b {
  font-size: 14px;
  letter-spacing: 0.04em;
}

.layout-brand-copy small {
  margin-top: 4px;
  color: var(--app-aside-text);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 1.5px;
}

/* flex 子项默认 min-width:auto，宽表格会把内容区顶开；
   置 0 后改由表格自己横向滚动 */
.layout-body {
  min-width: 0;
}

/* 网络声纳信标：侧栏底部有界状态区 */
.layout-beacon {
  position: relative;
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
  margin-top: auto;
  padding: var(--app-space-3) var(--app-space-5);
  border-top: 1px solid var(--app-aside-divider);
  color: var(--app-aside-text);
  font-size: var(--app-font-label);
}

.layout-beacon-dot {
  position: relative;
  width: 7px;
  height: 7px;
  flex: 0 0 7px;
  border-radius: 50%;
  background: var(--app-spring);
  box-shadow: 0 0 8px rgba(52, 211, 153, 0.7);
}

.layout-beacon-ring {
  position: absolute;
  left: calc(var(--app-space-5) + 2px);
  top: 50%;
  width: 7px;
  height: 7px;
  margin-top: -3.5px;
  border-radius: 50%;
  border: 1px solid rgba(52, 211, 153, 0.6);
  animation: beacon-sonar var(--app-duration-sonar) ease-out infinite;
}

.layout-beacon-ring--delay {
  animation-delay: calc(var(--app-duration-sonar) / 2);
}

.layout-beacon-text {
  letter-spacing: 0.02em;
}

@keyframes beacon-sonar {
  0% {
    transform: scale(1);
    opacity: 0.7;
  }
  100% {
    transform: scale(4.4);
    opacity: 0;
  }
}

.layout-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-4);
  height: var(--app-header-height);
  position: relative;
  z-index: 20;
  background: rgba(250, 252, 249, 0.76);
  border-bottom: 1px solid var(--app-border-fine);
  backdrop-filter: blur(18px) saturate(145%);
  -webkit-backdrop-filter: blur(18px) saturate(145%);
}

.layout-title-group {
  display: grid;
  min-width: 0;
  line-height: 1.2;
}

/* 眉题 + 标题作为整体以 out-in 淡入淡出，导航快速切换时始终稳定落在最新路由标题 */
.layout-title-inner {
  display: grid;
  min-width: 0;
}

.layout-kicker {
  color: var(--app-blue-700);
  font-size: 10px;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 1.5px;
}

.layout-header-main {
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
  min-width: 0;
}

.layout-title {
  margin-top: 3px;
  font-size: var(--app-font-headline);
  font-weight: 650;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* 触发区用真实 button，保留键盘可达性与可见焦点 */
.layout-user {
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
  padding: var(--app-space-1) var(--app-space-2);
  border: 1px solid var(--el-border-color);
  border-radius: var(--app-radius-lg);
  background: rgba(255, 255, 255, 0.56);
  font: inherit;
  color: var(--el-text-color-regular);
  cursor: pointer;
  transition:
    background-color var(--app-duration) var(--app-ease),
    border-color var(--app-duration) var(--app-ease),
    box-shadow var(--app-duration) var(--app-ease);
}

.layout-user:hover {
  background-color: rgba(255, 255, 255, 0.92);
  border-color: var(--el-color-primary-light-7);
  box-shadow: var(--app-shadow-resting);
}

.layout-user:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 1px;
}

.layout-user-name {
  max-width: 12ch;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.layout-user-caret {
  color: var(--el-text-color-placeholder);
}

.layout-main {
  position: relative;
  overflow-x: hidden;
  background:
    linear-gradient(132deg, rgba(30, 107, 255, 0.03), transparent 38%),
    linear-gradient(310deg, rgba(8, 125, 128, 0.035), transparent 34%),
    var(--el-bg-color-page);
  padding: var(--app-space-5);
  min-width: 0;
}

/* 路由转场：水平水流方向，仅 opacity + transform，无 filter / blur / 布局位移 */
.route-drift-enter-active {
  transition: opacity var(--app-duration) var(--app-ease), transform var(--app-duration) var(--app-ease);
}
.route-drift-leave-active {
  transition: opacity var(--app-duration-fast) var(--app-ease), transform var(--app-duration-fast) var(--app-ease);
}
.route-drift-enter-from {
  opacity: 0;
  transform: translateX(6px);
}
.route-drift-leave-to {
  opacity: 0;
  transform: translateX(-4px);
}

.title-fade-enter-active,
.title-fade-leave-active {
  transition: opacity var(--app-duration-fast) var(--app-ease);
}
.title-fade-enter-from,
.title-fade-leave-to {
  opacity: 0;
}

@media (prefers-reduced-motion: reduce) {
  .route-drift-enter-active,
  .route-drift-leave-active {
    transition: opacity 120ms linear;
  }
  .route-drift-enter-from,
  .route-drift-leave-to {
    transform: none;
    opacity: 0;
  }
  .layout-beacon-ring {
    animation: none;
    opacity: 0;
  }
}

/* 主内容区内边距随可用宽度分档：宽屏给足留白，窄屏优先保住表格宽度 */
@media (min-width: 1280px) {
  .layout-main {
    padding: var(--app-space-6);
  }
}

@media (max-width: 991px) {
  .layout-main {
    padding: var(--app-space-4);
  }
}
</style>
