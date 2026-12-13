<script setup>
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { Refresh, Search } from '@element-plus/icons-vue'
import { listLogs } from '@/api/log'
import { LOG_TARGET_TYPE_OPTIONS } from '@/constants/dict'
import { usePagedList } from '@/composables/usePagedList'
import { useUserOptions } from '@/composables/useUserOptions'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'

const router = useRouter()
const { options: userOptions, load: loadUsers, labelOf: userLabelOf } = useUserOptions()

const TARGET_LABEL = Object.fromEntries(LOG_TARGET_TYPE_OPTIONS.map((o) => [o.value, o.label]))
const TARGET_ROUTES = {
  HAZARD: '/hazard',
  WARNING: '/warning',
  INSPECTION: '/inspection',
  MONITOR_DATA: '/monitor',
  EQUIPMENT: '/equipment',
  MAINTENANCE: '/equipment',
  RESERVOIR: '/reservoir',
  SYS_USER: '/user',
  AI_QUERY: '/ai-report',
}

const {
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
} = usePagedList(
  (params) => {
    const [startTime, endTime] = query.timeRange || []
    const { timeRange, ...rest } = query
    return listLogs({ ...params, ...rest, startTime, endTime })
  },
  { targetType: null, targetId: null, userId: null, timeRange: null },
)

function jumpToTarget(row) {
  const path = TARGET_ROUTES[row.targetType]
  if (path) router.push(path)
}

onMounted(async () => {
  await Promise.all([loadUsers(), load()])
})
</script>

<template>
  <div class="audit-workspace">
    <section class="surface-panel">
      <div class="filter-bar filter-bar--split">
        <el-form class="page-filters audit-filters" inline @submit.prevent="search">
          <el-form-item label="对象类型">
            <el-select v-model="query.targetType" placeholder="全部" clearable style="width: 112px" @change="search">
              <el-option v-for="item in LOG_TARGET_TYPE_OPTIONS" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </el-form-item>
          <el-form-item label="ID">
            <el-input-number v-model="query.targetId" :min="1" :controls="false" placeholder="可选" style="width: 72px" />
          </el-form-item>
          <el-form-item label="操作人">
            <el-select
              v-model="query.userId"
              placeholder="全部人员"
              clearable
              filterable
              style="width: 132px"
              @change="search"
            >
              <el-option v-for="u in userOptions" :key="u.id" :label="userLabelOf(u)" :value="u.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="时间">
            <el-date-picker
              v-model="query.timeRange"
              type="datetimerange"
              start-placeholder="开始时间"
              end-placeholder="结束时间"
              value-format="YYYY-MM-DD HH:mm:ss"
              style="width: 268px"
            />
          </el-form-item>
          <el-form-item class="audit-filter-actions">
            <el-button type="primary" :icon="Search" @click="search">查询</el-button>
            <el-button v-if="isFiltered" @click="reset">重置</el-button>
          </el-form-item>
        </el-form>
        <div class="filter-right">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
        </div>
      </div>

      <div class="table-container">
        <el-table :data="records" v-loading="loading">
          <el-table-column label="操作时间" min-width="156" fixed="left" class-name="cell-numeric">
            <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
          </el-table-column>
          <el-table-column label="操作人" min-width="120">
            <template #default="{ row }">
              <span>{{ row.userName || '—' }}</span>
              <span class="cell-unit">#{{ row.userId }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="module" label="模块" width="90" />
          <el-table-column label="动作" width="104">
            <template #default="{ row }">
              <el-tag size="small" type="info" disable-transitions>{{ row.action }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="关联对象" min-width="136">
            <template #default="{ row }">
              <el-button
                v-if="row.targetType && TARGET_ROUTES[row.targetType]"
                link
                type="primary"
                @click="jumpToTarget(row)"
              >
                {{ TARGET_LABEL[row.targetType] || row.targetType }}
                <template v-if="row.targetId"> #{{ row.targetId }}</template>
              </el-button>
              <span v-else class="cell-numeric">{{ row.targetType || '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column prop="detail" label="变更摘要" min-width="280" show-overflow-tooltip />
          <el-table-column prop="ip" label="来源 IP" width="132" class-name="cell-mono" />

          <template #empty>
            <TableState
              :loading="loading"
              :error="error"
              :is-filtered="isFiltered"
              empty-text="暂无操作审计记录"
              @retry="load"
              @reset="reset"
            />
          </template>
        </el-table>

        <div class="page-pagination">
          <el-pagination
            :current-page="pagination.current"
            :page-size="pagination.size"
            :page-sizes="[10, 20, 50]"
            :total="total"
            layout="total, sizes, prev, pager, next, jumper"
            @current-change="handlePageChange"
            @size-change="handleSizeChange"
          />
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.audit-workspace {
  display: flex;
  flex-direction: column;
  gap: var(--app-space-4);
}

.workspace-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-3);
}

.workspace-title-group {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--app-space-3);
}

.workspace-sub {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.surface-panel {
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.filter-bar {
  padding: var(--app-space-3) var(--app-space-4) 0;
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.filter-bar--split {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2) var(--app-space-3);
  padding-bottom: var(--app-space-2);
}

.audit-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-2);
}

.audit-filters :deep(.el-form-item) {
  margin-right: 0;
  margin-bottom: var(--app-space-1);
}

.filter-right {
  flex-shrink: 0;
  margin-bottom: var(--app-space-1);
}

.table-container {
  padding: 0 var(--app-space-4) var(--app-space-4);
}
</style>
