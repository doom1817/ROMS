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
        meta: { title: '首页', icon: 'Odometer' },
      },
      {
        path: 'reservoir',
        name: 'reservoir',
        component: () => import('@/views/reservoir/index.vue'),
        meta: { title: '水库管理', icon: 'OfficeBuilding' },
      },
      {
        path: 'monitor',
        name: 'monitor',
        component: () => import('@/views/monitor/index.vue'),
        meta: { title: '监测数据', icon: 'TrendCharts' },
      },
      {
        path: 'equipment',
        name: 'equipment',
        component: () => import('@/views/equipment/index.vue'),
        meta: { title: '设备管理', icon: 'Cpu' },
      },
      {
        path: 'inspection',
        name: 'inspection',
        component: () => import('@/views/inspection/index.vue'),
        meta: { title: '巡检管理', icon: 'Notebook' },
      },
      {
        path: 'hazard',
        name: 'hazard',
        component: () => import('@/views/hazard/index.vue'),
        meta: { title: '隐患管理', icon: 'WarnTriangleFilled' },
      },
      {
        path: 'warning',
        name: 'warning',
        component: () => import('@/views/warning/index.vue'),
        meta: { title: '预警管理', icon: 'Bell' },
      },
      {
        path: 'ai-report',
        name: 'ai-report',
        component: () => import('@/views/ai-report/index.vue'),
        meta: { title: 'AI 报告', icon: 'MagicStick' },
      },
      {
        path: 'user',
        name: 'user',
        component: () => import('@/views/user/index.vue'),
        meta: { title: '用户管理', icon: 'User', roles: ['ADMIN'] },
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
  document.title = to.meta.title ? `${to.meta.title} - 水库运行管理系统` : '水库运行管理系统'
})

export default router
