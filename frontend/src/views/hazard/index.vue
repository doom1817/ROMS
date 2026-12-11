<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { createHazard, listHazards, processHazard } from '@/api/hazard'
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
} = usePagedList(listHazards, { reservoirId: null, hazardLevel: null, processStatus: null })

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
})

const rules = {
  reservoirId: [{ required: true, message: '请选择所属水库', trigger: 'change' }],
  hazardTitle: [
    { required: true, message: '请输入隐患标题', trigger: 'blur' },
    { max: 100, message: '标题不超过 100 字', trigger: 'blur' },
  ],
  hazardContent: [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
}

function openCreate() {
  Object.assign(form, {
    reservoirId: query.reservoirId,
    hazardTitle: '',
    hazardContent: '',
    hazardLevel: '一般',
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
const processFormRef = ref()
const current = ref(null)
const processForm = reactive({
  processStatus: '已处理',
  result: '',
})

// 当前状态决定可选目标状态：待处理可转处理中/已处理，处理中只能转已处理
const processTargetOptions = computed(() => {
  if (current.value?.processStatus === '待处理') {
    return ['处理中', '已处理']
  }
  return ['已处理']
})

const processRules = computed(() => ({
  processStatus: [{ required: true, message: '请选择目标状态', trigger: 'change' }],
  result:
    processForm.processStatus === '已处理'
      ? [
          { required: true, message: '转为已处理时必须填写处理结果', trigger: 'blur' },
          { max: 500, message: '不超过 500 字', trigger: 'blur' },
        ]
      : [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
}))

// 工单状态徽标只由既有等级与处理状态拼装，不虚构事件编号或响应态
const badgeText = computed(() => {
  const row = current.value
  if (!row) return ''
  return [row.hazardLevel, row.processStatus].filter(Boolean).join(' · ')
})

// 生命周期：待处理 → 处理中 → 已处理，显式表达不可回退
const stageIndex = (status) => HAZARD_PROCESS_STATUS_OPTIONS.indexOf(status)
function stageClass(stage) {
  const currentIndex = stageIndex(current.value?.processStatus)
  const index = stageIndex(stage)
  if (index < currentIndex) return 'is-done'
  if (index === currentIndex) return 'is-current'
  return 'is-pending'
}

// 快速填充短语：只写入 processForm.result，绝不自动提交
const quickNotes = [
  '已组织现场处置并清除隐患',
  '已更换受损部件并复测合格',
  '已设置警戒标识并加强巡查',
  '已核实为误报，无需处置',
]

function applyQuickNote(note) {
  processForm.result = note
}

function openProcess(row) {
  current.value = row
  Object.assign(processForm, { processStatus: '已处理', result: '' })
  processVisible.value = true
}

async function handleProcess() {
  await processFormRef.value.validate()
  processSaving.value = true
  try {
    await processHazard(current.value.id, {
      processStatus: processForm.processStatus,
      result: processForm.result || null,
    })
    ElMessage.success(processForm.processStatus === '已处理' ? '隐患已处理' : '已转处理中')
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
    <el-dialog v-model="processVisible" width="560px" destroy-on-close title="隐患处置工单">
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
        <div class="wo-fact">
          <dt>隐患等级</dt>
          <dd>{{ current?.hazardLevel ?? '—' }}</dd>
        </div>
        <div class="wo-fact">
          <dt>当前状态</dt>
          <dd>{{ current?.processStatus ?? '—' }}</dd>
        </div>
      </dl>

      <ol class="wo-lifecycle" aria-label="隐患流转状态">
        <li v-for="stage in processStatusOptions" :key="stage" class="wo-stage" :class="stageClass(stage)">
          <span class="wo-stage-dot" aria-hidden="true" />
          <span class="wo-stage-label">流转状态</span>
          <span class="wo-stage-value">
            {{ stage }}
            <template v-if="stageClass(stage) === 'is-current'">（当前）</template>
          </span>
        </li>
      </ol>
      <p class="wo-hint">流转规则：待处理 → 处理中 → 已处理（允许待处理直通已处理），不可回退。</p>

      <el-form ref="processFormRef" :model="processForm" :rules="processRules" label-width="90px">
        <el-form-item label="目标状态" prop="processStatus">
          <el-radio-group v-model="processForm.processStatus">
            <el-radio-button v-for="item in processTargetOptions" :key="item" :value="item">{{ item }}</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <div class="wo-notes" role="group" aria-label="处置结果快速填充">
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

        <el-form-item label="处理结果" prop="result">
          <el-input
            v-model="processForm.result"
            type="textarea"
            :rows="4"
            maxlength="500"
            show-word-limit
            :placeholder="processForm.processStatus === '已处理' ? '处置措施与结论（必填）' : '处置进展说明（选填）'"
          />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="processVisible = false">取消</el-button>
        <el-button type="primary" :loading="processSaving" @click="handleProcess">确认处置</el-button>
      </template>
    </el-dialog>
  </div>
</template>
