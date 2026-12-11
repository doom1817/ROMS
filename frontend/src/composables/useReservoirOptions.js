import { computed, ref } from 'vue'
import { getReservoirOptions, listReservoirOptions } from '@/api/reservoir'

// 水库下拉与 id -> 名称映射，原先在 6 个页面各写一份。
//
// 两个接口用途不同，不可互换：
//   full = false -> GET /reservoirs/options，只返回 { id, reservoirName }
//   full = true  -> GET /reservoirs 第一页（size 100），含 warningWaterLevel /
//                   warningRainfall，监测页判断超标需要用到
export function useReservoirOptions({ full = false } = {}) {
  const options = ref([])

  const optionMap = computed(() => Object.fromEntries(options.value.map((item) => [item.id, item])))

  async function load() {
    options.value = full ? await listReservoirOptions() : await getReservoirOptions()
    return options.value
  }

  // 未命中时回退为原始 id，与各页原有展示行为一致
  function nameOf(id) {
    return optionMap.value[id]?.reservoirName ?? id
  }

  return { options, optionMap, load, nameOf }
}
