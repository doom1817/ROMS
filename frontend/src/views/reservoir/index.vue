<script setup>
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { DataLine, Compass, Plus, Refresh, Search } from '@element-plus/icons-vue'
import {
  createReservoir,
  deleteReservoir,
  listReservoirs,
  updateReservoir,
} from '@/api/reservoir'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useWorkspaceStore } from '@/stores/workspace'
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
} = usePagedList(listReservoirs, { keyword: '' })

// ---- 右侧水库工程档案 Inspector ----
const dossierOpen = ref(false)
const currentReservoir = ref(null)

function openDossier(row) {
  currentReservoir.value = row
  dossierOpen.value = true
}

function jumpWithScope(path) {
  if (currentReservoir.value?.id) {
    workspace.setReservoirId(currentReservoir.value.id)
  }
  router.push(path)
}

// ---- 新增 / 编辑对话框（含保证水位 guaranteeWaterLevel 与单调性校验）----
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
  guaranteeWaterLevel: null,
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
  warningWaterLevel: [
    {
      validator: (_rule, val, cb) => {
        if (val != null && form.normalWaterLevel != null && Number(val) < Number(form.normalWaterLevel)) {
          cb(new Error('警戒水位不能低于正常蓄水位'))
        } else {
          cb()
        }
      },
      trigger: 'change',
    },
  ],
  guaranteeWaterLevel: [
    {
      validator: (_rule, val, cb) => {
        if (val != null && form.warningWaterLevel != null && Number(val) < Number(form.warningWaterLevel)) {
          cb(new Error('保证水位不能低于警戒水位'))
        } else {
          cb()
        }
      },
      trigger: 'change',
    },
  ],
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
    guaranteeWaterLevel: null,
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
    guaranteeWaterLevel: row.guaranteeWaterLevel ?? null,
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
      ElMessage.success('水库档案已更新')
    } else {
      await createReservoir(data)
      ElMessage.success('水库档案已创建')
    }
    dialogVisible.value = false
    await Promise.all([load(), workspace.ensureReservoirs(true)])
    if (dossierOpen.value && currentReservoir.value?.id === form.id) {
      currentReservoir.value = records.value.find((r) => r.id === form.id) || currentReservoir.value
    }
  } finally {
    saving.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除水库「${row.reservoirName}」？存在关联监测、设备、巡检、隐患、预警或报告数据时将返回 409 并拒绝删除。`,
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteReservoir(row.id)
  ElMessage.success('删除成功')
  if (currentReservoir.value?.id === row.id) dossierOpen.value = false
  await Promise.all([load(), workspace.ensureReservoirs(true)])
}

onMounted(load)
</script>

<template>
  <div class="archive-workspace">
    <div class="archive-main">
      <section class="surface-panel">
        <div class="filter-bar filter-bar--split">
          <div class="filter-controls">
            <el-input
              v-model="query.keyword"
              placeholder="搜索水库名称"
              clearable
              :prefix-icon="Search"
              style="width: 220px"
              @keyup.enter="search"
              @clear="search"
            />
            <el-button v-if="isFiltered" @click="reset">重置</el-button>
          </div>
          <div class="workspace-actions">
            <el-button :icon="Refresh" @click="load">刷新</el-button>
            <el-button v-if="canManage" type="primary" :icon="Plus" @click="openCreate">新增水库</el-button>
          </div>
        </div>

        <div class="table-container">
          <el-table :data="records" v-loading="loading" highlight-current-row @row-click="openDossier">
            <el-table-column prop="reservoirName" label="水库名称" min-width="140" fixed="left" />
            <el-table-column prop="location" label="所在位置" min-width="140" show-overflow-tooltip />
            <el-table-column prop="managementUnit" label="管理单位" min-width="130" show-overflow-tooltip />
            <el-table-column label="设计库容" min-width="112" align="right" class-name="cell-numeric">
              <template #default="{ row }">
                {{ row.designedCapacity != null ? `${row.designedCapacity} 万m³` : '—' }}
              </template>
            </el-table-column>
            <el-table-column label="正常蓄水位" min-width="112" align="right" class-name="cell-numeric">
              <template #default="{ row }">
                {{ row.normalWaterLevel != null ? `${row.normalWaterLevel} m` : '—' }}
              </template>
            </el-table-column>
            <el-table-column label="警戒水位" min-width="108" align="right" class-name="cell-numeric">
              <template #default="{ row }">
                {{ row.warningWaterLevel != null ? `${row.warningWaterLevel} m` : '—' }}
              </template>
            </el-table-column>
            <el-table-column label="保证水位" min-width="108" align="right" class-name="cell-numeric">
              <template #default="{ row }">
                <span :class="row.guaranteeWaterLevel != null ? 'guarantee-val' : ''">
                  {{ row.guaranteeWaterLevel != null ? `${row.guaranteeWaterLevel} m` : '—' }}
                </span>
              </template>
            </el-table-column>
            <el-table-column label="预警雨量" min-width="108" align="right" class-name="cell-numeric">
              <template #default="{ row }">
                {{ row.warningRainfall != null ? `${row.warningRainfall} mm` : '—' }}
              </template>
            </el-table-column>
            <el-table-column label="更新时间" min-width="148" class-name="cell-numeric">
              <template #default="{ row }">{{ formatTime(row.updateTime || row.createTime) }}</template>
            </el-table-column>
            <el-table-column v-if="canManage" label="操作" width="132" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click.stop="openEdit(row)">编辑</el-button>
                <el-button link type="danger" @click.stop="handleDelete(row)">删除</el-button>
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
        </div>
      </section>
    </div>

    <!-- 右侧水库工程档案 Inspector -->
    <ObjectInspector
      v-model="dossierOpen"
      :title="currentReservoir?.reservoirName || '水库档案'"
      :subtitle="currentReservoir ? `#${currentReservoir.id} · ${currentReservoir.managementUnit || '未填管理单位'}` : ''"
      badge="工程档案"
      badge-tone="teal"
    >
      <template v-if="currentReservoir">
        <div class="wo-section">
          <div class="wo-section-title">水位控制与库容特征值</div>
          <div class="wo-meta-grid">
            <div class="wo-meta-item">
              <label>正常蓄水位</label>
              <span class="cell-numeric">{{ currentReservoir.normalWaterLevel ?? '—' }} m</span>
            </div>
            <div class="wo-meta-item">
              <label>警戒水位</label>
              <span class="cell-numeric">{{ currentReservoir.warningWaterLevel ?? '—' }} m</span>
            </div>
            <div class="wo-meta-item">
              <label>保证水位</label>
              <span class="cell-numeric guarantee-val">{{ currentReservoir.guaranteeWaterLevel ?? '未设定' }}<template v-if="currentReservoir.guaranteeWaterLevel != null"> m</template></span>
            </div>
            <div class="wo-meta-item">
              <label>设计库容</label>
              <span class="cell-numeric">{{ currentReservoir.designedCapacity ?? '—' }} 万m³</span>
            </div>
            <div class="wo-meta-item">
              <label>预警雨量阈值</label>
              <span class="cell-numeric">{{ currentReservoir.warningRainfall ?? '—' }} mm</span>
            </div>
            <div class="wo-meta-item">
              <label>所在位置</label>
              <span>{{ currentReservoir.location || '未填写' }}</span>
            </div>
          </div>
        </div>

        <div v-if="currentReservoir.description" class="wo-section">
          <div class="wo-section-title">工程概况</div>
          <p class="dossier-desc">{{ currentReservoir.description }}</p>
        </div>

        <div class="wo-section">
          <div class="wo-section-title">以此水库为焦点前往</div>
          <div class="quick-jumps">
            <el-button :icon="Compass" @click="jumpWithScope('/dashboard')">工程图志</el-button>
            <el-button :icon="DataLine" @click="jumpWithScope('/monitor')">水文观测</el-button>
          </div>
        </div>
      </template>

      <template #footer>
        <el-button @click="dossierOpen = false">关闭</el-button>
        <el-button v-if="canManage && currentReservoir" type="primary" @click="openEdit(currentReservoir)">
          编辑档案
        </el-button>
      </template>
    </ObjectInspector>

    <!-- 新增 / 编辑水库对话框 -->
    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑水库档案' : '新增水库档案'"
      width="560px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="126px">
        <el-form-item label="水库名称" prop="reservoirName">
          <el-input v-model="form.reservoirName" maxlength="100" />
        </el-form-item>
        <el-form-item label="所在位置" prop="location">
          <el-input v-model="form.location" maxlength="200" />
        </el-form-item>
        <el-form-item label="管理单位" prop="managementUnit">
          <el-input v-model="form.managementUnit" maxlength="100" />
        </el-form-item>
        <el-form-item label="设计库容 (万m³)" prop="designedCapacity">
          <el-input-number v-model="form.designedCapacity" :min="0" :precision="2" :controls="false" class="number-input" />
        </el-form-item>
        <el-form-item label="正常蓄水位 (m)" prop="normalWaterLevel">
          <el-input-number v-model="form.normalWaterLevel" :min="0" :precision="2" :controls="false" class="number-input" />
        </el-form-item>
        <el-form-item label="警戒水位 (m)" prop="warningWaterLevel">
          <el-input-number v-model="form.warningWaterLevel" :min="0" :precision="2" :controls="false" class="number-input" />
          <div class="field-hint">监测水位 ≥ 该值时触发水位预警（须 ≥ 正常蓄水位）</div>
        </el-form-item>
        <el-form-item label="保证水位 (m)" prop="guaranteeWaterLevel">
          <el-input-number v-model="form.guaranteeWaterLevel" :min="0" :precision="2" :controls="false" class="number-input" placeholder="可选高危阈值" />
          <div class="field-hint">监测水位 ≥ 该值时触发最高级别严重预警（须 ≥ 警戒水位）</div>
        </el-form-item>
        <el-form-item label="预警雨量 (mm)" prop="warningRainfall">
          <el-input-number v-model="form.warningRainfall" :min="0" :precision="2" :controls="false" class="number-input" />
          <div class="field-hint">时段雨量 ≥ 该值时自动生成“一般”雨量预警</div>
        </el-form-item>
        <el-form-item label="工程描述" prop="description">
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

<style scoped>
.archive-workspace {
  display: flex;
  align-items: stretch;
  min-height: calc(100vh - var(--atlas-topbar-height) - 40px);
}

.archive-main {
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

.guarantee-val {
  color: var(--status-danger-text);
  font-weight: 600;
}

.dossier-desc {
  margin: 0;
  font-size: var(--app-font-label);
  color: var(--atlas-ink);
  line-height: 1.6;
}

.quick-jumps {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-2);
}
</style>
