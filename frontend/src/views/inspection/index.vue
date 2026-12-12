<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import {
  createInspection,
  deleteInspection,
  getInspection,
  listInspections,
  updateInspection,
} from '@/api/inspection'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useReservoirOptions } from '@/composables/useReservoirOptions'
import {
  INSPECTION_ITEM_TYPES,
  INSPECTION_STATUS_OPTIONS,
  INSPECTION_STATUS_TAG,
} from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'
import ImageUploader from '@/components/ImageUploader.vue'
import { listAttachments } from '@/api/file'

const { isInspector, canManage } = usePermission()

// INSPECTOR 数据范围由服务端强制为本人，巡检人筛选对其无意义
const showInspectorFilter = computed(() => !isInspector.value)

const { options: reservoirOptions, load: loadOptions, nameOf } = useReservoirOptions()

const statusOptions = INSPECTION_STATUS_OPTIONS
const statusTagType = INSPECTION_STATUS_TAG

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
  return listInspections({ ...params, ...rest, startTime, endTime })
}, { reservoirId: null, inspectorId: null, status: null, timeRange: null })

onMounted(async () => {
  await loadOptions()
  await load()
})

// 巡检时间不允许晚于当前（后端 @PastOrPresent）
const disableFuture = (date) => date.getTime() > Date.now()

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

/** 四类检查对象的空行模板，与后端 InspectionItems.ITEM_TYPES 同序 */
function emptyItems() {
  return INSPECTION_ITEM_TYPES.map((itemType) => ({
    itemType,
    result: '正常',
    location: '',
    description: '',
  }))
}

/**
 * 由检查项推导状态，口径与后端 InspectionItems.deriveStatus 一致：
 * 任一异常→异常；否则任一无法检查→无法检查；全正常→正常。
 * 只用于界面即时回显，最终以服务端返回为准。
 */
const derivedStatus = computed(() => {
  const results = form.items.map((item) => item.result)
  if (!results.length) return null
  if (results.includes('异常')) return '异常'
  if (results.includes('无法检查')) return '无法检查'
  return '正常'
})

/** 至少一项异常/无法检查时必须写说明，避免"异常"两个字查不出问题在哪 */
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
    reservoirId: query.reservoirId,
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
    // 列表接口不带检查项明细，须取详情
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
  form.attachmentIds = files.map((a) => ({ fileId: a.id, url: a.url, caption: a.caption || '', available: a.available }))
  dialogVisible.value = true
}

async function handleSave() {
  await formRef.value.validate()
  if (!validateItemsFilled()) {
    return
  }
  saving.value = true
  try {
    // 未填写的检查项视为本次未检查，不提交空行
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
      // 提交了检查项时状态由服务端推导，此字段仅用于校验不矛盾
      status: items.length ? null : form.status,
      attachmentUrl: form.attachmentUrl || null,
      attachmentIds: form.attachmentIds.map((item) => item.fileId),
      items,
    }
    if (isEdit.value) {
      await updateInspection(form.id, { ...data, version: form.version })
      ElMessage.success('修改成功')
    } else {
      await createInspection(data)
      ElMessage.success('登记成功')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除 ${nameOf(row.reservoirId)} 在 ${formatTime(row.inspectionTime)} 的巡检记录？`,
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteInspection(row.id)
  ElMessage.success('删除成功')
  await load()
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
          <el-form-item v-if="showInspectorFilter" label="巡检人 ID">
            <el-input-number
              v-model="query.inspectorId"
              :min="1"
              :controls="false"
              placeholder="按用户 ID 筛选"
              class="filter-number"
            />
          </el-form-item>
          <el-form-item label="状态">
            <el-select v-model="query.status" placeholder="全部" clearable class="filter-select-sm">
              <el-option v-for="item in statusOptions" :key="item" :label="item" :value="item" />
            </el-select>
          </el-form-item>
          <el-form-item label="巡检时间">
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
          <el-button type="primary" :icon="Plus" @click="openCreate">登记巡检</el-button>
        </div>
      </div>

      <el-table :data="records" v-loading="loading">
        <el-table-column label="巡检时间" min-width="150" fixed="left" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.inspectionTime) }}</template>
        </el-table-column>
        <el-table-column label="水库" min-width="120">
          <template #default="{ row }">{{ nameOf(row.reservoirId) }}</template>
        </el-table-column>
        <el-table-column label="巡检人 ID" width="100" class-name="cell-numeric">
          <template #default="{ row }">{{ row.inspectorId }}</template>
        </el-table-column>
        <el-table-column prop="inspectionContent" label="巡检内容" min-width="180" show-overflow-tooltip />
        <el-table-column prop="inspectionResult" label="巡检结果" min-width="180" show-overflow-tooltip />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusTagType[row.status] || 'info'">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="附件" width="80">
          <template #default="{ row }">
            <el-link v-if="row.attachmentUrl" :href="row.attachmentUrl" target="_blank" type="primary">查看</el-link>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="canManage" link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>

        <template #empty>
          <TableState
            :loading="loading"
            :error="error"
            :is-filtered="isFiltered"
            empty-text="还没有巡检记录"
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
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑巡检记录' : '登记巡检记录'"
      width="680px"
      destroy-on-close
    >
      <p class="dialog-hint">巡检人默认为当前登录用户，登记后不可转移。</p>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <div class="form-group">
          <p class="form-group-title">巡检对象与时间</p>
          <el-form-item label="巡检水库" prop="reservoirId">
            <el-select v-model="form.reservoirId" placeholder="请选择水库" filterable style="width: 100%">
              <el-option
                v-for="item in reservoirOptions"
                :key="item.id"
                :label="item.reservoirName"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="巡检时间" prop="inspectionTime">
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

        <!-- P5：主状态不再手填，由下面四类检查项推导，避免"有问题却记成正常" -->
        <div class="form-group">
          <p class="form-group-title">检查清单</p>
          <p class="dialog-hint">
            按对象逐项检查；有异常或无法检查的部位请写明位置与情况。
            <span class="derived-status">
              巡检状态：<el-tag :type="INSPECTION_STATUS_TAG[derivedStatus] || 'info'" size="small">
                {{ derivedStatus || '—' }}
              </el-tag>
            </span>
          </p>
          <div v-for="item in form.items" :key="item.itemType" class="check-item">
            <span class="check-item-name">{{ item.itemType }}</span>
            <el-radio-group v-model="item.result" size="small" class="check-item-result">
              <el-radio-button v-for="opt in statusOptions" :key="opt" :value="opt">{{ opt }}</el-radio-button>
            </el-radio-group>
            <el-input
              v-model="item.location"
              size="small"
              maxlength="200"
              placeholder="具体部位，如大坝背水坡"
              class="check-item-location"
            />
            <el-input
              v-model="item.description"
              size="small"
              maxlength="300"
              placeholder="检查说明"
              class="check-item-desc"
            />
          </div>
        </div>

        <div class="form-group">
          <p class="form-group-title">巡检记录</p>
          <el-form-item label="巡检内容" prop="inspectionContent">
            <el-input v-model="form.inspectionContent" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="巡检部位、项目与情况描述" />
          </el-form-item>
          <el-form-item label="巡检结果" prop="inspectionResult">
            <el-input v-model="form.inspectionResult" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="发现的问题与结论" />
          </el-form-item>
          <el-form-item label="现场照片">
            <ImageUploader v-model="form.attachmentIds" />
          </el-form-item>
          <el-form-item label="附件地址" prop="attachmentUrl">
            <el-input v-model="form.attachmentUrl" maxlength="255" placeholder="图片或文档链接" />
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>
