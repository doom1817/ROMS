<script setup>
import { onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Download, Refresh, Search, Upload, WarningFilled } from '@element-plus/icons-vue'
import {
  createMonitorData,
  deleteMonitorData,
  downloadMonitorTemplate,
  exportMonitorData,
  getMonitorStatistics,
  getTrendHint,
  importMonitorData,
  listMonitorData,
  updateMonitorData,
} from '@/api/monitor'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useReservoirOptions } from '@/composables/useReservoirOptions'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'

const { canManage } = usePermission()

// 阈值判断需要 waterLevel / rainfall 之外的水库警戒值，故取含阈值的完整列表
const { options: reservoirOptions, optionMap, load: loadOptions, nameOf } = useReservoirOptions({ full: true })

const statistics = ref(null)
const statisticsLoading = ref(false)
const trendHint = ref(null)
const trendLoading = ref(false)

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
  return listMonitorData({ ...params, ...rest, startTime, endTime })
}, { reservoirId: null, timeRange: null })

async function loadStatistics() {
  if (!query.reservoirId) {
    statistics.value = null
    return
  }
  statisticsLoading.value = true
  try {
    statistics.value = await getMonitorStatistics(query.reservoirId)
  } finally {
    statisticsLoading.value = false
  }
}

watch(() => query.reservoirId, () => {
  loadStatistics()
  loadTrendHint()
})

async function loadTrendHint() {
  if (!query.reservoirId) {
    trendHint.value = null
    return
  }
  trendLoading.value = true
  try {
    trendHint.value = await getTrendHint(query.reservoirId)
  } finally {
    trendLoading.value = false
  }
}

onMounted(async () => {
  await loadOptions()
  await load()
})

// 达标判断：阈值与实测值都非空，且实测值 ≥ 阈值
function isOverThreshold(row, valueKey, thresholdKey) {
  const threshold = optionMap.value[row.reservoirId]?.[thresholdKey]
  return threshold != null && row[valueKey] != null && row[valueKey] >= threshold
}

// 颜色之外必须给出文字说明，避免只靠红色传达超限
function overThresholdHint(row, thresholdKey, unit) {
  const threshold = optionMap.value[row.reservoirId]?.[thresholdKey]
  return `已达到或超过警戒值 ${threshold} ${unit}，系统已自动生成预警`
}

// 超限单元格整格告警：状态层 + 3px 工程红左轨（DESIGN §8），文字与图标另行给出
function waterCellClass({ row }) {
  return isOverThreshold(row, 'waterLevel', 'warningWaterLevel')
    ? 'cell-numeric cell-warn'
    : 'cell-numeric'
}

function rainfallCellClass({ row }) {
  return isOverThreshold(row, 'rainfall', 'warningRainfall')
    ? 'cell-numeric cell-warn'
    : 'cell-numeric'
}

const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref()
const form = reactive({
  id: null,
  version: null,
  reservoirId: null,
  monitorTime: '',
  dataSource: '',
  waterLevel: null,
  rainfall: null,
  storageCapacity: null,
  remark: '',
})

const rules = {
  reservoirId: [{ required: true, message: '请选择水库', trigger: 'change' }],
  monitorTime: [{ required: true, message: '请选择监测时间', trigger: 'change' }],
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, {
    id: null,
    version: null,
    reservoirId: query.reservoirId,
    monitorTime: '',
    dataSource: '',
    waterLevel: null,
    rainfall: null,
    storageCapacity: null,
    remark: '',
  })
  dialogVisible.value = true
}

function openEdit(row) {
  isEdit.value = true
  Object.assign(form, {
    id: row.id,
    version: row.version ?? null,
    reservoirId: row.reservoirId,
    monitorTime: formatTime(row.monitorTime),
    dataSource: row.dataSource || '',
    waterLevel: row.waterLevel,
    rainfall: row.rainfall,
    storageCapacity: row.storageCapacity,
    remark: row.remark || '',
  })
  dialogVisible.value = true
}

async function handleSave() {
  await formRef.value.validate()
  if (form.waterLevel == null && form.rainfall == null && form.storageCapacity == null) {
    ElMessage.warning('水位、雨量、库容至少填写一项')
    return
  }
  saving.value = true
  try {
    const data = {
      reservoirId: form.reservoirId,
      monitorTime: form.monitorTime,
      dataSource: form.dataSource || null,
      waterLevel: form.waterLevel,
      rainfall: form.rainfall,
      storageCapacity: form.storageCapacity,
      remark: form.remark || null,
    }
    if (isEdit.value) {
      await updateMonitorData(form.id, { ...data, version: form.version })
      ElMessage.success('修改成功，已按新值重算预警')
    } else {
      await createMonitorData(data)
      ElMessage.success('录入成功')
    }
    dialogVisible.value = false
    await Promise.all([load(), loadStatistics()])
  } finally {
    saving.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除 ${nameOf(row.reservoirId)} 在 ${formatTime(row.monitorTime)} 的监测数据？其未处理预警将一并删除。`,
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteMonitorData(row.id)
  ElMessage.success('删除成功')
  await Promise.all([load(), loadStatistics()])
}

// 下载统一走 Blob；文件名由前端决定，中文名在主流浏览器都能正确落地
function saveBlob(blob, fileName) {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

async function handleDownloadTemplate() {
  const blob = await downloadMonitorTemplate()
  saveBlob(blob, '监测数据导入模板.csv')
}

async function handleExport() {
  const [startTime, endTime] = query.timeRange || []
  const blob = await exportMonitorData({ reservoirId: query.reservoirId, startTime, endTime })
  const stamp = new Date().toISOString().slice(0, 10).replace(/-/g, '')
  saveBlob(blob, `监测数据-${stamp}.csv`)
  ElMessage.success('导出成功')
}

// 导入：结果只做页面内反馈。后端已在导入动作上记一条汇总日志，前端不再重复发请求
const importVisible = ref(false)
const importing = ref(false)
const importResult = ref(null)
const importUploadRef = ref()

function openImport() {
  importResult.value = null
  importVisible.value = true
}

async function handleFileChange(uploadFile) {
  const file = uploadFile.raw
  if (!file) {
    return
  }
  if (!/\.csv$/i.test(file.name)) {
    ElMessage.warning('请选择 .csv 文件')
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.warning('CSV 文件不能超过 5MB')
    return
  }
  importing.value = true
  try {
    importResult.value = await importMonitorData(file)
    if (importResult.value.successCount > 0) {
      await Promise.all([load(), loadStatistics()])
    }
  } finally {
    importing.value = false
    importUploadRef.value?.clearFiles()
  }
}
</script>

<template>
  <div class="page">
    <el-card shadow="never" class="monitor-surface">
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
          <el-form-item label="监测时间">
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
          <el-button :icon="Download" @click="handleExport">导出 CSV</el-button>
          <el-button v-if="canManage" :icon="Upload" @click="openImport">导入数据</el-button>
          <el-button v-if="canManage" type="primary" :icon="Plus" @click="openCreate">录入数据</el-button>
        </div>
      </div>

      <!-- 当前筛选范围的统计：平铺为表格的支撑信息，不套卡片打断「表格紧随工具栏」 -->
      <div v-if="query.reservoirId && statistics" v-loading="statisticsLoading" class="stats-strip">
        <span class="stats-label"><i aria-hidden="true" />当前筛选统计</span>
        <span class="stats-item"><small>数据</small><b class="cell-numeric">{{ statistics.dataCount }}</b><em>条</em></span>
        <span class="stats-item"><small>最高水位</small><b class="cell-numeric">{{ statistics.maxWaterLevel ?? '—' }}</b><em>m</em></span>
        <span class="stats-item"><small>平均雨量</small><b class="cell-numeric">{{ statistics.averageRainfall ?? '—' }}</b><em>mm</em></span>
      </div>

      <!-- 水位趋势：不可估计时明确显示原因，不显示 0、不复用上次结果 -->
      <div v-if="query.reservoirId" v-loading="trendLoading" class="trend-strip">
        <span class="trend-label"><i aria-hidden="true" />水位趋势</span>
        <template v-if="trendHint && trendHint.estimable">
          <span class="trend-item"><small>变化速率</small><b class="cell-numeric">+{{ trendHint.slope }}</b><em>m/h</em></span>
          <span class="trend-item"><small>外推水位</small><b class="cell-numeric">{{ trendHint.forecastWaterLevel }}</b><em>m</em></span>
          <span class="trend-item"><small>提前量</small><b class="cell-numeric">{{ trendHint.leadHours }}</b><em>h</em></span>
          <span class="trend-item"><small>拟合优度</small><b class="cell-numeric">{{ trendHint.rSquared }}</b></span>
          <span class="trend-item"><small>估计区间</small><b class="cell-numeric">{{ trendHint.intervalLower }} ~ {{ trendHint.intervalUpper }}</b><em>m</em></span>
          <span class="trend-tag">{{ trendHint.strategy === 'QUADRATIC' ? '二次拟合' : '线性退化' }}</span>
        </template>
        <span v-else class="trend-reason">{{ trendHint?.reasonText || '暂不可估计' }}</span>
      </div>

      <el-table :data="records" v-loading="loading">
        <el-table-column label="监测时间" min-width="150" fixed="left" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.monitorTime) }}</template>
        </el-table-column>
        <el-table-column label="水库" min-width="120">
          <template #default="{ row }">{{ nameOf(row.reservoirId) }}</template>
        </el-table-column>
        <el-table-column label="水位" min-width="120" align="right" :class-name="waterCellClass">
          <template #default="{ row }">
            <span
              v-if="isOverThreshold(row, 'waterLevel', 'warningWaterLevel')"
              class="cell-over-threshold"
              :title="overThresholdHint(row, 'warningWaterLevel', 'm')"
            >
              <el-icon><WarningFilled /></el-icon>
              {{ row.waterLevel }}<span class="cell-unit">m</span>
            </span>
            <template v-else-if="row.waterLevel != null">
              <span class="cell-numeric">{{ row.waterLevel }}</span><span class="cell-unit">m</span>
            </template>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="雨量" min-width="120" align="right" :class-name="rainfallCellClass">
          <template #default="{ row }">
            <span
              v-if="isOverThreshold(row, 'rainfall', 'warningRainfall')"
              class="cell-over-threshold"
              :title="overThresholdHint(row, 'warningRainfall', 'mm')"
            >
              <el-icon><WarningFilled /></el-icon>
              {{ row.rainfall }}<span class="cell-unit">mm</span>
            </span>
            <template v-else-if="row.rainfall != null">
              <span class="cell-numeric">{{ row.rainfall }}</span><span class="cell-unit">mm</span>
            </template>
            <span v-else>—</span>
          </template>
        </el-table-column>
        <el-table-column label="库容" min-width="110" align="right" class-name="cell-numeric">
          <template #default="{ row }">
            <template v-if="row.storageCapacity != null">
              {{ row.storageCapacity }}<span class="cell-unit">万m³</span>
            </template>
            <template v-else>—</template>
          </template>
        </el-table-column>
        <el-table-column prop="dataSource" label="数据来源" min-width="100" />
        <el-table-column prop="remark" label="备注" min-width="140" show-overflow-tooltip />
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
            empty-text="还没有监测数据"
            create-text="录入数据"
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
      :title="isEdit ? '编辑监测数据' : '录入监测数据'"
      width="520px"
      destroy-on-close
    >
      <p class="dialog-hint">水位、雨量、库容至少填写一项；达到水库警戒阈值时将自动生成预警。</p>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="水库" prop="reservoirId">
          <el-select v-model="form.reservoirId" placeholder="请选择水库" filterable style="width: 100%">
            <el-option
              v-for="item in reservoirOptions"
              :key="item.id"
              :label="item.reservoirName"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="监测时间" prop="monitorTime">
          <el-date-picker
            v-model="form.monitorTime"
            type="datetime"
            placeholder="选择监测时间"
            value-format="YYYY-MM-DD HH:mm:ss"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="水位（m）">
          <el-input-number v-model="form.waterLevel" :min="0" :precision="2" :controls="false" class="number-input" placeholder="至少填一项" />
        </el-form-item>
        <el-form-item label="雨量（mm）">
          <el-input-number v-model="form.rainfall" :min="0" :precision="2" :controls="false" class="number-input" />
        </el-form-item>
        <el-form-item label="库容（万m³）">
          <el-input-number v-model="form.storageCapacity" :min="0" :precision="2" :controls="false" class="number-input" />
        </el-form-item>
        <el-form-item label="数据来源">
          <el-input v-model="form.dataSource" maxlength="30" placeholder="如：人工录入、自动监测站" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="200" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="importVisible" title="导入监测数据" width="600px" destroy-on-close>
      <p class="dialog-hint">
        仅支持 UTF-8 编码的 CSV，单文件不超过 5MB、单次不超过 2000 行；
        水库名称需与系统内完全一致，时间格式为 <code>yyyy-MM-dd HH:mm:ss</code>，且不得晚于当前时间。
      </p>
      <div class="import-actions">
        <el-button :icon="Download" @click="handleDownloadTemplate">下载导入模板</el-button>
        <span class="import-tip">建议先下载模板填写；导出的文件也可原样导回</span>
      </div>

      <el-upload
        ref="importUploadRef"
        drag
        action="#"
        accept=".csv"
        :auto-upload="false"
        :show-file-list="false"
        :on-change="handleFileChange"
      >
        <el-icon class="import-upload-icon"><Upload /></el-icon>
        <div class="el-upload__text">将 CSV 文件拖到此处，或<em>点击选择</em></div>
      </el-upload>

      <div v-if="importing" v-loading="importing" class="import-loading">正在逐行校验并导入…</div>

      <div v-if="importResult" class="import-result">
        <div class="import-summary">
          <span>共处理 <b>{{ importResult.successCount + importResult.failCount }}</b> 行</span>
          <span class="import-ok">成功 <b>{{ importResult.successCount }}</b> 行</span>
          <span v-if="importResult.failCount" class="import-fail">失败 <b>{{ importResult.failCount }}</b> 行</span>
        </div>
        <el-alert
          v-if="importResult.overThresholdCount"
          type="warning"
          :closable="false"
          show-icon
          class="import-alert"
          :title="`本次导入的 ${importResult.successCount} 条数据中，有 ${importResult.overThresholdCount} 条达到警戒阈值`"
          description="导入不会自动生成预警，避免一次涌入过多记录淹没预警列表。如需生成预警，可在列表中对这条数据点「编辑」再保存，系统会按最新值重算。"
        />
        <div v-if="importResult.errors?.length" class="import-errors">
          <div class="import-errors-title">
            <span>错误明细（行号为文件实际行号，表头为第 1 行）</span>
            <span v-if="importResult.failCount > importResult.errors.length">
              仅显示前 {{ importResult.errors.length }} 条
            </span>
          </div>
          <ul>
            <li v-for="item in importResult.errors" :key="item.row">
              <span class="import-row">第 {{ item.row }} 行</span>
              <span>{{ item.message }}</span>
            </li>
          </ul>
        </div>
      </div>

      <template #footer>
        <el-button @click="importVisible = false">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.monitor-surface {
  overflow: hidden;
}

.monitor-surface :deep(.el-card__body) {
  padding-top: var(--app-space-5);
}

.trend-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-4);
  margin: 0 0 var(--app-space-4);
  padding: var(--app-space-3) var(--app-space-4);
  border: 1px solid rgba(8, 125, 128, 0.18);
  border-radius: var(--app-radius-lg);
  background: linear-gradient(108deg, rgba(255, 248, 232, 0.85), rgba(255, 255, 255, 0.65));
  font-size: var(--app-font-label);
}

.trend-label {
  display: inline-flex;
  align-items: center;
  gap: var(--app-space-2);
  font-weight: 600;
  white-space: nowrap;
}

.trend-label i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--el-color-warning);
}

.trend-item {
  display: inline-flex;
  align-items: baseline;
  gap: 4px;
  white-space: nowrap;
}

.trend-item small {
  color: var(--el-text-color-secondary);
}

.trend-item b {
  font-size: var(--app-font-value);
  font-weight: 600;
}

.trend-item em {
  color: var(--el-text-color-secondary);
  font-style: normal;
}

.trend-tag {
  margin-left: auto;
  padding: 2px 8px;
  border-radius: var(--app-radius-sm);
  background: rgba(8, 125, 128, 0.1);
  color: var(--el-color-primary);
}

.trend-reason {
  color: var(--el-text-color-secondary);
}

.stats-strip {
  display: flex;
  flex-wrap: wrap;
  align-items: stretch;
  gap: 0;
  margin: 0 0 var(--app-space-4);
  overflow: hidden;
  border: 1px solid rgba(8, 125, 128, 0.18);
  border-radius: var(--app-radius-lg);
  background:
    linear-gradient(108deg, rgba(234, 246, 245, 0.9), rgba(255, 255, 255, 0.6) 54%, rgba(231, 246, 245, 0.7));
  font-size: var(--app-font-label);
}

.stats-label {
  display: inline-flex;
  align-items: center;
  gap: var(--app-space-2);
  min-width: 150px;
  padding: var(--app-space-3) var(--app-space-4);
  color: var(--el-text-color-secondary);
}

.stats-label i {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--el-color-primary);
  box-shadow: 0 0 0 4px rgba(30, 107, 255, 0.12), 0 0 14px rgba(30, 107, 255, 0.45);
}

.stats-item {
  display: inline-flex;
  align-items: baseline;
  gap: 3px;
  padding: var(--app-space-3) var(--app-space-5);
  border-left: 1px solid rgba(8, 125, 128, 0.16);
}

.stats-item small {
  margin-right: var(--app-space-2);
  color: var(--el-text-color-secondary);
  font-size: var(--app-font-caption);
}

.stats-item em {
  color: var(--el-text-color-secondary);
  font-size: 11px;
  font-style: normal;
}

.stats-item b {
  font-size: var(--app-font-title);
  color: var(--el-text-color-primary);
}

.import-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-3);
  margin-bottom: var(--app-space-4);
}

.import-tip {
  color: var(--el-text-color-secondary);
  font-size: var(--app-font-caption);
}

.import-upload-icon {
  margin-bottom: var(--app-space-2);
  color: var(--el-text-color-placeholder);
}

.import-loading {
  min-height: 48px;
  margin-top: var(--app-space-4);
  color: var(--el-text-color-secondary);
  font-size: var(--app-font-label);
}

.import-result {
  margin-top: var(--app-space-4);
}

.import-summary {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-4);
  padding: var(--app-space-3) var(--app-space-4);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--app-radius-lg);
  font-size: var(--app-font-label);
}

.import-ok b { color: var(--el-color-success); }
.import-fail b { color: var(--el-color-danger); }

.import-alert {
  margin-top: var(--app-space-3);
}

.import-errors {
  margin-top: var(--app-space-3);
}

.import-errors-title {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--app-space-2);
  margin-bottom: var(--app-space-2);
  color: var(--el-text-color-secondary);
  font-size: var(--app-font-caption);
}

.import-errors ul {
  max-height: 200px;
  margin: 0;
  padding: 0;
  overflow-y: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--app-radius-lg);
  list-style: none;
  font-size: var(--app-font-label);
}

.import-errors li {
  display: flex;
  gap: var(--app-space-3);
  padding: var(--app-space-2) var(--app-space-4);
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.import-errors li:last-child {
  border-bottom: 0;
}

.import-row {
  flex: none;
  min-width: 68px;
  color: var(--el-color-danger);
  font-variant-numeric: tabular-nums;
}

@media (max-width: 768px) {
  .stats-label,
  .stats-item {
    flex: 1 1 50%;
    border-bottom: 1px solid rgba(8, 125, 128, 0.14);
  }

  .stats-item:nth-last-child(-n + 2) { border-bottom: 0; }
}
</style>
