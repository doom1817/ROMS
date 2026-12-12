<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { assignHazard, createHazard, listHazards, recheckHazard, submitHazard } from '@/api/hazard'
import { listLogs } from '@/api/log'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useReservoirOptions } from '@/composables/useReservoirOptions'
import {
  HAZARD_LEVEL_OPTIONS,
  HAZARD_LEVEL_TAG,
  HAZARD_PROCESS_STATUS_OPTIONS,
  HAZARD_PROCESS_STATUS_TAG,
} from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'
import ImageUploader from '@/components/ImageUploader.vue'

const { canManage } = usePermission()

const { options: reservoirOptions, load: loadOptions, nameOf } = useReservoirOptions()

const levelOptions = HAZARD_LEVEL_OPTIONS
const levelTagType = HAZARD_LEVEL_TAG
const processStatusOptions = HAZARD_PROCESS_STATUS_OPTIONS
const statusTagType = HAZARD_PROCESS_STATUS_TAG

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
} = usePagedList(listHazards, { reservoirId: null, hazardLevel: null, processStatus: null, assigneeId: null, overdueOnly: false })

function isOverdue(row) {
  if (!row.dueDate || row.processStatus === '已处理') return false
  return String(row.dueDate) < new Date().toISOString().slice(0, 10)
}

onMounted(async () => {
  await loadOptions()
  await load()
})

// ---- 上报隐患 ----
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
    reservoirId: query.reservoirId,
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
    ElMessage.success('上报成功')
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

// ---- 处置隐患（待处理→处理中→已处理，允许待处理直通已处理）----
const processVisible = ref(false)
const processSaving = ref(false)
const current = ref(null)
const assignForm = reactive({ assigneeId: null, dueDate: null, priority: '一般' })
const submitForm = reactive({ result: '' })
const recheckForm = reactive({ passed: true, result: '' })

const action = computed(() => {
  const status = current.value?.processStatus
  if (status === '待处理') return 'assign'
  if (status === '处理中') return 'submit'
  if (status === '待复核') return 'recheck'
  return 'done'
})

const badgeText = computed(() => {
  const row = current.value
  if (!row) return ''
  return [row.hazardLevel, row.processStatus].filter(Boolean).join(' · ')
})

// 时间线直接由后端既有时间字段拼装，退回后的再次提交会多一段，不做虚构事件
const timeline = computed(() => {
  const h = current.value
  if (!h) return []
  const items = []
  if (h.reportTime) items.push({ label: '上报', time: h.reportTime, desc: h.hazardTitle })
  if (h.assignTime) items.push({ label: '分派', time: h.assignTime, desc: `责任人 #${h.assigneeId ?? '—'} · ${h.priority ?? '一般'}` })
  if (h.submitTime) items.push({ label: '提交处理', time: h.submitTime, desc: h.handleResult })
  if (h.recheckTime) items.push({ label: h.recheckPassed ? '复核通过' : '复核退回', time: h.recheckTime, desc: h.recheckResult })
  if (h.handleTime) items.push({ label: '关闭', time: h.handleTime, desc: h.closeType === 'direct' ? '经核实无需处理，直通关闭' : '复核通过后关闭' })
  return items
})

const quickNotes = [
  '已组织现场处置并清除隐患',
  '已更换受损部件并复测合格',
  '已设置警戒标识并加强巡查',
  '已核实为误报，无需处置',
]

// P3 操作记录：来自 sys_operation_log，比时间线更全（含修改、作废、复核退回等），按时间倒序
const logRecords = ref([])
const logLoading = ref(false)

async function loadLogs(hazardId) {
  logRecords.value = []
  if (!canManage.value) return
  logLoading.value = true
  try {
    const data = await listLogs({ targetType: 'HAZARD', targetId: hazardId, current: 1, size: 50 })
    logRecords.value = data?.records ?? []
  } catch {
    // 日志属辅助信息，拉取失败不阻断工单操作
    logRecords.value = []
  } finally {
    logLoading.value = false
  }
}

function applyQuickNote(note, form) {
  form.result = note
}

function openProcess(row) {
  current.value = row
  Object.assign(assignForm, { assigneeId: row.assigneeId || null, dueDate: row.dueDate || null, priority: row.priority || '一般' })
  Object.assign(submitForm, { result: '' })
  Object.assign(recheckForm, { passed: true, result: '' })
  processVisible.value = true
  loadLogs(row.id)
}

async function handleAction() {
  processSaving.value = true
  try {
    const id = current.value.id
    const version = current.value?.version ?? null
    if (action.value === 'assign') {
      await assignHazard(id, { assigneeId: assignForm.assigneeId, dueDate: assignForm.dueDate, priority: assignForm.priority, version })
    } else if (action.value === 'submit') {
      await submitHazard(id, { result: submitForm.result, version })
    } else if (action.value === 'recheck') {
      await recheckHazard(id, { passed: recheckForm.passed, result: recheckForm.result, version })
    }
    ElMessage.success('操作成功')
    processVisible.value = false
    await load()
  } finally {
    processSaving.value = false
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
              @change="search"
            >
              <el-option
                v-for="item in reservoirOptions"
                :key="item.id"
                :label="item.reservoirName"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="隐患等级">
            <el-select v-model="query.hazardLevel" placeholder="全部" clearable class="filter-select-sm">
              <el-option v-for="item in levelOptions" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
          <el-form-item label="处理状态">
            <el-select v-model="query.processStatus" placeholder="全部" clearable class="filter-select-sm">
              <el-option v-for="item in processStatusOptions" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
          <el-form-item label="责任人 ID">
            <el-input v-model="query.assigneeId" placeholder="如 3" clearable class="filter-select-sm" @keyup.enter="search" />
          </el-form-item>
          <el-form-item label="只看逾期">
            <el-checkbox v-model="query.overdueOnly" @change="search" />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :icon="Search" @click="search">查询</el-button>
            <el-button @click="reset">重置</el-button>
          </el-form-item>
        </el-form>
        <div class="page-actions">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button type="primary" :icon="Plus" @click="openCreate">上报隐患</el-button>
        </div>
      </div>

      <el-table :data="records" v-loading="loading">
        <el-table-column label="上报时间" min-width="150" fixed="left" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.reportTime) }}</template>
        </el-table-column>
        <el-table-column label="水库" min-width="120">
          <template #default="{ row }">{{ nameOf(row.reservoirId) }}</template>
        </el-table-column>
        <el-table-column prop="hazardTitle" label="隐患标题" min-width="160" show-overflow-tooltip />
        <el-table-column label="等级" width="80">
          <template #default="{ row }">
            <el-tag :type="levelTagType[row.hazardLevel] || 'info'">{{ row.hazardLevel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="处理状态" width="90">
          <template #default="{ row }">
            <el-tag :type="statusTagType[row.processStatus] || 'info'">{{ row.processStatus }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="责任人" width="90" class-name="cell-numeric">
          <template #default="{ row }">{{ row.assigneeId ? '#' + row.assigneeId : '—' }}</template>
        </el-table-column>
        <el-table-column label="办理期限" width="110" class-name="cell-numeric">
          <template #default="{ row }">{{ row.dueDate || '—' }}</template>
        </el-table-column>
        <el-table-column label="逾期" width="76">
          <template #default="{ row }">
            <el-tag v-if="isOverdue(row)" type="danger" size="small">逾期</el-tag>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column prop="hazardContent" label="隐患内容" min-width="180" show-overflow-tooltip />
        <el-table-column label="上报人 ID" width="100" class-name="cell-numeric">
          <template #default="{ row }">{{ row.reporterId }}</template>
        </el-table-column>
        <el-table-column label="处理人 ID" width="100" class-name="cell-numeric">
          <template #default="{ row }">{{ row.handlerId || '—' }}</template>
        </el-table-column>
        <el-table-column label="处理结果" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.handleResult || '—' }}</template>
        </el-table-column>
        <el-table-column label="处理时间" min-width="150" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.handleTime) || '—' }}</template>
        </el-table-column>
        <el-table-column v-if="canManage" label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.processStatus !== '已处理'" link type="primary" @click="openProcess(row)">
              处置
            </el-button>
            <span v-else>—</span>
          </template>
        </el-table-column>

        <template #empty>
          <TableState
            :loading="loading"
            :error="error"
            :is-filtered="isFiltered"
            empty-text="还没有隐患记录"
            create-text="上报隐患"
            can-create
            @retry="load"
            @reset="reset"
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
    </el-card>

    <!-- 隐患上报工单：字段、校验、默认上报人与创建 API 保持不变，仅按用户任务分组 -->
    <el-dialog v-model="dialogVisible" width="560px" destroy-on-close title="隐患上报工单">
      <template #header>
        <div class="wo-head">
          <span class="wo-kicker">HAZARD REPORT · 隐患上报工单</span>
          <div class="wo-head-row">
            <h3 class="wo-title">上报隐患</h3>
          </div>
        </div>
      </template>

      <p class="wo-hint">上报人默认为当前登录用户，上报后进入待处理状态。</p>

      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <div class="form-group">
          <p class="form-group-title">定位</p>
          <el-form-item label="所属水库" prop="reservoirId">
            <el-select v-model="form.reservoirId" placeholder="请选择水库" filterable style="width: 100%">
              <el-option
                v-for="item in reservoirOptions"
                :key="item.id"
                :label="item.reservoirName"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
        </div>

        <div class="form-group">
          <p class="form-group-title">描述</p>
          <el-form-item label="隐患标题" prop="hazardTitle">
            <el-input v-model="form.hazardTitle" maxlength="100" placeholder="简明概括隐患" />
          </el-form-item>
          <el-form-item label="隐患等级" prop="hazardLevel">
            <el-radio-group v-model="form.hazardLevel">
              <el-radio-button v-for="item in levelOptions" :key="item" :value="item">{{ item }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="隐患位置" prop="location">
            <el-input v-model="form.location" maxlength="200" placeholder="如：溢洪道左岸、背水坡桩号 0+320" />
          </el-form-item>
          <el-form-item label="隐患内容" prop="hazardContent">
            <el-input v-model="form.hazardContent" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="位置、现象、影响范围与建议措施" />
          </el-form-item>
        </div>
      <el-form-item label="现场照片">
        <ImageUploader v-model="form.attachmentIds" />
      </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleCreate">提交</el-button>
      </template>
    </el-dialog>

    <!-- 隐患处置工单：与预警同一套工程工单构成，流转不可回退 -->
    <el-dialog v-model="processVisible" width="640px" destroy-on-close>
      <template #header>
        <div class="wo-head">
          <span class="wo-kicker">HAZARD WORK ORDER · 隐患处置工单</span>
          <div class="wo-head-row">
            <h3 class="wo-title">{{ nameOf(current?.reservoirId) }}</h3>
            <span v-if="badgeText" class="wo-badge">
              <i class="wo-badge-dot" aria-hidden="true" />
              {{ badgeText }}
            </span>
          </div>
        </div>
      </template>

      <dl class="wo-facts">
        <div v-if="current?.hazardTitle" class="wo-fact wo-fact--wide">
          <dt>隐患标题</dt>
          <dd>{{ current.hazardTitle }}</dd>
        </div>
        <div v-if="current?.hazardContent" class="wo-fact wo-fact--wide">
          <dt>隐患内容</dt>
          <dd>{{ current.hazardContent }}</dd>
        </div>
        <div class="wo-fact"><dt>隐患等级</dt><dd>{{ current?.hazardLevel ?? '—' }}</dd></div>
        <div class="wo-fact"><dt>位置</dt><dd>{{ current?.location || '—' }}</dd></div>
        <div class="wo-fact"><dt>当前状态</dt><dd>{{ current?.processStatus ?? '—' }}</dd></div>
        <div class="wo-fact"><dt>责任人</dt><dd>{{ current?.assigneeId ? '#' + current.assigneeId : '—' }}</dd></div>
        <div class="wo-fact"><dt>办理期限</dt><dd>{{ current?.dueDate || '—' }}</dd></div>
      </dl>

      <div class="wo-timeline">
        <div class="wo-timeline-title">处置时间线</div>
        <el-timeline>
          <el-timeline-item
            v-for="(item, index) in timeline"
            :key="index"
            :timestamp="formatTime(item.time)"
            placement="top"
          >
            <strong>{{ item.label }}</strong>
            <div v-if="item.desc" class="wo-timeline-desc">{{ item.desc }}</div>
          </el-timeline-item>
        </el-timeline>
      </div>

      <!-- P3 操作记录：谁在什么时候做了什么，来自操作日志而非字段推导 -->
      <div v-if="canManage" class="wo-timeline wo-logs">
        <div class="wo-timeline-title">
          操作记录
          <span v-if="logLoading" class="wo-logs-hint">加载中…</span>
          <span v-else-if="!logRecords.length" class="wo-logs-hint">暂无操作记录</span>
        </div>
        <el-timeline v-if="logRecords.length">
          <el-timeline-item
            v-for="log in logRecords"
            :key="log.id"
            :timestamp="formatTime(log.createTime)"
            placement="top"
          >
            <div class="wo-log-head">
              <strong>{{ log.action }}</strong>
              <span class="wo-log-meta">{{ log.userName }} · {{ log.module }}</span>
            </div>
            <div v-if="log.detail" class="wo-timeline-desc">{{ log.detail }}</div>
          </el-timeline-item>
        </el-timeline>
      </div>

      <div v-if="action !== 'done'" class="wo-action">
        <div class="wo-action-title">
          {{ action === 'assign' ? '分派责任人与期限' : action === 'submit' ? '提交处理结果' : '复核处理结论' }}
        </div>

        <el-form v-if="action === 'assign'" label-width="100px">
          <el-form-item label="责任人 ID">
            <el-input-number v-model="assignForm.assigneeId" :min="1" placeholder="启用用户 ID" />
          </el-form-item>
          <el-form-item label="办理期限">
            <el-date-picker v-model="assignForm.dueDate" type="date" value-format="YYYY-MM-DD" placeholder="选择日期" />
          </el-form-item>
          <el-form-item label="内部优先级">
            <el-select v-model="assignForm.priority" style="width: 180px">
              <el-option label="一般" value="一般" />
              <el-option label="紧急" value="紧急" />
            </el-select>
          </el-form-item>
        </el-form>

        <el-form v-else-if="action === 'submit'" label-width="100px">
          <div class="wo-notes">
            <span class="wo-notes-label">快速填充</span>
            <button v-for="note in quickNotes" :key="note" type="button" class="wo-note" @click="applyQuickNote(note, submitForm)">
              {{ note }}
            </button>
          </div>
          <el-form-item label="处理结果">
            <el-input v-model="submitForm.result" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="处置措施与结论" />
          </el-form-item>
        </el-form>

        <el-form v-else label-width="100px">
          <el-form-item label="复核结论">
            <el-radio-group v-model="recheckForm.passed">
              <el-radio-button :value="true">通过并关闭</el-radio-button>
              <el-radio-button :value="false">退回处理</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <div class="wo-notes">
            <span class="wo-notes-label">快速填充</span>
            <button v-for="note in quickNotes" :key="note" type="button" class="wo-note" @click="applyQuickNote(note, recheckForm)">
              {{ note }}
            </button>
          </div>
          <el-form-item label="复核意见">
            <el-input v-model="recheckForm.result" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="通过说明或退回意见" />
          </el-form-item>
        </el-form>
      </div>

      <template #footer>
        <el-button @click="processVisible = false">关闭</el-button>
        <el-button v-if="action !== 'done'" type="primary" :loading="processSaving" @click="handleAction">确认</el-button>
      </template>
    </el-dialog>
  </div>
</template>
