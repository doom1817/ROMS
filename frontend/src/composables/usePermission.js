import { computed } from 'vue'
import { useUserStore } from '@/stores/user'

// 角色能力判定：原先每个页面各写一份 ['ADMIN','MANAGER'].includes(roleCode)，
// 权限矩阵一旦调整容易漏改。集中在这里，页面只引用语义化的名字。
export function usePermission() {
  const userStore = useUserStore()

  const roleCode = computed(() => userStore.roleCode)
  const isAdmin = computed(() => roleCode.value === 'ADMIN')
  const isInspector = computed(() => roleCode.value === 'INSPECTOR')
  // 水库、监测、设备、巡检、隐患、预警、统计的写权限归 ADMIN/MANAGER
  const canManage = computed(() => ['ADMIN', 'MANAGER'].includes(roleCode.value))

  return { roleCode, isAdmin, isInspector, canManage }
}
