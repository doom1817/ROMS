import { createRouter, createWebHistory } from 'vue-router'
import { useUserStore } from '@/stores/user'

const routes = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/login/index.vue'),
    meta: { title: '登录' },
  },
  {
    path: '/',
    component: () => import('@/layout/AdminLayout.vue'),
    redirect: '/dashboard',
    children: [
      {
        path: 'dashboard',
        name: 'dashboard',
        component: () => import('@/views/dashboard/index.vue'),
        meta: { title: '水库图志', subtitle: '运行观测台', mode: 'atlas', icon: 'Compass' },
      },
      {
        path: 'reservoir',
        name: 'reservoir',
        component: () => import('@/views/reservoir/index.vue'),
        meta: { title: '水库档案', subtitle: '基础信息与阈值', mode: 'atlas', icon: 'OfficeBuilding' },
      },
      {
        path: 'monitor',
        name: 'monitor',
        component: () => import('@/views/monitor/index.vue'),
        meta: { title: '水情观测', subtitle: '监测曲线、趋势与原始台账', mode: 'observe', icon: 'TrendCharts' },
      },
      {
        path: 'warning',
        name: 'warning',
        component: () => import('@/views/warning/index.vue'),
        meta: { title: '预警处置', subtitle: '双通道风险响应工单', mode: 'response', icon: 'Bell' },
      },
      {
        path: 'hazard',
        name: 'hazard',
        component: () => import('@/views/hazard/index.vue'),
        meta: { title: '隐患闭环', subtitle: '四态流转与整改复核', mode: 'response', icon: 'WarnTriangleFilled' },
      },
      {
        path: 'equipment',
        name: 'equipment',
        component: () => import('@/views/equipment/index.vue'),
        meta: { title: '设备档案', subtitle: '设备护照与维修记录', mode: 'maintain', icon: 'Cpu' },
      },
      {
        path: 'inspection',
        name: 'inspection',
        component: () => import('@/views/inspection/index.vue'),
        meta: { title: '日常巡检', subtitle: '四区现场日志与异常转报', mode: 'maintain', icon: 'Notebook' },
      },
      {
        path: 'ai-report',
        name: 'ai-report',
        component: () => import('@/views/ai-report/index.vue'),
        meta: { title: '研判日志', subtitle: '周期运行简报与有据问答', mode: 'journal', icon: 'DataAnalysis' },
      },
      {
        path: 'logs',
        name: 'logs',
        component: () => import('@/views/audit-log/index.vue'),
        meta: {
          title: '操作审计',
          subtitle: '全过程操作轨迹追溯',
          mode: 'journal',
          icon: 'Document',
          roles: ['ADMIN', 'MANAGER'],
        },
      },
      {
        path: 'user',
        name: 'user',
        component: () => import('@/views/user/index.vue'),
        meta: {
          title: '用户管理',
          subtitle: '账号与角色权限治理',
          mode: 'system',
          icon: 'User',
          roles: ['ADMIN'],
        },
      },
    ],
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/',
  },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

router.beforeEach((to) => {
  const userStore = useUserStore()
  if (to.path !== '/login' && !userStore.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  if (to.path === '/login' && userStore.isLoggedIn) {
    return { path: '/' }
  }
  const roles = to.meta.roles
  if (roles && roles.length && !roles.includes(userStore.roleCode)) {
    return { path: '/dashboard' }
  }
})

router.afterEach((to) => {
  document.title = to.meta.title ? `${to.meta.title} - ROMS 水库运行管理系统` : 'ROMS 水库运行管理系统'
})

export default router
