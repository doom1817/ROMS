import { onBeforeUnmount, ref } from 'vue'

// 媒体查询包装：外壳需要在窄屏切换侧栏形态，
// 用 matchMedia 而不是监听 resize，避免每次窗口变化都重算。
export function useMediaQuery(queryString) {
  const matches = ref(false)

  if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
    const mql = window.matchMedia(queryString)
    matches.value = mql.matches
    const onChange = (event) => {
      matches.value = event.matches
    }
    mql.addEventListener('change', onChange)
    onBeforeUnmount(() => mql.removeEventListener('change', onChange))
  }

  return matches
}
