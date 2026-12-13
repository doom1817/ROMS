<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleClose, Grid, List, Plus, Refresh } from '@element-plus/icons-vue'
import {
  assignHazard,
  createHazard,
  listHazards,
  recheckHazard,
  submitHazard,
  voidHazard,
} from '@/api/hazard'
import { listLogs } from '@/api/log'
import { listAttachments } from '@/api/file'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useUserOptions } from '@/composables/useUserOptions'
import { useWorkspaceStore } from '@/stores/workspace'
import {
  HAZARD_LEVEL_OPTIONS,
  HAZARD_LEVEL_TAG,
  HAZARD_PROCESS_STATUS_OPTIONS,
  HAZARD_PROCESS_STATUS_TAG,
  HAZARD_SOURCE_TAG,
  HAZARD_SOURCE_TEXT,
} from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'
import ImageUploader from '@/components/ImageUploader.vue'
import ObjectInspector from '@/components/ObjectInspector.vue'

const route = useRoute()
const router = useRouter()
const workspace = useWorkspaceStore()
const { canManage } = usePermission()
const { options: userOptions, load: loadUsers, nameOf: userNameOf, labelOf: userLabelOf } = useUserOptions()

// ---- 视图切换：表格（默认）与 4 列工作流看板 ----
const viewMode = ref('table') // 'table' | 'board'
const boardLoading = ref(false)
const boardRecords = ref([])
const boardTotal = ref(0)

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
  (params) =>
    listHazards({
      ...params,
      reservoirId: workspace.reservoirId || undefined,
      hazardLevel: query.hazardLevel || undefined,
      processStatus: query.processStatus || undefined,
      assigneeId: query.assigneeId || undefined,
      overdueOnly: query.overdueOnly || undefined,
    }),
  { hazardLevel: null, processStatus: null, assigneeId: null, overdueOnly: false },
)

async function loadBoard() {
  if (viewMode.value !== 'board') return
  boardLoading.value = true
  try {
    const res = await listHazards({
      current: 1,
      size: 100,
      reservoirId: workspace.reservoirId || undefined,
      hazardLevel: query.hazardLevel || undefined,
      assigneeId: query.assigneeId || undefined,
      overdueOnly: query.overdueOnly || undefined,
    })
    boardRecords.value = res?.records || []
    boardTotal.value = res?.total ?? boardRecords.value.length
  } finally {
    boardLoading.value = false
  }
}

const boardColumns = computed(() =>
  HAZARD_PROCESS_STATUS_OPTIONS.map((status) => ({
    status,
    items: boardRecords.value.filter((h) => h.processStatus === status),
  })),
)

function isOverdue(row) {
  if (!row?.dueDate || row.processStatus === '已处理') return false
  return String(row.dueDate) < new Date().toISOString().slice(0, 10)
}

function sourceLabel(row) {
  const key = row?.sourceType || 'MANUAL'
  const base = HAZARD_SOURCE_TEXT[key] || '人工上报'
  if (key === 'INSPECTION' && row?.inspectionId) return `${base} #${row.inspectionId}`
  return base
}

function sourceTagType(row) {
  return HAZARD_SOURCE_TAG[row?.sourceType || 'MANUAL'] || 'info'
}

// ---- 上报隐患弹窗 ----
const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref()
const form = reactive({
  attachmentIds: [],
  reservoirId: null,
  hazardTitle: '',
  hazardContent: '',
  hazardLevel: '一般',
  location: '',
})

const rules = {
  reservoirId: [{ required: true, message: '请选择所属水库', trigger: 'change' }],
  hazardTitle: [
    { required: true, message: '请输入隐患标题', trigger: 'blur' },
    { max: 100, message: '标题不超过 100 字', trigger: 'blur' },
  ],
  hazardContent: [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
  location: [{ max: 200, message: '位置不超过 200 字', trigger: 'blur' }],
}

function openCreate() {
  Object.assign(form, {
    reservoirId: workspace.reservoirId,
    hazardTitle: '',
    hazardContent: '',
    hazardLevel: '一般',
    location: '',
    attachmentIds: [],
  })
  dialogVisible.value = true
}

async function handleCreate() {
  await formRef.value.validate()
  saving.value = true
  try {
    await createHazard({
      reservoirId: form.reservoirId,
      hazardTitle: form.hazardTitle,
      hazardContent: form.hazardContent || null,
      hazardLevel: form.hazardLevel,
      location: form.location || null,
      attachmentIds: form.attachmentIds.map((item) => item.fileId),
    })
    ElMessage.success('隐患上报成功')
    dialogVisible.value = false
    await reloadCurrentView()
  } finally {
    saving.value = false
  }
}

// ---- 右侧隐患档案与处置工作台（ObjectInspector）----
const inspectorOpen = ref(false)
const current = ref(null)
const processSaving = ref(false)
const assignForm = reactive({ assigneeId: null, dueDate: null, priority: '一般' })
const submitForm = reactive({ result: '' })
const recheckForm = reactive({ passed: true, result: '' })
const attachments = ref([])
const logRecords = ref([])
const detailLoading = ref(false)

const quickNotes = [
  '已组织现场处置并清除隐患',
  '已更换受损部件并复测合格',
  '已设置警戒标识并加强巡查',
  '已核实为误报，无需处置',
]

const action = computed(() => {
  const status = current.value?.processStatus
  if (status === '待处理') return canManage.value ? 'assign' : 'readonly'
  if (status === '处理中') return 'submit'
  if (status === '待复核') return canManage.value ? 'recheck' : 'readonly'
  return 'done'
})

const timeline = computed(() => {
  const h = current.value
  if (!h) return []
  const items = []
  if (h.reportTime) items.push({ label: '上报登记', time: h.reportTime, desc: h.hazardTitle })
  if (h.assignTime) items.push({ label: '分派责任人', time: h.assignTime, desc: `责任人：${userNameOf(h.assigneeId)} · 内部优先级：${h.priority ?? '一般'}` })
  if (h.submitTime) items.push({ label: '提交整改结果', time: h.submitTime, desc: h.handleResult })
  if (h.recheckTime) items.push({ label: h.recheckPassed ? '复核通过' : '复核退回', time: h.recheckTime, desc: h.recheckResult })
  if (h.handleTime) items.push({ label: '闭环归档', time: h.handleTime, desc: h.closeType === 'direct' ? '经核实无需处理，直通关闭' : '复核通过后闭环' })
  return items
})

const inspectorBadgeTone = computed(() => {
  const s = current.value?.processStatus
  if (s === '已处理') return 'success'
  if (s === '待处理') return 'danger'
  if (s === '处理中') return 'attention'
  return 'info'
})

async function openInspector(row) {
  current.value = row
  Object.assign(assignForm, {
    assigneeId: row.assigneeId || null,
    dueDate: row.dueDate || null,
    priority: row.priority || '一般',
  })
  Object.assign(submitForm, { result: '' })
  Object.assign(recheckForm, { passed: true, result: '' })
  inspectorOpen.value = true
  detailLoading.value = true
  attachments.value = []
  logRecords.value = []
  try {
    const tasks = [listAttachments('HAZARD', row.id)]
    if (canManage.value) {
      tasks.push(listLogs({ targetType: 'HAZARD', targetId: row.id, current: 1, size: 30 }))
    }
    const [attRes, logRes] = await Promise.allSettled(tasks)
    attachments.value = attRes.status === 'fulfilled' ? attRes.value || [] : []
    logRecords.value = logRes && logRes.status === 'fulfilled' ? logRes.value?.records || [] : []
  } finally {
    detailLoading.value = false
  }
}

async function handleAction() {
  if (!current.value) return
  processSaving.value = true
  try {
    const id = current.value.id
    const version = current.value.version ?? null
    if (action.value === 'assign') {
      await assignHazard(id, {
        assigneeId: assignForm.assigneeId,
        dueDate: assignForm.dueDate,
        priority: assignForm.priority,
        version,
      })
    } else if (action.value === 'submit') {
      if (!submitForm.result.trim()) {
        ElMessage.warning('请填写整改处理结果')
        return
      }
      await submitHazard(id, { result: submitForm.result.trim(), version })
    } else if (action.value === 'recheck') {
      await recheckHazard(id, {
        passed: recheckForm.passed,
        result: recheckForm.result.trim() || null,
        version,
      })
    }
    ElMessage.success('隐患流转操作成功')
    inspectorOpen.value = false
    await reloadCurrentView()
  } finally {
    processSaving.value = false
  }
}

async function handleVoid(row) {
  try {
    const { value } = await ElMessageBox.prompt(
      '逻辑作废后该隐患将不再计入未闭环统计与看板，操作审计日志永久保留。请输入作废原因：',
      '逻辑作废确认',
      {
        type: 'warning',
        confirmButtonText: '确认作废',
        cancelButtonText: '取消',
        inputPlaceholder: '例如：重复上报 / 现场核查不属实',
        inputValidator: (v) => (v && v.trim() ? true : '请填写作废原因'),
      },
    )
    await voidHazard(row.id, { reason: value.trim() })
    ElMessage.success('已作废该隐患记录')
    inspectorOpen.value = false
    await reloadCurrentView()
  } catch {
    // cancelled
  }
}

async function reloadCurrentView() {
  if (viewMode.value === 'board') {
    await loadBoard()
  } else {
    await load()
  }
}

function handleSearch() {
  if (viewMode.value === 'board') {
    loadBoard()
  } else {
    search()
  }
}

function handleReset() {
  reset()
  if (viewMode.value === 'board') loadBoard()
}

watch(viewMode, (mode) => {
  if (mode === 'board') loadBoard()
  else load()
})

watch(
  () => workspace.reservoirId,
  () => {
    inspectorOpen.value = false
    pagination.current = 1
    reloadCurrentView()
  },
)

onMounted(async () => {
  await Promise.all([workspace.ensureReservoirs(), loadUsers()])
  await load()
  if (route.query.action === 'create') {
    openCreate()
    router.replace({ path: '/hazard' })
  }
})
</script>

<template>
  <div class="hazard-workspace">
    <div class="hazard-main">
      <section class="surface-panel">
        <!-- 紧凑单行筛选与操作条 -->
        <div class="filter-bar filter-bar--split">
          <div class="filter-controls">
            <el-select
              v-model="query.hazardLevel"
              placeholder="全部等级"
              clearable
              style="width: 118px"
              @change="handleSearch"
            >
              <el-option v-for="lv in HAZARD_LEVEL_OPTIONS" :key="lv" :label="lv" :value="lv" />
            </el-select>

            <el-select
              v-if="viewMode === 'table'"
              v-model="query.processStatus"
              placeholder="全部状态"
              clearable
              style="width: 118px"
              @change="handleSearch"
            >
              <el-option v-for="st in HAZARD_PROCESS_STATUS_OPTIONS" :key="st" :label="st" :value="st" />
            </el-select>

            <el-select
              v-if="canManage"
              v-model="query.assigneeId"
              placeholder="全部责任人"
              clearable
              filterable
              style="width: 168px"
              @change="handleSearch"
            >
              <el-option
                v-for="u in userOptions"
                :key="u.id"
                :label="userLabelOf(u)"
                :value="u.id"
              />
            </el-select>

            <el-checkbox v-model="query.overdueOnly" @change="handleSearch">逾期</el-checkbox>
            <el-button v-if="isFiltered" @click="handleReset">重置</el-button>
          </div>

          <div class="workspace-actions">
            <el-radio-group v-model="viewMode" size="default" aria-label="视图切换">
              <el-radio-button value="table">
                <el-icon><List /></el-icon>
                <span>表格</span>
              </el-radio-button>
              <el-radio-button value="board">
                <el-icon><Grid /></el-icon>
                <span>看板</span>
              </el-radio-button>
            </el-radio-group>
            <el-button :icon="Refresh" @click="reloadCurrentView">刷新</el-button>
            <el-button type="primary" :icon="Plus" @click="openCreate">上报隐患</el-button>
          </div>
        </div>

        <!-- 表格视图 -->
        <div v-if="viewMode === 'table'" class="table-container">
          <el-table :data="records" v-loading="loading" highlight-current-row @row-click="openInspector">
            <el-table-column label="上报时间" min-width="144" fixed="left" class-name="cell-numeric">
              <template #default="{ row }">{{ formatTime(row.reportTime) }}</template>
            </el-table-column>
            <el-table-column label="水库" min-width="104">
              <template #default="{ row }">{{ workspace.nameOf(row.reservoirId) }}</template>
            </el-table-column>
            <el-table-column prop="hazardTitle" label="隐患标题" min-width="160" show-overflow-tooltip />
            <el-table-column label="来源" width="108">
              <template #default="{ row }">
                <el-tag size="small" :type="sourceTagType(row)" disable-transitions>{{ sourceLabel(row) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="等级" width="68">
              <template #default="{ row }">
                <el-tag size="small" :type="HAZARD_LEVEL_TAG[row.hazardLevel] || 'info'" disable-transitions>{{ row.hazardLevel }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="处理状态" width="82">
              <template #default="{ row }">
                <el-tag size="small" :type="HAZARD_PROCESS_STATUS_TAG[row.processStatus] || 'info'" disable-transitions>
                  {{ row.processStatus }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="责任人" width="90">
              <template #default="{ row }">{{ row.assigneeId ? userNameOf(row.assigneeId) : '—' }}</template>
            </el-table-column>
            <el-table-column label="办理期限" width="122" class-name="cell-numeric">
              <template #default="{ row }">
                <span>{{ row.dueDate || '—' }}</span>
                <el-tag v-if="isOverdue(row)" type="danger" size="small" class="overdue-inline" disable-transitions>逾期</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="location" label="位置" min-width="116" show-overflow-tooltip />
            <el-table-column label="操作" width="126" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click.stop="openInspector(row)">
                  {{ row.processStatus === '已处理' ? '查看档案' : '处理 / 查看' }}
                </el-button>
                <el-button v-if="canManage" link type="warning" @click.stop="handleVoid(row)">作废</el-button>
              </template>
            </el-table-column>

            <template #empty>
              <TableState
                :loading="loading"
                :error="error"
                :is-filtered="isFiltered || workspace.reservoirId != null"
                empty-text="暂无隐患记录"
                create-text="上报隐患"
                can-create
                @retry="load"
                @reset="handleReset"
                @create="openCreate"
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

        <!-- 4 列工作流看板视图 -->
        <div v-else v-loading="boardLoading">
          <div v-if="boardTotal > boardRecords.length" class="truncation-notice">
            <el-alert
              type="warning"
              :closable="false"
              show-icon
              :title="`当前筛选共有 ${boardTotal} 条隐患，看板仅展示前 ${boardRecords.length} 条；请缩小筛选条件或切换至「台账表格」分页查看全部。`"
            />
          </div>
          <div class="kanban-board">
            <div v-for="col in boardColumns" :key="col.status" class="kanban-col">
            <header class="kanban-col-head">
              <span class="kanban-col-title">{{ col.status }}</span>
              <span class="kanban-col-count cell-numeric">{{ col.items.length }}</span>
            </header>
            <div class="kanban-col-body">
              <button
                v-for="item in col.items"
                :key="item.id"
                type="button"
                class="kanban-card"
                :class="{ 'is-selected': current?.id === item.id && inspectorOpen }"
                @click="openInspector(item)"
              >
                <div class="kanban-card-top">
                  <el-tag size="small" :type="HAZARD_LEVEL_TAG[item.hazardLevel] || 'info'">{{ item.hazardLevel }}</el-tag>
                  <el-tag size="small" :type="sourceTagType(item)">{{ sourceLabel(item) }}</el-tag>
                  <el-tag v-if="isOverdue(item)" size="small" type="danger">逾期</el-tag>
                </div>
                <strong class="kanban-card-title">{{ item.hazardTitle }}</strong>
                <div class="kanban-card-meta">
                  <span>{{ workspace.nameOf(item.reservoirId) }}</span>
                  <span v-if="item.dueDate" class="cell-numeric">期限 {{ item.dueDate }}</span>
                </div>
              </button>
              <p v-if="!col.items.length" class="kanban-empty">暂无记录</p>
            </div>
          </div>
          </div>
        </div>
      </section>
    </div>

    <!-- 右侧隐患档案与处置工作台 Inspector -->
    <ObjectInspector
      v-model="inspectorOpen"
      :title="current?.hazardTitle || '隐患档案'"
      :subtitle="current ? `${workspace.nameOf(current.reservoirId)} · #${current.id}` : ''"
      :badge="current?.processStatus || ''"
      :badge-tone="inspectorBadgeTone"
      :loading="detailLoading"
      width="450px"
    >
      <template v-if="current">
        <div class="wo-section">
          <div class="wo-section-title">隐患基础档案</div>
          <div class="badge-strip">
            <el-tag size="small" :type="HAZARD_LEVEL_TAG[current.hazardLevel] || 'info'">
              隐患等级：{{ current.hazardLevel }}
            </el-tag>
            <el-tag size="small" :type="sourceTagType(current)">{{ sourceLabel(current) }}</el-tag>
            <el-tag v-if="isOverdue(current)" size="small" type="danger">已逾期</el-tag>
          </div>
          <p v-if="current.hazardContent" class="wo-content">{{ current.hazardContent }}</p>
          <div class="wo-meta-grid">
            <div class="wo-meta-item">
              <label>隐患位置</label>
              <span>{{ current.location || '未填写' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>责任人</label>
              <span>{{ current.assigneeId ? userNameOf(current.assigneeId) : '未分派' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>办理期限</label>
              <span class="cell-numeric">{{ current.dueDate || '未设定' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>内部参考优先级</label>
              <span>{{ current.priority || '一般' }} <small class="priority-note">（非国标等级）</small></span>
            </div>
          </div>
        </div>

        <!-- 现场照片 -->
        <div v-if="attachments.length" class="wo-section">
          <div class="wo-section-title">现场照片（{{ attachments.length }}）</div>
          <div class="photo-grid">
            <el-image
              v-for="(att, idx) in attachments"
              :key="att.id"
              :src="att.url"
              :preview-src-list="attachments.map((a) => a.url)"
              :initial-index="idx"
              fit="cover"
              class="photo-thumb"
            />
          </div>
        </div>

        <!-- 处置表单区（按状态与角色渲染，保留 version 透传） -->
        <div v-if="action !== 'done' && action !== 'readonly'" class="wo-section">
          <div class="wo-section-title">
            {{ action === 'assign' ? '分派责任人与期限' : action === 'submit' ? '提交整改处理结果' : '管理复核与闭环' }}
          </div>

          <el-form v-if="action === 'assign'" label-position="top">
            <el-form-item label="指派责任人（仅显示启用员工）">
              <el-select
                v-model="assignForm.assigneeId"
                placeholder="选择责任人"
                filterable
                clearable
                style="width: 100%"
              >
                <el-option
                  v-for="u in userOptions"
                  :key="u.id"
                  :label="userLabelOf(u)"
                  :value="u.id"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="办理期限">
              <el-date-picker
                v-model="assignForm.dueDate"
                type="date"
                value-format="YYYY-MM-DD"
                placeholder="选择日期"
                style="width: 100%"
              />
            </el-form-item>
            <el-form-item label="内部参考优先级（用于内部排班参考，不替代隐患等级）">
              <el-radio-group v-model="assignForm.priority">
                <el-radio-button value="一般">一般</el-radio-button>
                <el-radio-button value="紧急">紧急</el-radio-button>
              </el-radio-group>
            </el-form-item>
          </el-form>

          <el-form v-else-if="action === 'submit'" label-position="top">
            <div class="wo-notes">
              <button v-for="n in quickNotes" :key="n" type="button" class="wo-note" @click="submitForm.result = n">
                {{ n }}
              </button>
            </div>
            <el-form-item label="处理结果说明">
              <el-input
                v-model="submitForm.result"
                type="textarea"
                :rows="3"
                maxlength="500"
                show-word-limit
                placeholder="写明现场整改措施与完成情况"
              />
            </el-form-item>
          </el-form>

          <el-form v-else label-position="top">
            <el-form-item label="复核结论">
              <el-radio-group v-model="recheckForm.passed">
                <el-radio-button :value="true">通过并闭环</el-radio-button>
                <el-radio-button :value="false">退回重新处理</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="复核意见">
              <el-input
                v-model="recheckForm.result"
                type="textarea"
                :rows="3"
                maxlength="500"
                show-word-limit
                placeholder="填写通过确认说明或退回整改要求"
              />
            </el-form-item>
          </el-form>
        </div>

        <!-- 真实时间戳流转记录 -->
        <div class="wo-section">
          <div class="wo-section-title">闭环时间线</div>
          <el-timeline class="compact-timeline">
            <el-timeline-item
              v-for="(item, idx) in timeline"
              :key="idx"
              :timestamp="formatTime(item.time)"
              placement="top"
            >
              <strong>{{ item.label }}</strong>
              <div v-if="item.desc" class="log-detail">{{ item.desc }}</div>
            </el-timeline-item>
          </el-timeline>
        </div>

        <!-- 审计日志 -->
        <div v-if="canManage && logRecords.length" class="wo-section">
          <div class="wo-section-title">操作审计日志</div>
          <el-timeline class="compact-timeline">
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
          v-if="action !== 'done' && action !== 'readonly'"
          type="primary"
          :loading="processSaving"
          @click="handleAction"
        >
          {{ action === 'assign' ? '确认分派' : action === 'submit' ? '提交整改' : '确认复核' }}
        </el-button>
      </template>
    </ObjectInspector>

    <!-- 上报隐患弹窗 -->
    <el-dialog v-model="dialogVisible" width="560px" destroy-on-close title="上报工程隐患">
      <p class="dialog-hint">上报人默认为当前登录用户，提交后进入「待处理」队列。</p>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="92px">
        <el-form-item label="所属水库" prop="reservoirId">
          <el-select v-model="form.reservoirId" placeholder="请选择水库" filterable style="width: 100%">
            <el-option
              v-for="item in workspace.reservoirs"
              :key="item.id"
              :label="item.reservoirName"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="隐患标题" prop="hazardTitle">
          <el-input v-model="form.hazardTitle" maxlength="100" placeholder="简明概括隐患现象" />
        </el-form-item>
        <el-form-item label="隐患等级" prop="hazardLevel">
          <el-radio-group v-model="form.hazardLevel">
            <el-radio-button v-for="lv in HAZARD_LEVEL_OPTIONS" :key="lv" :value="lv">{{ lv }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="隐患位置" prop="location">
          <el-input v-model="form.location" maxlength="200" placeholder="如：溢洪道左岸、背水坡桩号 0+320" />
        </el-form-item>
        <el-form-item label="隐患内容" prop="hazardContent">
          <el-input
            v-model="form.hazardContent"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            placeholder="位置、现象、影响范围与建议措施"
          />
        </el-form-item>
        <el-form-item label="现场照片">
          <ImageUploader v-model="form.attachmentIds" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleCreate">提交上报</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.hazard-workspace {
  display: flex;
  align-items: stretch;
  min-height: calc(100vh - var(--atlas-topbar-height) - 40px);
}

.hazard-main {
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

.workspace-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-2);
}

.workspace-actions :deep(.el-radio-button__inner) {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.surface-panel {
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.filter-bar {
  padding: var(--app-space-3) var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.filter-bar--split {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2) var(--app-space-3);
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

.overdue-inline {
  margin-left: 6px;
}

.truncation-notice {
  padding: var(--app-space-3) var(--app-space-4) 0;
  background: var(--stone-canvas);
}

/* ---- 4 列流转看板 ---- */
.kanban-board {
  display: grid;
  grid-template-columns: repeat(4, minmax(220px, 1fr));
  gap: var(--app-space-3);
  padding: var(--app-space-4);
  overflow-x: auto;
  background: var(--stone-canvas);
}

.kanban-col {
  display: flex;
  flex-direction: column;
  background: var(--paper-subtle);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-md);
  min-height: 360px;
}

.kanban-col-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  border-bottom: 1px solid var(--contour-line-light);
  font-size: var(--app-font-label);
  font-weight: 600;
  color: var(--atlas-ink);
}

.kanban-col-count {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.kanban-col-body {
  display: flex;
  flex-direction: column;
  gap: var(--app-space-2);
  padding: var(--app-space-2);
}

.kanban-card {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 12px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-md);
  background: var(--paper-surface);
  text-align: left;
  cursor: pointer;
  transition: border-color var(--app-duration-fast) var(--app-ease), background-color var(--app-duration-fast) var(--app-ease);
}

.kanban-card:hover {
  border-color: var(--basin-green);
}

.kanban-card.is-selected {
  border-color: var(--basin-green);
  background: var(--water-mist);
}

.kanban-card-top {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.kanban-card-title {
  font-size: var(--app-font-label);
  font-weight: 600;
  color: var(--atlas-ink);
  line-height: 1.4;
}

.kanban-card-meta {
  display: flex;
  justify-content: space-between;
  gap: 6px;
  font-size: 11px;
  color: var(--atlas-ink-muted);
}

.kanban-empty {
  margin: 16px 0;
  text-align: center;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-subtle);
}

/* ---- Inspector 内部样式 ---- */
.badge-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: var(--app-space-2);
}

.wo-content {
  margin: 0 0 var(--app-space-3);
  font-size: var(--app-font-label);
  color: var(--atlas-ink);
  line-height: 1.6;
}

.priority-note {
  color: var(--atlas-ink-subtle);
  font-size: 11px;
}

.photo-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.photo-thumb {
  width: 100%;
  height: 82px;
  border-radius: var(--app-radius-sm);
  border: 1px solid var(--contour-line);
}

.wo-notes {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: var(--app-space-2);
}

.wo-note {
  padding: 4px 8px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-sm);
  background: var(--paper-subtle);
  color: var(--atlas-ink);
  font-size: 11.5px;
  cursor: pointer;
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
  gap: 8px;
  font-size: var(--app-font-caption);
}

.log-head span,
.log-detail {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

@media (max-width: 992px) {
  .kanban-board {
    grid-template-columns: repeat(2, minmax(220px, 1fr));
  }
}

@media (max-width: 600px) {
  .kanban-board {
    grid-template-columns: 1fr;
  }
}
</style>
