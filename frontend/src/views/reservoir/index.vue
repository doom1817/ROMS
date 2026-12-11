<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import {
  createReservoir,
  deleteReservoir,
  listReservoirs,
  updateReservoir,
} from '@/api/reservoir'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'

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
} = usePagedList(listReservoirs, { keyword: '' })

onMounted(load)

const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref()
const form = reactive({
  id: null,
  reservoirName: '',
  location: '',
  managementUnit: '',
  designedCapacity: null,
  normalWaterLevel: null,
  warningWaterLevel: null,
  warningRainfall: null,
  description: '',
})

const rules = {
  reservoirName: [
    { required: true, message: '请输入水库名称', trigger: 'blur' },
    { max: 100, message: '名称不超过 100 字', trigger: 'blur' },
  ],
  location: [{ max: 200, message: '不超过 200 字', trigger: 'blur' }],
  managementUnit: [{ max: 100, message: '不超过 100 字', trigger: 'blur' }],
  description: [{ max: 500, message: '不超过 500 字', trigger: 'blur' }],
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, {
    id: null,
    reservoirName: '',
    location: '',
    managementUnit: '',
    designedCapacity: null,
    normalWaterLevel: null,
    warningWaterLevel: null,
    warningRainfall: null,
    description: '',
  })
  dialogVisible.value = true
}

function openEdit(row) {
  isEdit.value = true
  Object.assign(form, {
    id: row.id,
    reservoirName: row.reservoirName,
    location: row.location || '',
    managementUnit: row.managementUnit || '',
    designedCapacity: row.designedCapacity,
    normalWaterLevel: row.normalWaterLevel,
    warningWaterLevel: row.warningWaterLevel,
    warningRainfall: row.warningRainfall,
    description: row.description || '',
  })
  dialogVisible.value = true
}

async function handleSave() {
  await formRef.value.validate()
  saving.value = true
  try {
    const data = { ...form, id: undefined }
    if (isEdit.value) {
      await updateReservoir(form.id, data)
      ElMessage.success('修改成功')
    } else {
      await createReservoir(data)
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
    await ElMessageBox.confirm(
      `确定删除水库「${row.reservoirName}」？存在关联监测、设备、巡检、隐患、预警或报告数据时将无法删除。`,
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteReservoir(row.id)
  ElMessage.success('删除成功')
  await load()
}
</script>

<template>
  <div class="page">
    <el-card shadow="never">
      <div class="page-toolbar">
        <el-form class="page-filters" inline @submit.prevent="search">
          <el-form-item label="名称">
            <el-input
              v-model="query.keyword"
              placeholder="水库名称关键字"
              clearable
              :prefix-icon="Search"
              @keyup.enter="search"
              @clear="search"
            />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :icon="Search" @click="search">查询</el-button>
            <el-button @click="reset">重置</el-button>
          </el-form-item>
        </el-form>
        <div class="page-actions">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button v-if="canManage" type="primary" :icon="Plus" @click="openCreate">新增水库</el-button>
        </div>
      </div>

      <el-table :data="records" v-loading="loading">
        <el-table-column prop="reservoirName" label="水库名称" min-width="140" fixed="left" />
        <el-table-column prop="location" label="所在位置" min-width="140" show-overflow-tooltip />
        <el-table-column prop="managementUnit" label="管理单位" min-width="140" show-overflow-tooltip />
        <el-table-column label="设计库容" min-width="120" align="right" class-name="cell-numeric">
          <template #default="{ row }">
            <template v-if="row.designedCapacity != null">
              {{ row.designedCapacity }}<span class="cell-unit">万m³</span>
            </template>
            <template v-else>—</template>
          </template>
        </el-table-column>
        <el-table-column label="正常蓄水位" min-width="130" align="right" class-name="cell-numeric">
          <template #default="{ row }">
            <template v-if="row.normalWaterLevel != null">
              {{ row.normalWaterLevel }}<span class="cell-unit">m</span>
            </template>
            <template v-else>—</template>
          </template>
        </el-table-column>
        <el-table-column label="警戒水位" min-width="120" align="right" class-name="cell-numeric">
          <template #default="{ row }">
            <template v-if="row.warningWaterLevel != null">
              {{ row.warningWaterLevel }}<span class="cell-unit">m</span>
            </template>
            <template v-else>—</template>
          </template>
        </el-table-column>
        <el-table-column label="预警雨量" min-width="120" align="right" class-name="cell-numeric">
          <template #default="{ row }">
            <template v-if="row.warningRainfall != null">
              {{ row.warningRainfall }}<span class="cell-unit">mm</span>
            </template>
            <template v-else>—</template>
          </template>
        </el-table-column>
        <el-table-column label="更新时间" min-width="150" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.updateTime || row.createTime) }}</template>
        </el-table-column>
        <el-table-column v-if="canManage" label="操作" width="140" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>

        <template #empty>
          <TableState
            :loading="loading"
            :error="error"
            :is-filtered="isFiltered"
            :can-create="canManage"
            empty-text="还没有水库档案"
            create-text="新增水库"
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
      :title="isEdit ? '编辑水库' : '新增水库'"
      width="560px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="120px">
        <el-form-item label="水库名称" prop="reservoirName">
          <el-input v-model="form.reservoirName" />
        </el-form-item>
        <el-form-item label="所在位置" prop="location">
          <el-input v-model="form.location" />
        </el-form-item>
        <el-form-item label="管理单位" prop="managementUnit">
          <el-input v-model="form.managementUnit" />
        </el-form-item>
        <el-form-item label="设计库容(万m³)" prop="designedCapacity">
          <el-input-number v-model="form.designedCapacity" :min="0" :precision="2" :controls="false" class="number-input" />
        </el-form-item>
        <el-form-item label="正常蓄水位(m)" prop="normalWaterLevel">
          <el-input-number v-model="form.normalWaterLevel" :min="0" :precision="2" :controls="false" class="number-input" />
        </el-form-item>
        <el-form-item label="警戒水位(m)" prop="warningWaterLevel">
          <el-input-number v-model="form.warningWaterLevel" :min="0" :precision="2" :controls="false" class="number-input" />
          <div class="field-hint">监测水位 ≥ 该值时自动生成“严重”水位预警</div>
        </el-form-item>
        <el-form-item label="预警雨量(mm)" prop="warningRainfall">
          <el-input-number v-model="form.warningRainfall" :min="0" :precision="2" :controls="false" class="number-input" />
          <div class="field-hint">监测雨量 ≥ 该值时自动生成“一般”雨量预警</div>
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>
