import { computed, ref } from 'vue'
import { listUserOptions } from '@/api/user'
import { usePermission } from '@/composables/usePermission'

/**
 * 启用员工精简选项（仅 ADMIN / MANAGER 调用，INSPECTOR 不发请求避免 403）。
 * 用于隐患分派选人、巡检/审计按人员筛选及表格姓名回显。
 */
export function useUserOptions() {
  const { canManage } = usePermission()
  const options = ref([])
  const loading = ref(false)

  const optionMap = computed(() => {
    const map = {}
    for (const u of options.value) {
      map[u.id] = u
    }
    return map
  })

  async function load() {
    if (!canManage.value) {
      options.value = []
      return []
    }
    loading.value = true
    try {
      const list = await listUserOptions()
      options.value = Array.isArray(list) ? list : []
      return options.value
    } catch {
      options.value = []
      return []
    } finally {
      loading.value = false
    }
  }

  function nameOf(id) {
    if (id == null) return '—'
    const u = optionMap.value[id]
    return u ? u.realName || u.username : `#${id}`
  }

  function labelOf(user) {
    if (!user) return ''
    return `${user.realName || user.username}（${user.roleName || user.roleCode}）`
  }

  return {
    options,
    optionMap,
    loading,
    load,
    nameOf,
    labelOf,
  }
}
