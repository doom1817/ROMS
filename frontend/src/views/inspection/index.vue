<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { CircleClose, Plus, Refresh, Warning } from '@element-plus/icons-vue'
import {
  createInspection,
  deleteInspection,
  getInspection,
  listInspections,
  transferInspectionToHazard,
  updateInspection,
  voidInspection,
} from '@/api/inspection'
import { listAttachments } from '@/api/file'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useUserOptions } from '@/composables/useUserOptions'
import { useWorkspaceStore } from '@/stores/workspace'
import {
  HAZARD_LEVEL_OPTIONS,
  INSPECTION_ITEM_TYPES,
  INSPECTION_STATUS_OPTIONS,
  INSPECTION_STATUS_TAG,
} from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'
import ImageUploader from '@/components/ImageUploader.vue'
import ObjectInspector from '@/components/ObjectInspector.vue'

const route = useRoute()
const router = useRouter()
const workspace = useWorkspaceStore()
const { isInspector, canManage } = usePermission()
const { options: userOptions, load: loadUsers, nameOf: userNameOf, labelOf: userLabelOf } = useUserOptions()

const showInspectorFilter = computed(() => !isInspector.value)
const disableFuture = (date) => date.getTime() > Date.now()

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
    const [startTime, endTime] = workspace.timeRange || []
    return listInspections({
      ...params,
      reservoirId: workspace.reservoirId || undefined,
      inspectorId: query.inspectorId || undefined,
      status: query.status || undefined,
      startTime,
      endTime,
    })
  },
  { inspectorId: null, status: null },
)

// ---- 四类检查对象空行模板 ----
function emptyItems() {
  return INSPECTION_ITEM_TYPES.map((itemType) => ({
    itemType,
    result: '正常',
    location: '',
    description: '',
  }))
}

// ---- 登记 / 编辑巡检对话框（保留 4 区检查清单与 version 透传）----
const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref()
const form = reactive({
  attachmentIds: [],
  id: null,
  version: null,
  reservoirId: null,
  inspectionTime: '',
  inspectionContent: '',
  inspectionResult: '',
  status: '正常',
  attachmentUrl: '',
  items: [],
})

const rules = {
  reservoirId: [{ required: true, message: '请选择巡检水库', trigger: 'change' }],
  inspectionContent: [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
  inspectionResult: [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
  attachmentUrl: [{ max: 255, message: '不超过 255 字', trigger: 'blur' }],
}

const derivedStatus = computed(() => {
  const results = form.items.map((item) => item.result)
  if (!results.length) return null
  if (results.includes('异常')) return '异常'
  if (results.includes('无法检查')) return '无法检查'
  return '正常'
})

function validateItemsFilled() {
  for (const item of form.items) {
    if (item.result !== '正常' && !item.description.trim()) {
      ElMessage.warning(`${item.itemType} 为「${item.result}」时请填写检查说明`)
      return false
    }
  }
  return true
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, {
    id: null,
    version: null,
    reservoirId: workspace.reservoirId,
    inspectionTime: '',
    inspectionContent: '',
    inspectionResult: '',
    status: '正常',
    attachmentUrl: '',
    attachmentIds: [],
    items: emptyItems(),
  })
  dialogVisible.value = true
}

async function openEdit(row) {
  isEdit.value = true
  Object.assign(form, {
    id: row.id,
    version: row.version ?? null,
    reservoirId: row.reservoirId,
    inspectionTime: formatTime(row.inspectionTime),
    inspectionContent: row.inspectionContent || '',
    inspectionResult: row.inspectionResult || '',
    status: row.status,
    attachmentUrl: row.attachmentUrl || '',
    attachmentIds: [],
    items: [],
  })
  const [detail, files] = await Promise.all([
    getInspection(row.id),
    listAttachments('INSPECTION', row.id),
  ])
  const saved = detail?.items ?? []
  form.version = detail?.version ?? row.version ?? null
  form.items = saved.length
    ? saved.map((item) => ({
        itemType: item.itemType,
        result: item.result,
        location: item.location || '',
        description: item.description || '',
      }))
    : emptyItems()
  form.attachmentIds = files.map((a) => ({
    fileId: a.id,
    url: a.url,
    caption: a.caption || '',
    available: a.available,
  }))
  dialogVisible.value = true
}

async function handleSave() {
  await formRef.value.validate()
  if (!validateItemsFilled()) return
  saving.value = true
  try {
    const items = form.items
      .filter((item) => item.result)
      .map((item) => ({
        itemType: item.itemType,
        result: item.result,
        location: item.location || null,
        description: item.description || null,
      }))
    const data = {
      reservoirId: form.reservoirId,
      inspectionTime: form.inspectionTime || null,
      inspectionContent: form.inspectionContent || null,
      inspectionResult: form.inspectionResult || null,
      status: items.length ? null : form.status,
      attachmentUrl: form.attachmentUrl || null,
      attachmentIds: form.attachmentIds.map((item) => item.fileId),
      items,
    }
    if (isEdit.value) {
      await updateInspection(form.id, { ...data, version: form.version })
      ElMessage.success('巡检记录已更新')
    } else {
      await createInspection(data)
      ElMessage.success('巡检记录已登记')
    }
    dialogVisible.value = false
    await load()
    if (journalOpen.value && currentDetail.value?.id === form.id) {
      await openJournal({ id: form.id, reservoirId: form.reservoirId })
    }
  } finally {
    saving.value = false
  }
}

async function handleVoid(row) {
  try {
    const { value } = await ElMessageBox.prompt(
      '逻辑作废后该巡检记录不再计入常规列表与统计，审计日志永久保留。请输入作废原因：',
      '逻辑作废确认',
      {
        type: 'warning',
        confirmButtonText: '确认作废',
        cancelButtonText: '取消',
        inputPlaceholder: '例如：误选水库 / 重复录入',
        inputValidator: (v) => (v && v.trim() ? true : '请填写作废原因'),
      },
    )
    await voidInspection(row.id, { reason: value.trim() })
    ElMessage.success('已作废该巡检记录')
    journalOpen.value = false
    await load()
  } catch {
    // cancelled
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除 ${workspace.nameOf(row.reservoirId)} 在 ${formatTime(row.inspectionTime)} 的巡检记录？`,
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteInspection(row.id)
  ElMessage.success('删除成功')
  journalOpen.value = false
  await load()
}

// ---- 右侧巡检日志检查器（Field Journal Inspector）----
const journalOpen = ref(false)
const journalLoading = ref(false)
const currentDetail = ref(null)
const currentPhotos = ref([])

const journalTone = computed(() => {
  const st = currentDetail.value?.status
  if (st === '异常') return 'danger'
  if (st === '无法检查') return 'attention'
  return 'success'
})

async function openJournal(row) {
  journalOpen.value = true
  journalLoading.value = true
  currentDetail.value = row
  currentPhotos.value = []
  try {
    const [detailRes, photoRes] = await Promise.allSettled([
      getInspection(row.id),
      listAttachments('INSPECTION', row.id),
    ])
    if (detailRes.status === 'fulfilled' && detailRes.value) {
      currentDetail.value = detailRes.value
    }
    currentPhotos.value = photoRes.status === 'fulfilled' ? photoRes.value || [] : []
  } finally {
    journalLoading.value = false
  }
}

// ---- 一键转报隐患（P2-1：POST /inspections/{id}/transfer-hazard）----
const transferVisible = ref(false)
const transferSaving = ref(false)
const transferFormRef = ref()
const transferTargetId = ref(null)
const transferForm = reactive({
  hazardTitle: '',
  hazardLevel: '一般',
  location: '',
  hazardContent: '',
})

const transferRules = {
  hazardTitle: [
    { required: true, message: '请填写隐患标题', trigger: 'blur' },
    { max: 100, message: '标题不超过 100 字', trigger: 'blur' },
  ],
  hazardContent: [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
  location: [{ max: 200, message: '不超过 200 字', trigger: 'blur' }],
}

async function openTransferHazard(row) {
  let detail = row
  if (!row.items) {
    try {
      detail = await getInspection(row.id)
    } catch {
      detail = row
    }
  }
  const abnormals = (detail?.items || []).filter((it) => it.result === '异常')
  const firstAbn = abnormals[0]
  const resName = workspace.nameOf(detail.reservoirId)
  const summaryParts = abnormals.map(
    (it) => `[${it.itemType}] ${it.location ? `${it.location}：` : ''}${it.description || '异常'}`,
  )

  transferTargetId.value = detail.id
  Object.assign(transferForm, {
    hazardTitle: `${resName}巡检异常：${firstAbn?.itemType || '现场异常'}`.slice(0, 100),
    hazardLevel: '一般',
    location: firstAbn?.location || '',
    hazardContent: (summaryParts.join('；') || detail.inspectionResult || detail.inspectionContent || '').slice(0, 500),
  })
  transferVisible.value = true
}

async function handleTransferSubmit() {
  await transferFormRef.value.validate()
  transferSaving.value = true
  try {
    const res = await transferInspectionToHazard(transferTargetId.value, {
      hazardTitle: transferForm.hazardTitle,
      hazardLevel: transferForm.hazardLevel,
      location: transferForm.location || null,
      hazardContent: transferForm.hazardContent || null,
    })
    transferVisible.value = false
    ElMessage.success(`已转报为隐患 #${res?.id || ''}，可在隐患工作区跟进闭环`)
    await load()
  } finally {
    transferSaving.value = false
  }
}

function quickFilterStatus(status) {
  query.status = query.status === status ? null : status
  search()
}

watch([() => workspace.reservoirId, () => workspace.timePreset, () => workspace.customTimeRange], () => {
  journalOpen.value = false
  pagination.current = 1
  load()
})

onMounted(async () => {
  await Promise.all([workspace.ensureReservoirs(), loadUsers()])
  await load()
  if (route.query.action === 'create') {
    openCreate()
    router.replace({ path: '/inspection' })
  }
})
</script>

<template>
  <div class="inspection-workspace">
    <div class="inspection-main">
      <section class="surface-panel">
        <div class="filter-bar">
          <div class="quick-pills" role="group" aria-label="巡检状态快捷筛选">
            <button
              type="button"
              class="filter-pill"
              :class="{ 'is-active': !query.status }"
              @click="query.status = null; search()"
            >
              全部
            </button>
            <button
              v-for="st in INSPECTION_STATUS_OPTIONS"
              :key="st"
              type="button"
              class="filter-pill"
              :class="{ 'is-active': query.status === st }"
              @click="quickFilterStatus(st)"
            >
              {{ st }}
            </button>
          </div>

          <div class="filter-controls">
            <el-select
              v-if="showInspectorFilter"
              v-model="query.inspectorId"
              placeholder="全部巡检人"
              clearable
              filterable
              style="width: 168px"
              @change="search"
            >
              <el-option
                v-for="u in userOptions"
                :key="u.id"
                :label="userLabelOf(u)"
                :value="u.id"
              />
            </el-select>
            <el-button v-if="isFiltered" @click="reset">重置</el-button>
            <el-button :icon="Refresh" @click="load">刷新</el-button>
            <el-button type="primary" :icon="Plus" @click="openCreate">登记巡检</el-button>
          </div>
        </div>

        <div class="table-container">
          <el-table :data="records" v-loading="loading" highlight-current-row @row-click="openJournal">
            <el-table-column label="巡检时间" min-width="150" fixed="left" class-name="cell-numeric">
              <template #default="{ row }">{{ formatTime(row.inspectionTime) }}</template>
            </el-table-column>
            <el-table-column label="水库" min-width="118">
              <template #default="{ row }">{{ workspace.nameOf(row.reservoirId) }}</template>
            </el-table-column>
            <el-table-column label="巡检人" width="106">
              <template #default="{ row }">{{ userNameOf(row.inspectorId) }}</template>
            </el-table-column>
            <el-table-column label="状态" width="96">
              <template #default="{ row }">
                <el-tag size="small" :type="INSPECTION_STATUS_TAG[row.status] || 'info'">{{ row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="inspectionContent" label="巡检内容" min-width="180" show-overflow-tooltip />
            <el-table-column prop="inspectionResult" label="巡检结论" min-width="180" show-overflow-tooltip />
            <el-table-column label="操作" width="218" fixed="right">
              <template #default="{ row }">
                <el-button
                  v-if="row.status === '异常'"
                  link
                  type="warning"
                  @click.stop="openTransferHazard(row)"
                >
                  转报隐患
                </el-button>
                <el-button link type="primary" @click.stop="openEdit(row)">编辑</el-button>
                <el-button v-if="canManage" link type="warning" @click.stop="handleVoid(row)">作废</el-button>
                <el-button v-if="canManage" link type="danger" @click.stop="handleDelete(row)">删除</el-button>
              </template>
            </el-table-column>

            <template #empty>
              <TableState
                :loading="loading"
                :error="error"
                :is-filtered="isFiltered || workspace.reservoirId != null"
                empty-text="当前时间窗内暂无巡检记录"
                create-text="登记巡检"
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
        </div>
      </section>
    </div>

    <!-- 右侧巡检日志详情（Field Journal Inspector） -->
    <ObjectInspector
      v-model="journalOpen"
      :title="currentDetail ? `${workspace.nameOf(currentDetail.reservoirId)} · 现场巡检日志` : '现场巡检日志'"
      :subtitle="currentDetail ? `#${currentDetail.id} · ${formatTime(currentDetail.inspectionTime)}` : ''"
      :badge="currentDetail?.status || ''"
      :badge-tone="journalTone"
      :loading="journalLoading"
      width="450px"
    >
      <template v-if="currentDetail">
        <div class="wo-section">
          <div class="wo-section-title">四区结构化检查清单</div>
          <div v-if="currentDetail.items?.length" class="zone-checklist">
            <div v-for="it in currentDetail.items" :key="it.id || it.itemType" class="zone-check-card">
              <div class="zone-check-head">
                <strong>{{ it.itemType }}</strong>
                <el-tag size="small" :type="INSPECTION_STATUS_TAG[it.result] || 'info'">{{ it.result }}</el-tag>
              </div>
              <div v-if="it.location" class="zone-check-meta">具体部位：{{ it.location }}</div>
              <p v-if="it.description" class="zone-check-desc">{{ it.description }}</p>
            </div>
          </div>
          <p v-else class="panel-muted">该条记录未拆分四区明细项。</p>
        </div>

        <div v-if="currentDetail.inspectionContent || currentDetail.inspectionResult" class="wo-section">
          <div class="wo-section-title">综合巡检记录</div>
          <p v-if="currentDetail.inspectionContent" class="journal-text">
            <b>内容：</b>{{ currentDetail.inspectionContent }}
          </p>
          <p v-if="currentDetail.inspectionResult" class="journal-text">
            <b>结论：</b>{{ currentDetail.inspectionResult }}
          </p>
        </div>

        <div v-if="currentPhotos.length" class="wo-section">
          <div class="wo-section-title">现场照片（{{ currentPhotos.length }}）</div>
          <div class="photo-grid">
            <el-image
              v-for="(att, idx) in currentPhotos"
              :key="att.id"
              :src="att.url"
              :preview-src-list="currentPhotos.map((a) => a.url)"
              :initial-index="idx"
              fit="cover"
              class="photo-thumb"
            />
          </div>
        </div>
      </template>

      <template #footer>
        <el-button @click="journalOpen = false">关闭</el-button>
        <el-button
          v-if="canManage && currentDetail"
          type="warning"
          plain
          :icon="CircleClose"
          @click="handleVoid(currentDetail)"
        >
          作废
        </el-button>
        <el-button
          v-if="currentDetail?.status === '异常'"
          type="warning"
          :icon="Warning"
          @click="openTransferHazard(currentDetail)"
        >
          转报隐患
        </el-button>
        <el-button v-if="currentDetail" type="primary" @click="openEdit(currentDetail)">编辑</el-button>
      </template>
    </ObjectInspector>

    <!-- 登记 / 编辑巡检对话框（四区清单 + 乐观锁 version） -->
    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑巡检记录' : '登记巡检记录'"
      width="700px"
      destroy-on-close
    >
      <p class="dialog-hint">巡检人默认为当前登录用户，主状态由四类检查项自动推导。</p>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="98px">
        <div class="form-group">
          <p class="form-group-title">巡检对象与时间</p>
          <el-form-item label="巡检水库" prop="reservoirId">
            <el-select v-model="form.reservoirId" placeholder="请选择水库" filterable style="width: 100%">
              <el-option
                v-for="item in workspace.reservoirs"
                :key="item.id"
                :label="item.reservoirName"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="巡检时间">
            <el-date-picker
              v-model="form.inspectionTime"
              type="datetime"
              placeholder="不填默认当前时间"
              value-format="YYYY-MM-DD HH:mm:ss"
              :disabled-date="disableFuture"
              style="width: 100%"
            />
          </el-form-item>
        </div>

        <div class="form-group">
          <p class="form-group-title">四区检查清单</p>
          <p class="dialog-hint">
            异常或无法检查项必须填写检查说明。
            <span class="derived-status">
              推导状态：<el-tag :type="INSPECTION_STATUS_TAG[derivedStatus] || 'info'" size="small">{{ derivedStatus || '—' }}</el-tag>
            </span>
          </p>
          <div v-for="item in form.items" :key="item.itemType" class="check-item">
            <span class="check-item-name">{{ item.itemType }}</span>
            <el-radio-group v-model="item.result" size="small" class="check-item-result">
              <el-radio-button v-for="opt in INSPECTION_STATUS_OPTIONS" :key="opt" :value="opt">{{ opt }}</el-radio-button>
            </el-radio-group>
            <el-input v-model="item.location" size="small" maxlength="200" placeholder="具体部位" class="check-item-location" />
            <el-input v-model="item.description" size="small" maxlength="300" placeholder="检查说明" class="check-item-desc" />
          </div>
        </div>

        <div class="form-group">
          <p class="form-group-title">巡检记录与影像</p>
          <el-form-item label="巡检内容" prop="inspectionContent">
            <el-input v-model="form.inspectionContent" type="textarea" :rows="2" maxlength="500" show-word-limit />
          </el-form-item>
          <el-form-item label="巡检结论" prop="inspectionResult">
            <el-input v-model="form.inspectionResult" type="textarea" :rows="2" maxlength="500" show-word-limit />
          </el-form-item>
          <el-form-item label="现场照片">
            <ImageUploader v-model="form.attachmentIds" />
          </el-form-item>
          <el-form-item label="附件链接" prop="attachmentUrl">
            <el-input v-model="form.attachmentUrl" maxlength="255" placeholder="可选外部文档或影像链接" />
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 异常巡检一键转报隐患对话框（POST /inspections/{id}/transfer-hazard） -->
    <el-dialog v-model="transferVisible" title="异常巡检转报隐患" width="540px" destroy-on-close>
      <p class="dialog-hint">系统已从本次异常检查项预填内容，可在确认前修改；提交后将建立与本条巡检的溯源关联。</p>
      <el-form ref="transferFormRef" :model="transferForm" :rules="transferRules" label-width="90px">
        <el-form-item label="隐患标题" prop="hazardTitle">
          <el-input v-model="transferForm.hazardTitle" maxlength="100" show-word-limit />
        </el-form-item>
        <el-form-item label="隐患等级">
          <el-radio-group v-model="transferForm.hazardLevel">
            <el-radio-button v-for="lv in HAZARD_LEVEL_OPTIONS" :key="lv" :value="lv">{{ lv }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="异常位置" prop="location">
          <el-input v-model="transferForm.location" maxlength="200" placeholder="具体工程部位" />
        </el-form-item>
        <el-form-item label="隐患内容" prop="hazardContent">
          <el-input v-model="transferForm.hazardContent" type="textarea" :rows="4" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="transferVisible = false">取消</el-button>
        <el-button type="primary" :loading="transferSaving" @click="handleTransferSubmit">确认转报隐患</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.inspection-workspace {
  display: flex;
  align-items: stretch;
  min-height: calc(100vh - var(--atlas-topbar-height) - 40px);
}

.inspection-main {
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
  gap: var(--app-space-2);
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
  flex-wrap: wrap;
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

.zone-checklist {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.zone-check-card {
  padding: 10px 12px;
  border: 1px solid var(--contour-line-light);
  border-radius: var(--app-radius-md);
  background: var(--paper-subtle);
}

.zone-check-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--app-font-label);
  color: var(--atlas-ink);
}

.zone-check-meta {
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--atlas-ink-muted);
}

.zone-check-desc {
  margin: 4px 0 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink);
  line-height: 1.5;
}

.journal-text {
  margin: 0 0 8px;
  font-size: var(--app-font-label);
  color: var(--atlas-ink);
  line-height: 1.6;
}

.photo-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.photo-thumb {
  width: 100%;
  height: 80px;
  border-radius: var(--app-radius-sm);
  border: 1px solid var(--contour-line);
}

.panel-muted {
  margin: 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}
</style>
