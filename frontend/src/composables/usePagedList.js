import { computed, reactive, ref } from 'vue'

function isSameValue(current, initial) {
  if (current === initial) {
    return true
  }
  if (current == null && initial == null) {
    return true
  }
  // 时间范围等数组条件按值比较，避免每次重建数组都被判成「已筛选」
  return JSON.stringify(current) === JSON.stringify(initial)
}

// 分页列表通用逻辑：query 为筛选条件，pagination 为分页参数，
// fetchFn 接收 { current, size, ...query } 并返回 PageResult
export function usePagedList(fetchFn, defaultQuery = {}) {
  const loading = ref(false)
  const error = ref(null)
  const records = ref([])
  const total = ref(0)
  const pagination = reactive({ current: 1, size: 10 })
  const query = reactive({ ...defaultQuery })

  // 供空态区分「本来就没有数据」与「当前条件筛不出数据」
  const isFiltered = computed(() =>
    Object.keys(defaultQuery).some((key) => !isSameValue(query[key], defaultQuery[key])),
  )

  async function load() {
    loading.value = true
    error.value = null
    try {
      const result = await fetchFn({ ...pagination, ...query })
      records.value = result.records
      total.value = result.total
      if (result.current) {
        pagination.current = result.current
      }
    } catch (err) {
      // 错误提示由 request.js 统一弹出；这里只记录状态并清空列表，
      // 让空态显示「加载失败 + 重试」，而不是留着上一次的旧数据误导用户
      error.value = err
      records.value = []
      total.value = 0
    } finally {
      loading.value = false
    }
  }

  function search() {
    pagination.current = 1
    return load()
  }

  function reset() {
    Object.assign(query, defaultQuery)
    return search()
  }

  function handlePageChange(page) {
    pagination.current = page
    return load()
  }

  function handleSizeChange(size) {
    pagination.size = size
    pagination.current = 1
    return load()
  }

  return {
    loading,
    error,
    records,
    total,
    pagination,
    query,
    isFiltered,
    load,
    search,
    reset,
    handlePageChange,
    handleSizeChange,
  }
}
