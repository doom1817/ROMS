<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import {
  createEquipment,
  createMaintenance,
  deleteEquipment,
  deleteMaintenance,
  listEquipment,
  listMaintenances,
  updateEquipment,
} from '@/api/equipment'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useReservoirOptions } from '@/composables/useReservoirOptions'
import { EQUIPMENT_STATUS_OPTIONS, EQUIPMENT_STATUS_TAG } from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'
import ImageUploader from '@/components/ImageUploader.vue'
import { listAttachments } from '@/api/file'

const { canManage } = usePermission()

const { options: reservoirOptions, load: loadOptions, nameOf } = useReservoirOptions()

const statusOptions = EQUIPMENT_STATUS_OPTIONS
const statusTagType = EQUIPMENT_STATUS_TAG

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
} = usePagedList(listEquipment, { reservoirId: null, equipmentType: '', status: null })

onMounted(async () => {
  await loadOptions()
  await load()
})

// 购置/维护日期不允许晚于当天（后端 @PastOrPresent）
const disableFuture = (date) => date.getTime() > Date.now()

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
    reservoirId: query.reservoirId,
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
  const files = await listAttachments('EQUIPMENT', row.id)
  form.attachmentIds = files.map((a) => ({ fileId: a.id, url: a.url, caption: a.caption || '', available: a.available }))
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
      ElMessage.success('修改成功')
    } else {
      await createEquipment(data)
      ElMessage.success('新增成功')
    }
    dialogVisible.value = false
    await load()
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
  await load()
}

// ---- 设备维修记录（登记会同步设备最近维护日期，故写操作后需回刷主列表）----
const maintenanceVisible = ref(false)
const currentEquipment = ref(null)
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

const {
  loading: maintenanceLoading,
  error: maintenanceError,
  records: maintenanceRecords,
  total: maintenanceTotal,
  pagination: maintenancePagination,
  load: loadMaintenances,
  handlePageChange: handleMaintenancePageChange,
  handleSizeChange: handleMaintenanceSizeChange,
} = usePagedList((params) => listMaintenances(currentEquipment.value.id, params), {})

const maintenanceRules = {
  maintenanceContent: [
    { required: true, message: '请输入维修内容', trigger: 'blur' },
    { max: 500, message: '不超过 500 字', trigger: 'blur' },
  ],
  maintenancePerson: [{ max: 100, message: '不超过 100 字', trigger: 'blur' }],
  remark: [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
}

function openMaintenance(row) {
  currentEquipment.value = row
  showMaintenanceForm.value = false
  maintenanceVisible.value = true
  return loadMaintenances()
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
    ElMessage.success('登记成功，设备最近维护日期已同步')
    showMaintenanceForm.value = false
    await Promise.all([loadMaintenances(), refreshCurrentEquipment()])
  } finally {
    maintenanceSaving.value = false
  }
}

// 同步后的最近维护日期来自后端，回刷主列表并更新弹窗头部展示值
async function refreshCurrentEquipment() {
  await load()
  const latest = records.value.find((item) => item.id === currentEquipment.value?.id)
  if (latest) {
    currentEquipment.value = latest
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
  ElMessage.success('删除成功')
  await loadMaintenances()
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
          <el-form-item label="设备类型">
            <el-input
              v-model="query.equipmentType"
              placeholder="如：闸门启闭机"
              clearable
              class="filter-input"
              @keyup.enter="search"
            />
          </el-form-item>
          <el-form-item label="运行状态">
            <el-select v-model="query.status" placeholder="全部" clearable class="filter-select-sm">
              <el-option v-for="item in statusOptions" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :icon="Search" @click="search">查询</el-button>
            <el-button @click="reset">重置</el-button>
          </el-form-item>
        <el-form-item label="现场照片">
          <ImageUploader v-model="maintenanceForm.attachmentIds" />
        </el-form-item>
        </el-form>
        <div class="page-actions">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button v-if="canManage" type="primary" :icon="Plus" @click="openCreate">新增设备</el-button>
        </div>
      </div>

      <el-table :data="records" v-loading="loading">
        <el-table-column prop="equipmentName" label="设备名称" min-width="140" fixed="left" show-overflow-tooltip />
        <el-table-column prop="equipmentType" label="设备类型" min-width="110" />
        <el-table-column label="所属水库" min-width="120">
          <template #default="{ row }">{{ nameOf(row.reservoirId) }}</template>
        </el-table-column>
        <el-table-column prop="location" label="安装位置" min-width="140" show-overflow-tooltip />
        <el-table-column label="运行状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusTagType[row.status] || 'info'">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="purchaseDate" label="购置日期" width="110" class-name="cell-numeric" />
        <el-table-column label="最近维护" width="110" class-name="cell-numeric">
          <template #default="{ row }">{{ row.lastMaintenanceDate || '—' }}</template>
        </el-table-column>
        <el-table-column prop="description" label="描述" min-width="150" show-overflow-tooltip />
        <el-table-column label="登记时间" min-width="150" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" :width="canManage ? 200 : 100" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openMaintenance(row)">维修记录</el-button>
            <el-button v-if="canManage" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canManage" link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>

        <template #empty>
          <TableState
            :loading="loading"
            :error="error"
            :is-filtered="isFiltered"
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
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑设备' : '新增设备'"
      width="560px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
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
            <el-radio-button v-for="item in statusOptions" :key="item" :value="item">{{ item }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="购置日期" prop="purchaseDate">
          <el-date-picker
            v-model="form.purchaseDate"
            type="date"
            placeholder="选择日期"
            value-format="YYYY-MM-DD"
            :disabled-date="disableFuture"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="最近维护日期" prop="lastMaintenanceDate">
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
      <el-form-item label="现场照片">
        <ImageUploader v-model="form.attachmentIds" />
      </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="maintenanceVisible" title="设备维修记录" width="880px" destroy-on-close>
      <el-descriptions :column="3" border size="small" class="maintenance-summary">
        <el-descriptions-item label="设备">{{ currentEquipment?.equipmentName }}</el-descriptions-item>
        <el-descriptions-item label="运行状态">{{ currentEquipment?.status }}</el-descriptions-item>
        <el-descriptions-item label="最近维护日期">
          {{ currentEquipment?.lastMaintenanceDate || '—' }}
        </el-descriptions-item>
      </el-descriptions>

      <div class="maintenance-toolbar">
        <span class="maintenance-count">共 {{ maintenanceTotal }} 条维修记录</span>
        <el-button
          v-if="canManage && !showMaintenanceForm"
          type="primary"
          :icon="Plus"
          @click="openMaintenanceForm"
        >
          登记维修记录
        </el-button>
      </div>

      <el-form
        v-if="showMaintenanceForm"
        ref="maintenanceFormRef"
        :model="maintenanceForm"
        :rules="maintenanceRules"
        label-width="90px"
        class="maintenance-form"
      >
        <p class="dialog-hint">
          登记后设备「最近维护日期」自动同步为本次维修日期（仅当本次更晚时），避免旧记录覆盖新值。
        </p>
        <el-form-item label="维修时间" prop="maintenanceTime">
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
            placeholder="维修部位、故障现象与处理措施"
          />
        </el-form-item>
        <el-form-item label="维修人员" prop="maintenancePerson">
          <el-input v-model="maintenanceForm.maintenancePerson" maxlength="100" placeholder="如：张工 / 某某机电维修公司" />
        </el-form-item>
        <el-form-item label="维修费用" prop="maintenanceCost">
          <el-input-number
            v-model="maintenanceForm.maintenanceCost"
            :min="0"
            :precision="2"
            :controls="false"
            class="cost-input"
            placeholder="可不填"
          />
          <span class="cost-unit">元</span>
        </el-form-item>
        <el-form-item label="备注" prop="remark">
          <el-input v-model="maintenanceForm.remark" type="textarea" :rows="2" maxlength="500" show-word-limit />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="maintenanceSaving" @click="handleMaintenanceSave">保存</el-button>
          <el-button @click="showMaintenanceForm = false">取消</el-button>
        </el-form-item>
      </el-form>

      <el-table :data="maintenanceRecords" v-loading="maintenanceLoading" size="small">
        <el-table-column label="维修时间" min-width="150" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.maintenanceTime) }}</template>
        </el-table-column>
        <el-table-column prop="maintenanceContent" label="维修内容" min-width="200" show-overflow-tooltip />
        <el-table-column label="维修人员" min-width="110">
          <template #default="{ row }">{{ row.maintenancePerson || '—' }}</template>
        </el-table-column>
        <el-table-column label="维修费用" width="130" align="right" class-name="cell-numeric">
          <template #default="{ row }">
            <template v-if="row.maintenanceCost != null">
              {{ Number(row.maintenanceCost).toFixed(2) }}<span class="cell-unit">元</span>
            </template>
            <template v-else>—</template>
          </template>
        </el-table-column>
        <el-table-column label="备注" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.remark || '—' }}</template>
        </el-table-column>
        <el-table-column label="登记时间" min-width="150" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column v-if="canManage" label="操作" width="80" fixed="right">
          <template #default="{ row }">
            <el-button link type="danger" @click="handleMaintenanceDelete(row)">删除</el-button>
          </template>
        </el-table-column>

        <template #empty>
          <TableState
            :loading="maintenanceLoading"
            :error="maintenanceError"
            :can-create="canManage && !showMaintenanceForm"
            empty-text="该设备暂无维修记录"
            create-text="登记维修记录"
            @retry="loadMaintenances"
            @create="openMaintenanceForm"
          />
        </template>
      </el-table>

      <div class="page-pagination">
        <el-pagination
          :current-page="maintenancePagination.current"
          :page-size="maintenancePagination.size"
          :page-sizes="[10, 20, 50]"
          :total="maintenanceTotal"
          layout="total, sizes, prev, pager, next, jumper"
          @current-change="handleMaintenancePageChange"
          @size-change="handleMaintenanceSizeChange"
        />
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.maintenance-summary {
  margin-bottom: var(--app-space-3);
}

.maintenance-toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: var(--app-space-3);
}

.maintenance-count {
  font-size: var(--app-font-label);
  color: var(--el-text-color-secondary);
}

.maintenance-form {
  padding: var(--app-space-3) var(--app-space-3) 0;
  margin-bottom: var(--app-space-3);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--app-radius-md);
  background: var(--el-fill-color-lighter);
}

.cost-input {
  width: 160px;
}

.cost-unit {
  margin-left: var(--app-space-2);
  font-size: var(--app-font-label);
  color: var(--el-text-color-secondary);
}
</style>
