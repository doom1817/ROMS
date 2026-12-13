<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Tools } from '@element-plus/icons-vue'
import {
  createEquipment,
  createMaintenance,
  deleteEquipment,
  deleteMaintenance,
  listEquipment,
  listMaintenances,
  updateEquipment,
} from '@/api/equipment'
import { listAttachments } from '@/api/file'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useWorkspaceStore } from '@/stores/workspace'
import { EQUIPMENT_STATUS_OPTIONS, EQUIPMENT_STATUS_TAG } from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'
import ImageUploader from '@/components/ImageUploader.vue'
import ObjectInspector from '@/components/ObjectInspector.vue'

const workspace = useWorkspaceStore()
const { canManage } = usePermission()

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
  (params) =>
    listEquipment({
      ...params,
      reservoirId: workspace.reservoirId || undefined,
      equipmentType: query.equipmentType || undefined,
      status: query.status || undefined,
    }),
  { equipmentType: '', status: null },
)

// ---- 新增 / 编辑设备对话框 ----
const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref()
const form = reactive({
  attachmentIds: [],
  id: null,
  reservoirId: null,
  equipmentName: '',
  equipmentType: '',
  location: '',
  status: '正常',
  purchaseDate: null,
  lastMaintenanceDate: null,
  description: '',
})

const rules = {
  reservoirId: [{ required: true, message: '请选择所属水库', trigger: 'change' }],
  equipmentName: [
    { required: true, message: '请输入设备名称', trigger: 'blur' },
    { max: 100, message: '名称不超过 100 字', trigger: 'blur' },
  ],
  equipmentType: [{ max: 50, message: '不超过 50 字', trigger: 'blur' }],
  location: [{ max: 200, message: '不超过 200 字', trigger: 'blur' }],
  description: [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, {
    id: null,
    reservoirId: workspace.reservoirId,
    equipmentName: '',
    equipmentType: '',
    location: '',
    status: '正常',
    purchaseDate: null,
    lastMaintenanceDate: null,
    description: '',
    attachmentIds: [],
  })
  dialogVisible.value = true
}

async function openEdit(row) {
  isEdit.value = true
  Object.assign(form, {
    id: row.id,
    reservoirId: row.reservoirId,
    equipmentName: row.equipmentName,
    equipmentType: row.equipmentType || '',
    location: row.location || '',
    status: row.status,
    purchaseDate: row.purchaseDate || null,
    lastMaintenanceDate: row.lastMaintenanceDate || null,
    description: row.description || '',
    attachmentIds: [],
  })
  try {
    const files = await listAttachments('EQUIPMENT', row.id)
    form.attachmentIds = files.map((a) => ({
      fileId: a.id,
      url: a.url,
      caption: a.caption || '',
      available: a.available,
    }))
  } catch {
    form.attachmentIds = []
  }
  dialogVisible.value = true
}

async function handleSave() {
  await formRef.value.validate()
  saving.value = true
  try {
    const data = {
      reservoirId: form.reservoirId,
      equipmentName: form.equipmentName,
      equipmentType: form.equipmentType || null,
      location: form.location || null,
      status: form.status,
      purchaseDate: form.purchaseDate || null,
      lastMaintenanceDate: form.lastMaintenanceDate || null,
      description: form.description || null,
      attachmentIds: form.attachmentIds.map((item) => item.fileId),
    }
    if (isEdit.value) {
      await updateEquipment(form.id, data)
      ElMessage.success('设备信息已更新')
    } else {
      await createEquipment(data)
      ElMessage.success('设备档案已创建')
    }
    dialogVisible.value = false
    await load()
    if (passportOpen.value && currentEquipment.value?.id === form.id) {
      const updated = records.value.find((r) => r.id === form.id)
      if (updated) currentEquipment.value = updated
      loadEquipmentPhotos(form.id)
    }
  } finally {
    saving.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(`确定删除设备「${row.equipmentName}」？`, '删除确认', { type: 'warning' })
  } catch {
    return
  }
  await deleteEquipment(row.id)
  ElMessage.success('删除成功')
  if (currentEquipment.value?.id === row.id) passportOpen.value = false
  await load()
}

// ---- 右侧设备护照与维修子台账（ObjectInspector）----
const passportOpen = ref(false)
const currentEquipment = ref(null)
const equipmentPhotos = ref([])
const showMaintenanceForm = ref(false)
const maintenanceSaving = ref(false)
const maintenanceFormRef = ref()
const maintenanceForm = reactive({
  attachmentIds: [],
  maintenanceTime: '',
  maintenanceContent: '',
  maintenancePerson: '',
  maintenanceCost: null,
  remark: '',
})

const maintenanceRules = {
  maintenanceContent: [
    { required: true, message: '请输入维修内容', trigger: 'blur' },
    { max: 500, message: '不超过 500 字', trigger: 'blur' },
  ],
  maintenancePerson: [{ max: 100, message: '不超过 100 字', trigger: 'blur' }],
  remark: [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
}

const {
  loading: maintenanceLoading,
  records: maintenanceRecords,
  total: maintenanceTotal,
  pagination: maintenancePagination,
  load: loadMaintenances,
  handlePageChange: handleMaintenancePageChange,
} = usePagedList(
  (params) => listMaintenances(currentEquipment.value.id, params),
  {},
)

const passportTone = computed(() => {
  const s = currentEquipment.value?.status
  if (s === '正常') return 'success'
  if (s === '故障') return 'danger'
  if (s === '维修中') return 'attention'
  return 'neutral'
})

async function loadEquipmentPhotos(id) {
  try {
    equipmentPhotos.value = (await listAttachments('EQUIPMENT', id)) || []
  } catch {
    equipmentPhotos.value = []
  }
}

async function openPassport(row) {
  currentEquipment.value = row
  showMaintenanceForm.value = false
  passportOpen.value = true
  maintenancePagination.current = 1
  await Promise.all([loadEquipmentPhotos(row.id), loadMaintenances()])
}

function openMaintenanceForm() {
  Object.assign(maintenanceForm, {
    maintenanceTime: '',
    maintenanceContent: '',
    maintenancePerson: '',
    maintenanceCost: null,
    remark: '',
    attachmentIds: [],
  })
  showMaintenanceForm.value = true
}

async function handleMaintenanceSave() {
  await maintenanceFormRef.value.validate()
  maintenanceSaving.value = true
  try {
    await createMaintenance(currentEquipment.value.id, {
      maintenanceTime: maintenanceForm.maintenanceTime || null,
      maintenanceContent: maintenanceForm.maintenanceContent,
      maintenancePerson: maintenanceForm.maintenancePerson || null,
      maintenanceCost: maintenanceForm.maintenanceCost,
      remark: maintenanceForm.remark || null,
      attachmentIds: maintenanceForm.attachmentIds.map((item) => item.fileId),
    })
    ElMessage.success('维修记录已登记，设备最近维护日期已同步')
    showMaintenanceForm.value = false
    await Promise.all([loadMaintenances(), load()])
    const latest = records.value.find((item) => item.id === currentEquipment.value?.id)
    if (latest) currentEquipment.value = latest
  } finally {
    maintenanceSaving.value = false
  }
}

async function handleMaintenanceDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除 ${formatTime(row.maintenanceTime)} 的维修记录？删除后设备最近维护日期保持不变。`,
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteMaintenance(currentEquipment.value.id, row.id)
  ElMessage.success('维修记录已删除')
  await loadMaintenances()
}

function quickFilterStatus(status) {
  query.status = query.status === status ? null : status
  search()
}

watch(
  () => workspace.reservoirId,
  () => {
    passportOpen.value = false
    pagination.current = 1
    load()
  },
)

onMounted(async () => {
  await workspace.ensureReservoirs()
  await load()
})
</script>

<template>
  <div class="maintain-workspace">
    <div class="maintain-main">
      <section class="surface-panel">
        <div class="filter-bar">
          <div class="quick-pills" role="group" aria-label="设备状态快捷筛选">
            <button
              type="button"
              class="filter-pill"
              :class="{ 'is-active': !query.status }"
              @click="query.status = null; search()"
            >
              全部
            </button>
            <button
              v-for="st in EQUIPMENT_STATUS_OPTIONS"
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
            <el-input
              v-model="query.equipmentType"
              placeholder="设备类型"
              clearable
              style="width: 168px"
              @keyup.enter="search"
              @clear="search"
            />
            <el-button v-if="isFiltered" @click="reset">重置</el-button>
            <el-button :icon="Refresh" @click="load">刷新</el-button>
            <el-button v-if="canManage" type="primary" :icon="Plus" @click="openCreate">新增设备</el-button>
          </div>
        </div>

        <div class="table-container">
          <el-table :data="records" v-loading="loading" highlight-current-row @row-click="openPassport">
            <el-table-column prop="equipmentName" label="设备名称" min-width="150" fixed="left" show-overflow-tooltip />
            <el-table-column prop="equipmentType" label="设备类型" min-width="120" />
            <el-table-column label="所属水库" min-width="118">
              <template #default="{ row }">{{ workspace.nameOf(row.reservoirId) }}</template>
            </el-table-column>
            <el-table-column prop="location" label="安装位置" min-width="140" show-overflow-tooltip />
            <el-table-column label="运行状态" width="96">
              <template #default="{ row }">
                <el-tag size="small" :type="EQUIPMENT_STATUS_TAG[row.status] || 'info'">{{ row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="purchaseDate" label="购置日期" width="110" class-name="cell-numeric" />
            <el-table-column label="最近维护" width="110" class-name="cell-numeric">
              <template #default="{ row }">{{ row.lastMaintenanceDate || '—' }}</template>
            </el-table-column>
            <el-table-column prop="description" label="描述" min-width="150" show-overflow-tooltip />
            <el-table-column label="操作" :width="canManage ? 186 : 96" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click.stop="openPassport(row)">护照 / 维修</el-button>
                <el-button v-if="canManage" link type="primary" @click.stop="openEdit(row)">编辑</el-button>
                <el-button v-if="canManage" link type="danger" @click.stop="handleDelete(row)">删除</el-button>
              </template>
            </el-table-column>

            <template #empty>
              <TableState
                :loading="loading"
                :error="error"
                :is-filtered="isFiltered || workspace.reservoirId != null"
                :can-create="canManage"
                empty-text="还没有设备档案"
                create-text="新增设备"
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

    <!-- 右侧设备护照与维修子台账（ObjectInspector） -->
    <ObjectInspector
      v-model="passportOpen"
      :title="currentEquipment?.equipmentName || '设备护照'"
      :subtitle="currentEquipment ? `${workspace.nameOf(currentEquipment.reservoirId)} · ${currentEquipment.equipmentType || '未分类'}` : ''"
      :badge="currentEquipment?.status || ''"
      :badge-tone="passportTone"
      width="460px"
    >
      <template v-if="currentEquipment">
        <div class="wo-section">
          <div class="wo-section-title">资产档案</div>
          <div class="wo-meta-grid">
            <div class="wo-meta-item">
              <label>安装位置</label>
              <span>{{ currentEquipment.location || '未填写' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>购置日期</label>
              <span class="cell-numeric">{{ currentEquipment.purchaseDate || '—' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>最近维护日期</label>
              <span class="cell-numeric">{{ currentEquipment.lastMaintenanceDate || '暂无记录' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>登记时间</label>
              <span class="cell-numeric">{{ formatTime(currentEquipment.createTime) }}</span>
            </div>
          </div>
          <p v-if="currentEquipment.description" class="passport-desc">{{ currentEquipment.description }}</p>
        </div>

        <div v-if="equipmentPhotos.length" class="wo-section">
          <div class="wo-section-title">设备现场照片（{{ equipmentPhotos.length }}）</div>
          <div class="photo-grid">
            <el-image
              v-for="(att, idx) in equipmentPhotos"
              :key="att.id"
              :src="att.url"
              :preview-src-list="equipmentPhotos.map((a) => a.url)"
              :initial-index="idx"
              fit="cover"
              class="photo-thumb"
            />
          </div>
        </div>

        <!-- 维修子台账 -->
        <div class="wo-section" v-loading="maintenanceLoading">
          <div class="subledger-head">
            <div class="wo-section-title">维修保养子台账（{{ maintenanceTotal }}）</div>
            <el-button
              v-if="canManage && !showMaintenanceForm"
              type="primary"
              size="small"
              :icon="Tools"
              @click="openMaintenanceForm"
            >
              登记维修
            </el-button>
          </div>

          <el-form
            v-if="showMaintenanceForm"
            ref="maintenanceFormRef"
            :model="maintenanceForm"
            :rules="maintenanceRules"
            label-position="top"
            class="maint-form"
          >
            <p class="dialog-hint">登记后将自动同步设备「最近维护日期」（仅当本次时间更晚时）。</p>
            <el-form-item label="维修时间">
              <el-date-picker
                v-model="maintenanceForm.maintenanceTime"
                type="datetime"
                placeholder="不填默认当前时间"
                value-format="YYYY-MM-DD HH:mm:ss"
                :disabled-date="disableFuture"
                style="width: 100%"
              />
            </el-form-item>
            <el-form-item label="维修内容" prop="maintenanceContent">
              <el-input
                v-model="maintenanceForm.maintenanceContent"
                type="textarea"
                :rows="2"
                maxlength="500"
                show-word-limit
                placeholder="故障现象、更换部件与处理措施"
              />
            </el-form-item>
            <div class="maint-form-row">
              <el-form-item label="维修人员" prop="maintenancePerson" style="flex: 1">
                <el-input v-model="maintenanceForm.maintenancePerson" maxlength="100" placeholder="维修人 / 单位" />
              </el-form-item>
              <el-form-item label="维修费用（元）" style="width: 140px">
                <el-input-number
                  v-model="maintenanceForm.maintenanceCost"
                  :min="0"
                  :precision="2"
                  :controls="false"
                  style="width: 100%"
                />
              </el-form-item>
            </div>
            <el-form-item label="备注" prop="remark">
              <el-input v-model="maintenanceForm.remark" maxlength="500" />
            </el-form-item>
            <el-form-item label="维修现场照片">
              <ImageUploader v-model="maintenanceForm.attachmentIds" />
            </el-form-item>
            <div class="maint-form-actions">
              <el-button size="small" @click="showMaintenanceForm = false">取消</el-button>
              <el-button type="primary" size="small" :loading="maintenanceSaving" @click="handleMaintenanceSave">
                保存记录
              </el-button>
            </div>
          </el-form>

          <div v-if="maintenanceRecords.length" class="maint-list">
            <div v-for="m in maintenanceRecords" :key="m.id" class="maint-item">
              <div class="maint-item-head">
                <span class="cell-numeric">{{ formatTime(m.maintenanceTime) }}</span>
                <span v-if="m.maintenanceCost != null" class="cell-numeric maint-cost">
                  ¥{{ Number(m.maintenanceCost).toFixed(2) }}
                </span>
              </div>
              <p class="maint-content">{{ m.maintenanceContent }}</p>
              <div class="maint-item-foot">
                <span>维修人：{{ m.maintenancePerson || '未填写' }}</span>
                <el-button
                  v-if="canManage"
                  link
                  type="danger"
                  size="small"
                  @click="handleMaintenanceDelete(m)"
                >
                  删除
                </el-button>
              </div>
            </div>

            <el-pagination
              v-if="maintenanceTotal > maintenancePagination.size"
              small
              layout="prev, pager, next"
              :current-page="maintenancePagination.current"
              :page-size="maintenancePagination.size"
              :total="maintenanceTotal"
              @current-change="handleMaintenancePageChange"
            />
          </div>
          <p v-else class="panel-muted">该设备暂无维修保养记录。</p>
        </div>
      </template>

      <template #footer>
        <el-button @click="passportOpen = false">关闭</el-button>
        <el-button v-if="canManage && currentEquipment" type="primary" @click="openEdit(currentEquipment)">
          编辑设备信息
        </el-button>
      </template>
    </ObjectInspector>

    <!-- 新增 / 编辑设备对话框 -->
    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑设备档案' : '新增设备档案'"
      width="560px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="104px">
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
        <el-form-item label="设备名称" prop="equipmentName">
          <el-input v-model="form.equipmentName" maxlength="100" placeholder="如：1#闸门启闭机" />
        </el-form-item>
        <el-form-item label="设备类型" prop="equipmentType">
          <el-input v-model="form.equipmentType" maxlength="50" placeholder="如：闸门启闭机、渗压计" />
        </el-form-item>
        <el-form-item label="安装位置" prop="location">
          <el-input v-model="form.location" maxlength="200" />
        </el-form-item>
        <el-form-item label="运行状态" prop="status">
          <el-radio-group v-model="form.status">
            <el-radio-button v-for="st in EQUIPMENT_STATUS_OPTIONS" :key="st" :value="st">{{ st }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="购置日期">
          <el-date-picker
            v-model="form.purchaseDate"
            type="date"
            placeholder="选择日期"
            value-format="YYYY-MM-DD"
            :disabled-date="disableFuture"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="最近维护日期">
          <el-date-picker
            v-model="form.lastMaintenanceDate"
            type="date"
            placeholder="选择日期"
            value-format="YYYY-MM-DD"
            :disabled-date="disableFuture"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
        <el-form-item label="设备照片">
          <ImageUploader v-model="form.attachmentIds" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.maintain-workspace {
  display: flex;
  align-items: stretch;
  min-height: calc(100vh - var(--atlas-topbar-height) - 40px);
}

.maintain-main {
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

.passport-desc {
  margin: var(--app-space-2) 0 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  line-height: 1.55;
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

.subledger-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: var(--app-space-2);
}

.subledger-head .wo-section-title {
  margin-bottom: 0;
}

.maint-form {
  padding: 12px;
  margin-bottom: var(--app-space-3);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-md);
  background: var(--paper-subtle);
}

.maint-form-row {
  display: flex;
  gap: var(--app-space-2);
}

.maint-form-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--app-space-2);
}

.maint-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.maint-item {
  padding: 10px 12px;
  border: 1px solid var(--contour-line-light);
  border-radius: var(--app-radius-md);
  background: var(--paper-subtle);
}

.maint-item-head {
  display: flex;
  justify-content: space-between;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  margin-bottom: 4px;
}

.maint-cost {
  font-weight: 600;
  color: var(--atlas-ink);
}

.maint-content {
  margin: 0 0 6px;
  font-size: var(--app-font-label);
  color: var(--atlas-ink);
  line-height: 1.5;
}

.maint-item-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 11.5px;
  color: var(--atlas-ink-muted);
}

.panel-muted {
  margin: 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}
</style>
