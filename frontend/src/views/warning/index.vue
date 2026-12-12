<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { listWarnings, processWarning } from '@/api/warning'
import { listLogs } from '@/api/log'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useReservoirOptions } from '@/composables/useReservoirOptions'
import {
  WARNING_LEVEL_TAG,
  WARNING_PROCESS_STATUS_OPTIONS,
  WARNING_PROCESS_STATUS_TAG,
  WARNING_TYPE_OPTIONS,
} from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'

const { canManage } = usePermission()

const { options: reservoirOptions, load: loadOptions, nameOf } = useReservoirOptions()

const processStatusOptions = WARNING_PROCESS_STATUS_OPTIONS
const warningTypeOptions = WARNING_TYPE_OPTIONS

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
} = usePagedList((params) => {
  const [startTime, endTime] = query.timeRange || []
  const { timeRange, ...rest } = query
  return listWarnings({ ...params, ...rest, startTime, endTime })
}, { reservoirId: null, processStatus: null, warningType: null, timeRange: null })

onMounted(async () => {
  await loadOptions()
  await load()
})

// 严重性只从既有等级字典推导，绝不依据文案措辞猜等级（DESIGN §10）
function rowSeverity(row) {
  const tag = WARNING_LEVEL_TAG[row.warningLevel]
  if (tag === 'danger') return 'danger'
  if (tag === 'warning') return 'attention'
  return ''
}

// 行首严重性条：作为首个可见数据单元的扫描辅助，而非新增数据列
function firstCellClass({ row }) {
  const severity = rowSeverity(row)
  return ['cell-numeric', 'cell-severity', severity && `cell-severity--${severity}`]
    .filter(Boolean)
    .join(' ')
}

const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref()
const current = ref(null)
const result = ref('')
// P2 处置方式：已处理 / 无需处理 / 转隐患（默认已处理，兼容旧流程）
const decision = ref('已处理')
const hazardTitle = ref('')
const hazardLevel = ref('一般')

const HAZARD_LEVEL_OPTIONS = ['一般', '较大', '重大']

// 快速填充短语：操作建议，不构成“已执行”的事实声明；
// 仅写入同一个 result 字段，绝不自动提交，用户确认前仍可编辑（DESIGN §10）
const quickNotes = [
  '已通知现场巡查人员开启溢洪道闸门',
  '已加大泄流并持续观测水位变化',
  '已核实传感器误报，已复测校准',
  '已上报防汛值班并启动响应预案',
]

function applyQuickNote(note) {
  result.value = note
}

// 工单状态徽标只由既有类型 / 等级 / 处理状态拼装，不虚构汛限、响应态或事件编号
const badgeText = computed(() => {
  const row = current.value
  if (!row) return ''
  return [row.warningType, row.warningLevel, row.processStatus].filter(Boolean).join(' · ')
})

const badgeSeverity = computed(() => (current.value ? rowSeverity(current.value) : ''))

function openProcess(row) {
  current.value = row
  result.value = ''
  decision.value = '已处理'
  hazardLevel.value = '一般'
  // 转隐患标题预填：类型 + 水库 + 日期，用户可改写（改进方案 §4.6）
  hazardTitle.value = `${row.warningType}转隐患：${nameOf(row.reservoirId)} ${formatTime(row.createTime)?.slice(0, 10) || ''}`.slice(0, 100)
  dialogVisible.value = true
  loadLogs(row.id)
}

// P3 操作记录：已处置的预警保留历史轨迹，未处置时该项为空
const logRecords = ref([])

async function loadLogs(warningId) {
  logRecords.value = []
  if (!canManage.value) return
  try {
    const data = await listLogs({ targetType: 'WARNING', targetId: warningId, current: 1, size: 20 })
    logRecords.value = data?.records ?? []
  } catch {
    logRecords.value = []
  }
}

// 处置校验随处理方式切换：转隐患必填标题、result 可空；其余 result 必填
const formRules = computed(() => ({
  result: decision.value === '转隐患'
    ? [{ max: 500, message: '处理结果不超过 500 字', trigger: 'blur' }]
    : [
        { required: true, message: decision.value === '无需处理' ? '请填写无需处理的原因' : '请填写处理结果', trigger: 'blur' },
        { max: 500, message: '处理结果不超过 500 字', trigger: 'blur' },
      ],
  hazardTitle: decision.value === '转隐患'
    ? [
        { required: true, message: '请填写隐患标题', trigger: 'blur' },
        { max: 100, message: '标题不超过 100 字', trigger: 'blur' },
      ]
    : [],
}))

async function handleProcess() {
  await formRef.value.validate()
  saving.value = true
  try {
    const payload = {
      decision: decision.value,
      result: result.value || null,
      version: current.value?.version ?? null,
    }
    if (decision.value === '转隐患') {
      payload.hazardTitle = hazardTitle.value
      payload.hazardLevel = hazardLevel.value
    }
    await processWarning(current.value.id, payload)
    ElMessage.success(decision.value === '转隐患' ? '已转隐患，请在隐患管理跟进' : '预警已处理')
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div class="page">
    <el-card shadow="never">
      <div class="page-toolbar">
        <el-form class="page-filters" inline @submit.prevent="search">
          <el-form-item label="水库">
            <el-select
              v-model="query.reservoirId"
              placeholder="全部水库"
              clearable
              filterable
              class="filter-select"
            >
              <el-option
                v-for="item in reservoirOptions"
                :key="item.id"
                :label="item.reservoirName"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="处理状态">
            <el-select v-model="query.processStatus" placeholder="全部" clearable class="filter-select-sm">
              <el-option v-for="item in processStatusOptions" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
          <el-form-item label="预警类型">
            <el-select v-model="query.warningType" placeholder="全部" clearable class="filter-select-sm">
              <el-option v-for="item in warningTypeOptions" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
          <el-form-item label="预警时间">
            <el-date-picker
              v-model="query.timeRange"
              type="datetimerange"
              start-placeholder="开始时间"
              end-placeholder="结束时间"
              value-format="YYYY-MM-DD HH:mm:ss"
              class="filter-range"
            />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :icon="Search" @click="search">查询</el-button>
            <el-button @click="reset">重置</el-button>
          </el-form-item>
        </el-form>
        <div class="page-actions">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
        </div>
      </div>

      <el-table :data="records" v-loading="loading">
        <el-table-column
          label="预警时间"
          min-width="150"
          fixed="left"
          :class-name="firstCellClass"
        >
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="水库" min-width="120">
          <template #default="{ row }">{{ nameOf(row.reservoirId) }}</template>
        </el-table-column>
        <el-table-column prop="warningType" label="类型" width="100" />
        <el-table-column label="等级" width="110">
          <template #default="{ row }">
            <span
              v-if="row.warningLevel"
              class="warning-level"
              :class="`warning-level--${rowSeverity(row) || 'neutral'}`"
            >
              <i class="warning-level-dot" aria-hidden="true" />
              {{ row.warningLevel }}
            </span>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="监测值 / 阈值" min-width="150" align="right" class-name="cell-numeric">
          <template #default="{ row }">
            <span
              class="metric-pair"
              :title="`监测值 ${row.warningValue ?? '—'}，警戒阈值 ${row.warningThreshold ?? '—'}`"
            >
              <b>{{ row.warningValue ?? '—' }}</b>
              <span class="metric-pair-sep" aria-hidden="true">/</span>
              <span class="metric-pair-threshold">阈值 {{ row.warningThreshold ?? '—' }}</span>
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="warningContent" label="预警内容" min-width="200" show-overflow-tooltip />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="WARNING_PROCESS_STATUS_TAG[row.processStatus] || 'info'">{{ row.processStatus }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="处理结果" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.processResult || '—' }}</template>
        </el-table-column>
        <el-table-column label="处理时间" min-width="150" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.processTime) || '—' }}</template>
        </el-table-column>
        <el-table-column v-if="canManage" label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.processStatus === '未处理'"
              link
              type="primary"
              @click="openProcess(row)"
            >
              处理
            </el-button>
            <span v-else>—</span>
          </template>
        </el-table-column>

        <template #empty>
          <TableState
            :loading="loading"
            :error="error"
            :is-filtered="isFiltered"
            empty-text="还没有预警记录"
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
    </el-card>

    <!-- 防汛应急响应工单：以真实字段构成的处置工作单，而非通用描述弹窗（DESIGN §10） -->
    <el-dialog
      v-model="dialogVisible"
      width="580px"
      destroy-on-close
      class="work-order-dialog"
      title="防汛应急响应工单"
    >
      <template #header>
        <div class="wo-head">
          <span class="wo-kicker">FLOOD RESPONSE WORK ORDER · 防汛应急响应工单</span>
          <div class="wo-head-row">
            <h3 class="wo-title">{{ nameOf(current?.reservoirId) }}</h3>
            <span
              v-if="badgeText"
              class="wo-badge"
              :class="`wo-badge--${badgeSeverity || 'neutral'}`"
            >
              <i class="wo-badge-dot" aria-hidden="true" />
              {{ badgeText }}
            </span>
          </div>
        </div>
      </template>

      <dl class="wo-facts">
        <div v-if="current?.warningContent" class="wo-fact wo-fact--wide">
          <dt>预警内容</dt>
          <dd>{{ current.warningContent }}</dd>
        </div>
        <div class="wo-fact">
          <dt>监测值</dt>
          <dd class="cell-numeric">{{ current?.warningValue ?? '—' }}</dd>
        </div>
        <div class="wo-fact">
          <dt>警戒阈值</dt>
          <dd class="cell-numeric">{{ current?.warningThreshold ?? '—' }}</dd>
        </div>
        <div v-if="current?.warningType" class="wo-fact">
          <dt>预警类型</dt>
          <dd>{{ current.warningType }}</dd>
        </div>
        <div v-if="current?.warningLevel" class="wo-fact">
          <dt>预警等级</dt>
          <dd>{{ current.warningLevel }}</dd>
        </div>
        <div v-if="current?.processDecision" class="wo-fact">
          <dt>处理方式</dt>
          <dd>{{ current.processDecision }}<template v-if="current.hazardId"> · 隐患 #<span class="cell-numeric">{{ current.hazardId }}</span></template></dd>
        </div>
        <div class="wo-fact">
          <dt>立案时间</dt>
          <dd class="cell-numeric">{{ formatTime(current?.createTime) || '—' }}</dd>
        </div>
      </dl>

      <!-- 生命周期：仅用真实字段，未来环节显示“待处置 / 待归档”，不伪造时间戳 -->
      <ol class="wo-lifecycle">
        <li class="wo-stage is-done">
          <span class="wo-stage-dot" aria-hidden="true" />
          <span class="wo-stage-label">立案时间</span>
          <span class="wo-stage-value cell-numeric">{{ formatTime(current?.createTime) || '—' }}</span>
        </li>
        <li class="wo-stage is-done">
          <span class="wo-stage-dot" aria-hidden="true" />
          <span class="wo-stage-label">触发警戒值</span>
          <span class="wo-stage-value cell-numeric">
            监测 {{ current?.warningValue ?? '—' }} · 警戒 {{ current?.warningThreshold ?? '—' }}
          </span>
        </li>
        <li class="wo-stage is-current">
          <span class="wo-stage-dot" aria-hidden="true" />
          <span class="wo-stage-label">处置措施</span>
          <span class="wo-stage-value">{{ current?.processResult || '待处置（在下方填写）' }}</span>
        </li>
        <li class="wo-stage is-pending">
          <span class="wo-stage-dot" aria-hidden="true" />
          <span class="wo-stage-label">归档结论</span>
          <span class="wo-stage-value">
            {{ current?.processTime ? formatTime(current.processTime) : '待归档' }}
          </span>
        </li>
      </ol>

      <div class="wo-notes" role="group" aria-label="处置措施快速填充">
        <span class="wo-notes-label">快速填充</span>
        <button
          v-for="note in quickNotes"
          :key="note"
          type="button"
          class="wo-note"
          @click="applyQuickNote(note)"
        >
          {{ note }}
        </button>
      </div>

      <el-form ref="formRef" :model="{ result, decision, hazardTitle }" :rules="formRules" label-width="80px">
        <el-form-item label="处理方式">
          <el-radio-group v-model="decision">
            <el-radio-button value="已处理">直接处理</el-radio-button>
            <el-radio-button value="无需处理">无需处理</el-radio-button>
            <el-radio-button value="转隐患">转隐患</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="decision === '转隐患'" label="隐患标题" prop="hazardTitle">
          <el-input v-model="hazardTitle" maxlength="100" show-word-limit placeholder="转出隐患的标题，可改写" />
        </el-form-item>
        <el-form-item v-if="decision === '转隐患'" label="隐患等级">
          <el-radio-group v-model="hazardLevel">
            <el-radio-button v-for="item in HAZARD_LEVEL_OPTIONS" :key="item" :value="item">{{ item }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="处置措施" prop="result">
          <el-input
            v-model="result"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            :placeholder="decision === '转隐患' ? '可补充处置说明（转隐患后到隐患管理跟进）' : decision === '无需处理' ? '填写不处理的原因' : '填写处置措施与结论'"
          />
        </el-form-item>
      </el-form>

      <div v-if="canManage && logRecords.length" class="wo-timeline wo-logs">
        <div class="wo-timeline-title">操作记录</div>
        <el-timeline>
          <el-timeline-item
            v-for="log in logRecords"
            :key="log.id"
            :timestamp="formatTime(log.createTime)"
            placement="top"
          >
            <div class="wo-log-head">
              <strong>{{ log.action }}</strong>
              <span class="wo-log-meta">{{ log.userName }}</span>
            </div>
            <div v-if="log.detail" class="wo-timeline-desc">{{ log.detail }}</div>
          </el-timeline-item>
        </el-timeline>
      </div>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleProcess">确认处理</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
/* ---- 表格内等级标记：克制珊瑚框 + 柔光 + 脉冲状态点，脉冲仅限状态点 ---- */
.warning-level {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 1px 8px;
  border: 1px solid transparent;
  border-radius: var(--app-radius-sm);
  font-size: var(--app-font-label);
  font-weight: 600;
}

.warning-level--danger {
  border-color: rgba(196, 59, 66, 0.42);
  color: var(--el-color-danger);
  box-shadow: 0 0 0 3px rgba(196, 59, 66, 0.08);
}

.warning-level--attention {
  border-color: rgba(184, 103, 20, 0.38);
  color: var(--el-color-warning);
}

.warning-level--neutral {
  color: var(--el-text-color-regular);
}

.warning-level-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.warning-level--danger .warning-level-dot {
  animation: warning-pulse 1.8s ease-out infinite;
}

@keyframes warning-pulse {
  0% {
    box-shadow: 0 0 0 0 rgba(196, 59, 66, 0.5);
  }
  70% {
    box-shadow: 0 0 0 6px rgba(196, 59, 66, 0);
  }
  100% {
    box-shadow: 0 0 0 0 rgba(196, 59, 66, 0);
  }
}

/* 监测值与阈值对、工单组合（.metric-pair / .wo-*）为共享类，见 styles/page.css */

@media (prefers-reduced-motion: reduce) {
  .warning-level--danger .warning-level-dot {
    animation: none;
  }
}
</style>
