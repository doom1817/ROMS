<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleClose, Refresh } from '@element-plus/icons-vue'
import { listWarnings, processWarning, voidWarning } from '@/api/warning'
import { listLogs } from '@/api/log'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useWorkspaceStore } from '@/stores/workspace'
import {
  HAZARD_LEVEL_OPTIONS,
  WARNING_LEVEL_TAG,
  WARNING_PROCESS_STATUS_OPTIONS,
  WARNING_PROCESS_STATUS_TAG,
  WARNING_TYPE_OPTIONS,
} from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'
import ObjectInspector from '@/components/ObjectInspector.vue'

const router = useRouter()
const workspace = useWorkspaceStore()
const { canManage } = usePermission()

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
  const [startTime, endTime] = workspace.timeRange || []
  return listWarnings({
    ...params,
    reservoirId: workspace.reservoirId || undefined,
    processStatus: query.processStatus || undefined,
    warningType: query.warningType || undefined,
    startTime,
    endTime,
  })
}, { processStatus: null, warningType: null })

// ---- 上下文工单检查面板（ObjectInspector）----
const inspectorOpen = ref(false)
const current = ref(null)
const saving = ref(false)
const formRef = ref()
const decision = ref('已处理')
const result = ref('')
const hazardTitle = ref('')
const hazardLevel = ref('一般')
const logRecords = ref([])
const logLoading = ref(false)

const quickNotes = [
  '已通知现场巡查人员开启溢洪道闸门',
  '已加大泄流并持续观测水位变化',
  '已核实传感器误报，已复测校准',
  '已上报防汛值班并启动响应预案',
]

// 明确区分通道一（实时超限预警）与通道二（水位趋势提示，不用高危红）
function isTrendChannel(row) {
  return row?.warningType === '水位趋势提示'
}

function levelTone(row) {
  if (isTrendChannel(row)) return 'info'
  const tag = WARNING_LEVEL_TAG[row?.warningLevel]
  if (tag === 'danger') return 'danger'
  if (tag === 'warning') return 'attention'
  return 'neutral'
}

const inspectorBadge = computed(() => {
  const row = current.value
  if (!row) return ''
  return [row.warningType, row.processStatus].filter(Boolean).join(' · ')
})

const inspectorBadgeTone = computed(() => {
  if (!current.value) return 'neutral'
  if (current.value.processStatus === '已处理') return 'success'
  return levelTone(current.value)
})

const formRules = computed(() => ({
  result:
    decision.value === '转隐患'
      ? [{ max: 500, message: '处理结果不超过 500 字', trigger: 'blur' }]
      : [
          {
            required: true,
            message: decision.value === '无需处理' ? '请填写无需处理的原因' : '请填写处理结果',
            trigger: 'blur',
          },
          { max: 500, message: '处理结果不超过 500 字', trigger: 'blur' },
        ],
  hazardTitle:
    decision.value === '转隐患'
      ? [
          { required: true, message: '请填写隐患标题', trigger: 'blur' },
          { max: 100, message: '标题不超过 100 字', trigger: 'blur' },
        ]
      : [],
}))

async function loadLogs(warningId) {
  logRecords.value = []
  if (!canManage.value || !warningId) return
  logLoading.value = true
  try {
    const data = await listLogs({ targetType: 'WARNING', targetId: warningId, current: 1, size: 20 })
    logRecords.value = data?.records ?? []
  } catch {
    logRecords.value = []
  } finally {
    logLoading.value = false
  }
}

function openInspector(row) {
  current.value = row
  decision.value = '已处理'
  result.value = ''
  hazardLevel.value = '一般'
  hazardTitle.value = `${row.warningType}转隐患：${workspace.nameOf(row.reservoirId)} ${formatTime(row.createTime)?.slice(0, 10) || ''}`.slice(0, 100)
  inspectorOpen.value = true
  loadLogs(row.id)
}

async function handleProcess() {
  if (!current.value) return
  await formRef.value.validate()
  saving.value = true
  try {
    const payload = {
      decision: decision.value,
      result: result.value || null,
      version: current.value.version ?? null,
    }
    if (decision.value === '转隐患') {
      payload.hazardTitle = hazardTitle.value
      payload.hazardLevel = hazardLevel.value
    }
    await processWarning(current.value.id, payload)
    ElMessage.success(decision.value === '转隐患' ? '已转入隐患台账，请前往隐患管理跟进' : '预警已处理')
    inspectorOpen.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function handleVoid(row) {
  try {
    const { value } = await ElMessageBox.prompt(
      '逻辑作废后该预警不再计入未处理队列，操作日志将永久保留。请输入作废原因：',
      '逻辑作废确认',
      {
        type: 'warning',
        confirmButtonText: '确认作废',
        cancelButtonText: '取消',
        inputPlaceholder: '例如：监测设备校准期间误触发',
        inputValidator: (v) => (v && v.trim() ? true : '请填写作废原因'),
      },
    )
    await voidWarning(row.id, { reason: value.trim() })
    ElMessage.success('已作废该预警记录')
    inspectorOpen.value = false
    await load()
  } catch {
    // cancelled
  }
}

function quickFilterStatus(status) {
  query.processStatus = query.processStatus === status ? null : status
  search()
}

watch([() => workspace.reservoirId, () => workspace.timePreset, () => workspace.customTimeRange], () => {
  inspectorOpen.value = false
  pagination.current = 1
  load()
})

onMounted(async () => {
  await workspace.ensureReservoirs()
  await load()
})
</script>

<template>
  <div class="response-workspace">
    <div class="response-main">
      <!-- 紧凑工具栏（标题已由顶栏承载） -->
      <section class="surface-panel">
        <div class="filter-bar">
          <div class="quick-pills" role="group" aria-label="处置状态快捷筛选">
            <button
              type="button"
              class="filter-pill"
              :class="{ 'is-active': !query.processStatus }"
              @click="query.processStatus = null; search()"
            >
              全部
            </button>
            <button
              v-for="st in WARNING_PROCESS_STATUS_OPTIONS"
              :key="st"
              type="button"
              class="filter-pill"
              :class="{ 'is-active': query.processStatus === st }"
              @click="quickFilterStatus(st)"
            >
              {{ st }}
            </button>
          </div>

          <div class="filter-controls">
            <el-select
              v-model="query.warningType"
              placeholder="全部预警类型"
              clearable
              size="default"
              style="width: 156px"
              @change="search"
            >
              <el-option v-for="t in WARNING_TYPE_OPTIONS" :key="t" :label="t" :value="t" />
            </el-select>
            <el-button v-if="isFiltered" @click="reset">重置</el-button>
            <el-button :icon="Refresh" @click="load">刷新</el-button>
          </div>
        </div>

        <div class="table-container">
          <el-table
            :data="records"
            v-loading="loading"
            highlight-current-row
            @row-click="openInspector"
          >
            <el-table-column label="触发时间" min-width="160" fixed="left" class-name="cell-numeric">
              <template #default="{ row }">
                <div class="time-cell">
                  <span>{{ formatTime(row.createTime) }}</span>
                  <span v-if="row.triggerCount > 1" class="fold-tag">
                    持续越限 ×{{ row.triggerCount }}
                    <template v-if="row.lastTriggerTime"> · {{ formatTime(row.lastTriggerTime)?.slice(5, 16) }}</template>
                  </span>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="水库" min-width="118">
              <template #default="{ row }">{{ workspace.nameOf(row.reservoirId) }}</template>
            </el-table-column>

            <el-table-column label="通道与类型" min-width="162">
              <template #default="{ row }">
                <div class="channel-cell">
                  <span class="channel-tag" :class="isTrendChannel(row) ? 'channel-tag--c2' : 'channel-tag--c1'">
                    {{ isTrendChannel(row) ? '通道二' : '通道一' }}
                  </span>
                  <span class="channel-type-text">{{ row.warningType }}</span>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="等级" width="84">
              <template #default="{ row }">
                <span class="atlas-pill" :class="`atlas-pill--${levelTone(row)}`">
                  <i class="atlas-pill-dot" aria-hidden="true" />
                  {{ row.warningLevel || '—' }}
                </span>
              </template>
            </el-table-column>

            <el-table-column label="监测值 / 阈值" min-width="128" align="right" class-name="cell-numeric">
              <template #default="{ row }">
                <span class="metric-pair">
                  <b>{{ row.warningValue ?? '—' }}</b>
                  <span class="metric-pair-sep">/</span>
                  <span class="metric-pair-threshold">{{ row.warningThreshold ?? '—' }}</span>
                </span>
              </template>
            </el-table-column>

            <el-table-column prop="warningContent" label="预警内容" min-width="180" show-overflow-tooltip />

            <el-table-column label="状态" width="82">
              <template #default="{ row }">
                <el-tag :type="WARNING_PROCESS_STATUS_TAG[row.processStatus] || 'info'" size="small" disable-transitions>
                  {{ row.processStatus }}
                </el-tag>
              </template>
            </el-table-column>

            <el-table-column label="处置结果" min-width="104" show-overflow-tooltip>
              <template #default="{ row }">{{ row.processResult || '—' }}</template>
            </el-table-column>

            <el-table-column label="操作" width="112" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click.stop="openInspector(row)">
                  {{ canManage && row.processStatus === '未处理' ? '处置' : '查看' }}
                </el-button>
                <el-button
                  v-if="canManage"
                  link
                  type="warning"
                  @click.stop="handleVoid(row)"
                >
                  作废
                </el-button>
              </template>
            </el-table-column>

            <template #empty>
              <TableState
                :loading="loading"
                :error="error"
                :is-filtered="isFiltered || workspace.reservoirId != null"
                empty-text="当前时间窗内暂无预警记录"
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

    <!-- 右侧防汛应急响应工单 Inspector -->
    <ObjectInspector
      v-model="inspectorOpen"
      :title="current ? `${workspace.nameOf(current.reservoirId)} · 预警工单` : '预警工单'"
      :subtitle="current ? `编号 #${current.id} · ${formatTime(current.createTime)}` : ''"
      :badge="inspectorBadge"
      :badge-tone="inspectorBadgeTone"
      width="440px"
    >
      <template v-if="current">
        <div class="wo-section">
          <div class="wo-section-title">告警事实</div>
          <p class="wo-content">{{ current.warningContent }}</p>
          <div class="wo-meta-grid">
            <div class="wo-meta-item">
              <label>触发通道</label>
              <span>{{ isTrendChannel(current) ? '通道二（趋势提示）' : '通道一（实时越限）' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>预警等级</label>
              <span>{{ current.warningLevel || '—' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>监测值 / 阈值</label>
              <span class="cell-numeric">{{ current.warningValue ?? '—' }} / {{ current.warningThreshold ?? '—' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>连续触发折叠</label>
              <span class="cell-numeric">
                {{ current.triggerCount || 1 }} 次
                <template v-if="current.lastTriggerTime">（最近 {{ formatTime(current.lastTriggerTime) }}）</template>
              </span>
            </div>
            <div v-if="current.processDecision" class="wo-meta-item">
              <label>处置方式</label>
              <span>{{ current.processDecision }}</span>
            </div>
            <div v-if="current.hazardId" class="wo-meta-item">
              <label>已转入隐患</label>
              <el-button link type="primary" size="small" @click="router.push('/hazard')">
                隐患 #{{ current.hazardId }} →
              </el-button>
            </div>
          </div>
        </div>

        <!-- 真实时间戳生命周期 -->
        <div class="wo-section">
          <div class="wo-section-title">工单节点</div>
          <ol class="lifecycle-list">
            <li>
              <span>立案触发</span>
              <b class="cell-numeric">{{ formatTime(current.createTime) || '—' }}</b>
            </li>
            <li v-if="current.lastTriggerTime && current.triggerCount > 1">
              <span>最近再次触发</span>
              <b class="cell-numeric">{{ formatTime(current.lastTriggerTime) }}</b>
            </li>
            <li>
              <span>归档处理时间</span>
              <b class="cell-numeric">{{ current.processTime ? formatTime(current.processTime) : '待处置' }}</b>
            </li>
          </ol>
        </div>

        <!-- 仅未处理 + 管理权限时显示处置表单 -->
        <div v-if="canManage && current.processStatus === '未处理'" class="wo-section">
          <div class="wo-section-title">应急处置决策</div>
          <div class="wo-notes" role="group" aria-label="处置措施快速填充">
            <button
              v-for="note in quickNotes"
              :key="note"
              type="button"
              class="wo-note"
              @click="result = note"
            >
              {{ note }}
            </button>
          </div>

          <el-form
            ref="formRef"
            :model="{ result, decision, hazardTitle }"
            :rules="formRules"
            label-position="top"
          >
            <el-form-item label="处理方式">
              <el-radio-group v-model="decision">
                <el-radio-button value="已处理">直接处理</el-radio-button>
                <el-radio-button value="无需处理">无需处理</el-radio-button>
                <el-radio-button value="转隐患">转隐患跟进</el-radio-button>
              </el-radio-group>
            </el-form-item>

            <el-form-item v-if="decision === '转隐患'" label="隐患标题" prop="hazardTitle">
              <el-input v-model="hazardTitle" maxlength="100" show-word-limit placeholder="可改写转出隐患标题" />
            </el-form-item>

            <el-form-item v-if="decision === '转隐患'" label="隐患等级">
              <el-radio-group v-model="hazardLevel">
                <el-radio-button v-for="lv in HAZARD_LEVEL_OPTIONS" :key="lv" :value="lv">{{ lv }}</el-radio-button>
              </el-radio-group>
            </el-form-item>

            <el-form-item label="处置措施与结论" prop="result">
              <el-input
                v-model="result"
                type="textarea"
                :rows="3"
                maxlength="500"
                show-word-limit
                :placeholder="decision === '转隐患' ? '可补充说明（转出后在隐患工作区闭环）' : decision === '无需处理' ? '填写无需处理原因' : '填写现场处置措施与结果'"
              />
            </el-form-item>
          </el-form>
        </div>

        <div v-else-if="current.processResult" class="wo-section">
          <div class="wo-section-title">已归档处置结论</div>
          <p class="wo-content">{{ current.processResult }}</p>
        </div>

        <!-- 审计轨迹 -->
        <div v-if="canManage" class="wo-section" v-loading="logLoading">
          <div class="wo-section-title">操作审计轨迹</div>
          <el-timeline v-if="logRecords.length" class="compact-timeline">
            <el-timeline-item
              v-for="log in logRecords"
              :key="log.id"
              :timestamp="formatTime(log.createTime)"
              placement="top"
            >
              <div class="log-head">
                <strong>{{ log.action }}</strong>
                <span>{{ log.userName }}</span>
              </div>
              <div v-if="log.detail" class="log-detail">{{ log.detail }}</div>
            </el-timeline-item>
          </el-timeline>
          <p v-else class="panel-muted">暂无关联操作记录。</p>
        </div>
      </template>

      <template #footer>
        <el-button @click="inspectorOpen = false">关闭</el-button>
        <el-button
          v-if="canManage && current"
          type="warning"
          plain
          :icon="CircleClose"
          @click="handleVoid(current)"
        >
          逻辑作废
        </el-button>
        <el-button
          v-if="canManage && current?.processStatus === '未处理'"
          type="primary"
          :loading="saving"
          @click="handleProcess"
        >
          确认处置
        </el-button>
      </template>
    </ObjectInspector>
  </div>
</template>

<style scoped>
.response-workspace {
  display: flex;
  align-items: stretch;
  min-height: calc(100vh - var(--atlas-topbar-height) - 40px);
}

.response-main {
  flex: 1 1 auto;
  min-width: 0;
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
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-3);
  padding: var(--app-space-3) var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.quick-pills {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.filter-pill {
  padding: 5px 12px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-pill);
  background: var(--paper-surface);
  color: var(--atlas-ink-muted);
  font-size: var(--app-font-caption);
  cursor: pointer;
  transition: background-color var(--app-duration-fast) var(--app-ease), border-color var(--app-duration-fast) var(--app-ease);
}

.filter-pill.is-active {
  background: var(--basin-green);
  border-color: var(--basin-green);
  color: var(--paper-surface);
  font-weight: 500;
}

.filter-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-2);
}

.table-container {
  padding: 0 var(--app-space-4) var(--app-space-4);
}

.table-container :deep(.el-table__row) {
  cursor: pointer;
}

.time-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.fold-tag {
  display: inline-block;
  width: fit-content;
  padding: 1px 6px;
  border-radius: var(--app-radius-pill);
  background: var(--status-danger-bg);
  color: var(--status-danger-text);
  font-size: 11px;
  font-weight: 600;
}

.channel-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}

.channel-tag {
  padding: 1px 6px;
  border-radius: var(--app-radius-sm);
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
  flex-shrink: 0;
}

.channel-type-text {
  white-space: nowrap;
}

.channel-tag--c1 {
  background: var(--status-danger-bg);
  color: var(--status-danger-text);
}

.channel-tag--c2 {
  background: var(--info-slate-bg);
  color: var(--info-slate-text);
}

.wo-content {
  margin: 0 0 var(--app-space-3);
  font-size: var(--app-font-label);
  color: var(--atlas-ink);
  line-height: 1.6;
}

.lifecycle-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.lifecycle-list li {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: var(--app-space-3);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.lifecycle-list b {
  color: var(--atlas-ink);
  font-weight: 500;
}

.wo-notes {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: var(--app-space-3);
}

.wo-note {
  padding: 4px 8px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-sm);
  background: var(--paper-subtle);
  color: var(--atlas-ink);
  font-size: 11.5px;
  cursor: pointer;
  text-align: left;
}

.wo-note:hover {
  border-color: var(--basin-green);
  background: var(--water-mist);
}

.compact-timeline {
  padding-left: 4px;
}

.log-head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: var(--app-font-caption);
}

.log-head span,
.log-detail,
.panel-muted {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}
</style>
