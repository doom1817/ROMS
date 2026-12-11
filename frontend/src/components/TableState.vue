<script setup>
import { computed } from 'vue'
import { FolderOpened, Plus, Refresh, Search, WarningFilled } from '@element-plus/icons-vue'

// 放进 el-table 的 #empty 插槽，统一四类空/异常状态：
// 加载中、加载失败（可重试）、筛选无结果（可清除条件）、暂无数据（有权限则引导新增）。
// 原先 8 个列表页都只有 Element Plus 默认的「暂无数据」，既不分场景也没有下一步动作。
//
// 初始加载按 DESIGN §8 用行状骨架条表达，而不是一句孤立的 loading 文案：
// 骨架条的宽度刻意各不相同，模仿表格列的节奏，但不暗示真实记录值。

const props = defineProps({
  loading: { type: Boolean, default: false },
  error: { type: [Object, Error, String], default: null },
  // 由 usePagedList 提供：当前是否有筛选条件生效
  isFiltered: { type: Boolean, default: false },
  canCreate: { type: Boolean, default: false },
  emptyText: { type: String, default: '暂无数据' },
  createText: { type: String, default: '新增' },
})

defineEmits(['retry', 'reset', 'create'])

const state = computed(() => {
  if (props.error) {
    return 'error'
  }
  return props.isFiltered ? 'filtered' : 'empty'
})

// 骨架行的列宽节奏：只表达表格形态，不代表任何真实取值
const skeletonRows = 4
const skeletonWidths = ['16%', '24%', '12%', '20%', '10%']
</script>

<template>
  <div class="table-state">
    <template v-if="loading">
      <div class="table-skeleton" aria-hidden="true">
        <div v-for="row in skeletonRows" :key="row" class="table-skeleton__row">
          <span
            v-for="(width, i) in skeletonWidths"
            :key="i"
            class="skeleton-bar"
            :style="{ width }"
          />
        </div>
      </div>
      <p class="table-state__text table-skeleton__status" role="status">正在加载数据</p>
    </template>

    <template v-else-if="state === 'error'">
      <el-icon class="table-state__icon table-state__icon--error" :size="28">
        <WarningFilled />
      </el-icon>
      <p class="table-state__title">数据加载失败</p>
      <p class="table-state__text">请确认网络与后端服务正常后重试。</p>
      <el-button :icon="Refresh" @click="$emit('retry')">重试</el-button>
    </template>

    <template v-else-if="state === 'filtered'">
      <el-icon class="table-state__icon" :size="28">
        <Search />
      </el-icon>
      <p class="table-state__title">没有符合当前条件的数据</p>
      <p class="table-state__text">试试放宽时间范围或清空筛选条件。</p>
      <el-button :icon="Refresh" @click="$emit('reset')">清除筛选</el-button>
    </template>

    <template v-else>
      <el-icon class="table-state__icon" :size="28">
        <FolderOpened />
      </el-icon>
      <p class="table-state__title">{{ emptyText }}</p>
      <p class="table-state__text">
        {{ canCreate ? '点击下方按钮录入第一条记录。' : '当前账号暂无录入权限，可联系管理员。' }}
      </p>
      <el-button v-if="canCreate" type="primary" :icon="Plus" @click="$emit('create')">
        {{ createText }}
      </el-button>
    </template>
  </div>
</template>

<style scoped>
.table-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--app-space-2);
  padding: var(--app-space-6) var(--app-space-4);
  text-align: center;
}

.table-state__icon {
  color: var(--el-text-color-placeholder);
}

.table-state__icon--error {
  color: var(--el-color-danger);
}

.table-state__title {
  margin: 0;
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-regular);
}

.table-state__text {
  margin: 0;
  max-width: 42ch;
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

/* ---- 初始加载骨架（DESIGN §8）---- */
.table-skeleton {
  width: 100%;
  display: grid;
  gap: var(--app-space-3);
  padding: var(--app-space-2) 0;
}

.table-skeleton__row {
  display: flex;
  gap: var(--app-space-5);
}

/* 骨架条外观（.skeleton-bar）为共享类，见 styles/page.css */
.table-skeleton__status {
  font-variant-numeric: tabular-nums;
}
</style>
