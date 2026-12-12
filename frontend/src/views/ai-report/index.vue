<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { MagicStick, Position, Refresh } from '@element-plus/icons-vue'
import { aiChat, generateAiReport, listAiReports } from '@/api/aiReport'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useReservoirOptions } from '@/composables/useReservoirOptions'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'

const { canManage } = usePermission()

const { options: reservoirOptions, optionMap, load: loadOptions, nameOf } = useReservoirOptions()
const reservoirId = ref(null)

// 当前选中的水库名，作为问询行的上下文（不臆造）
const reservoirName = ref('')

function syncReservoirName() {
  reservoirName.value = reservoirId.value ? nameOf(reservoirId.value) : ''
}

// 报告元数据里的水库名仅在能从 reservoirId 解析出来时展示，
// 否则留空以 '—' 表示，绝不把数字 id 当作水库名称（DESIGN §11）
function reportReservoirName(row) {
  if (!row?.reservoirId) return ''
  return optionMap.value[row.reservoirId]?.reservoirName || ''
}

// ---- 报告列表 ----
// 报告与问答都按水库维度，未选水库时不发请求
const {
  loading,
  error,
  records,
  total,
  pagination,
  isFiltered,
  load,
  handlePageChange,
  handleSizeChange,
} = usePagedList((params) => listAiReports({ ...params, reservoirId: reservoirId.value }), {})

// ---- 生成报告（未配置 AI Key 时后端自动降级为本地基础报告）----
const reportTypeOptions = ['日报', '周报', '月报']
const reportType = ref('日报')
const generating = ref(false)

async function handleGenerate() {
  generating.value = true
  try {
    const report = await generateAiReport({ reservoirId: reservoirId.value, reportType: reportType.value })
    ElMessage.success('报告生成成功')
    openViewer(report)
    await load()
  } finally {
    generating.value = false
  }
}

// ---- 报告查看（以专业文档单页呈现，而非聊天窗口）----
const viewerVisible = ref(false)
const currentReport = ref(null)

function openViewer(row) {
  currentReport.value = row
  viewerVisible.value = true
}

// ---- 智能问答（function calling：模型查了哪些数据会一并展示，避免看起来像凭空生成）----
const question = ref('')
const asking = ref(false)
const answer = reactive({ question: '', content: '', calledFunctions: [], degradedReason: '' })

// 函数名 → 中文，用于"依据"一栏；未登记的名字原样显示，保证不漏
const FUNCTION_LABELS = {
  get_reservoir_overview: '运行概况',
  get_recent_monitor_data: '监测数据',
  get_trend_hint: '水位趋势',
  get_active_warnings: '未处理预警',
  get_open_hazards: '未闭环隐患',
}

async function handleAsk() {
  if (!question.value.trim()) {
    ElMessage.warning('请输入问题')
    return
  }
  asking.value = true
  try {
    const data = await aiChat({ reservoirId: reservoirId.value, question: question.value.trim() })
    answer.question = question.value.trim()
    answer.content = data?.answer || ''
    answer.calledFunctions = data?.calledFunctions || []
    answer.degradedReason = data?.degradedReason || ''
  } finally {
    asking.value = false
  }
}

// Enter 提交；保留多行输入时 Shift+Enter 换行（键盘用户无需额外说明即可使用）
function onAskKeydown(event) {
  if (event.key !== 'Enter' || event.shiftKey) return
  event.preventDefault()
  handleAsk()
}

onMounted(async () => {
  await loadOptions()
  reservoirId.value = reservoirOptions.value[0]?.id ?? null
  syncReservoirName()
  // 首屏无论是否选中水库都加载一次，避免没水库时列表一直空着不请求
  await load()
})
</script>

<template>
  <div class="page">
    <el-card shadow="never">
      <div class="page-toolbar">
        <el-form class="page-filters" inline @submit.prevent="load">
          <el-form-item label="水库">
            <el-select
              v-model="reservoirId"
              placeholder="请选择水库"
              filterable
              class="filter-select"
              @change="() => { syncReservoirName(); load() }"
            >
              <el-option
                v-for="item in reservoirOptions"
                :key="item.id"
                :label="item.reservoirName"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item v-if="canManage" label="报告周期">
            <el-radio-group v-model="reportType">
              <el-radio-button v-for="item in reportTypeOptions" :key="item" :value="item">{{ item }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
        </el-form>
        <div class="page-actions">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button
            v-if="canManage"
            class="gen-button"
            type="primary"
            :icon="MagicStick"
            :loading="generating"
            :disabled="!reservoirId"
            @click="handleGenerate"
          >
            生成运行报告
          </el-button>
        </div>
      </div>

      <el-table :data="records" v-loading="loading">
        <el-table-column prop="reportTitle" label="报告标题" min-width="200" show-overflow-tooltip />
        <el-table-column label="类型" width="90">
          <template #default="{ row }">
            <el-tag effect="plain">{{ row.reportType }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="生成人 ID" width="100" class-name="cell-numeric">
          <template #default="{ row }">{{ row.generatedBy }}</template>
        </el-table-column>
        <el-table-column label="生成时间" min-width="160" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openViewer(row)">查看</el-button>
          </template>
        </el-table-column>

        <template #empty>
          <TableState
            :loading="loading"
            :error="error"
            :is-filtered="isFiltered"
            :can-create="canManage && Boolean(reservoirId)"
            :empty-text="reservoirId ? '该水库还没有运行报告' : '请先选择水库'"
            create-text="生成运行报告"
            @retry="load"
            @create="handleGenerate"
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

    <!-- 问询分析：派发控制台式输入 + 结果面板（非聊天气泡） -->
    <el-card shadow="never">
      <template #header>
        <span class="panel-kicker">BRIEFING QUERY</span>
        <span class="panel-title">问询分析</span>
      </template>

      <div class="ask-row">
        <span class="ask-context">
          <template v-if="reservoirName">分析对象：<b>{{ reservoirName }}</b></template>
          <template v-else>请先选择水库</template>
        </span>
        <el-input
          v-model="question"
          type="textarea"
          :rows="2"
          maxlength="200"
          show-word-limit
          aria-label="问询内容"
          placeholder="围绕所选水库提问，如：当前水位情况如何？近期需要重点关注什么？"
          class="ask-input"
          @keydown="onAskKeydown"
        />
        <el-button
          type="primary"
          :icon="Position"
          :loading="asking"
          :disabled="!reservoirId"
          @click="handleAsk"
        >
          提问
        </el-button>
      </div>

      <el-alert v-if="!reservoirId" type="info" :closable="false" title="请先选择水库后再提问" class="ask-hint" />

      <!-- 结果面板：3px 江水青左轨 + 明确分析标题 + 所提问题 + 预格式正文 -->
      <section v-else-if="answer.content || asking" class="answer-box" aria-live="polite">
        <h4 class="answer-heading">分析结论</h4>
        <p v-if="answer.question" class="answer-question">问：{{ answer.question }}</p>
        <div v-if="asking" class="answer-skeleton" role="status" aria-label="正在生成回答">
          <span class="skeleton-bar" /><span class="skeleton-bar" /><span class="skeleton-bar" />
        </div>
        <template v-else>
          <!-- 降级/被拦截时说明原因，避免用户以为这就是系统的正式结论 -->
          <el-alert
            v-if="answer.degradedReason"
            type="warning"
            :closable="false"
            :title="answer.degradedReason"
            class="answer-degraded"
          />
          <div class="answer-content">{{ answer.content }}</div>
          <p v-if="answer.calledFunctions.length" class="answer-sources">
            数据来源：{{ answer.calledFunctions.map((f) => FUNCTION_LABELS[f] || f).join('、') }}
          </p>
        </template>
      </section>

      <el-empty v-else description="还没有提问，试试问一个关于当前水库运行情况的问题" :image-size="60" />
    </el-card>

    <!-- 研判书单页：专业文档呈现，控件/上下文/状态/输出相互分离 -->
    <el-dialog
      v-model="viewerVisible"
      class="ai-sheet-dialog"
      width="760px"
      top="6vh"
      align-center
      title="流域水情智能研判书"
    >
      <template #header>
        <div class="sheet-head">
          <h3 class="sheet-title">{{ currentReport?.reportTitle }}</h3>
          <p class="sheet-sub">AI 辅助决策支持系统 · 智能生成</p>
        </div>
      </template>

      <dl class="sheet-meta">
        <div class="sheet-meta-item">
          <dt>水库</dt>
          <dd>{{ reportReservoirName(currentReport) || '—' }}</dd>
        </div>
        <div class="sheet-meta-item">
          <dt>报告周期</dt>
          <dd>{{ currentReport?.reportType || '—' }}</dd>
        </div>
        <div class="sheet-meta-item">
          <dt>生成人 ID</dt>
          <dd class="cell-numeric">{{ currentReport?.generatedBy ?? '—' }}</dd>
        </div>
        <div class="sheet-meta-item">
          <dt>生成时间</dt>
          <dd class="cell-numeric">{{ formatTime(currentReport?.createTime) || '—' }}</dd>
        </div>
      </dl>

      <article class="sheet-body">{{ currentReport?.reportContent }}</article>
    </el-dialog>
  </div>
</template>

<style scoped>
.panel-kicker {
  margin-right: var(--app-space-2);
  font-size: var(--app-font-micro);
  font-weight: 700;
  letter-spacing: 1.2px;
  text-transform: uppercase;
  color: var(--app-blue-700);
}

.panel-title {
  font-size: var(--app-font-title);
  font-weight: 600;
}

/* ---- 生成中：有界内的克制水文微光，保留 loading 文案 ---- */
.gen-button.is-loading::before {
  content: '';
  position: absolute;
  inset: 0;
  z-index: 0;
  background: linear-gradient(100deg, transparent 32%, rgba(255, 255, 255, 0.3) 50%, transparent 68%);
  background-size: 220% 100%;
  background-repeat: no-repeat;
  animation: gen-shimmer 1.6s linear infinite;
  pointer-events: none;
}

@keyframes gen-shimmer {
  from {
    background-position: 150% 0;
  }
  to {
    background-position: -60% 0;
  }
}

/* ---- 问询行 ---- */
.ask-row {
  display: flex;
  gap: var(--app-space-3);
  align-items: flex-start;
}

.ask-context {
  flex: 0 0 auto;
  max-width: 160px;
  padding-top: 8px;
  font-size: var(--app-font-label);
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.ask-context b {
  color: var(--el-text-color-primary);
  font-weight: 600;
}

.ask-input {
  flex: 1;
  min-width: 0;
}

.ask-hint {
  margin-top: var(--app-space-3);
}

/* ---- 结果面板：结果面板而非聊天气泡 ---- */
.answer-box {
  margin-top: var(--app-space-4);
  padding: var(--app-space-3) var(--app-space-4);
  border-left: 3px solid var(--app-blue-600);
  border-radius: 0 var(--app-radius-md) var(--app-radius-md) 0;
  background: var(--el-fill-color-extra-light);
  min-height: 112px;
}

.answer-heading {
  margin: 0 0 var(--app-space-2);
  font-size: var(--app-font-title);
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.answer-question {
  margin: 0 0 var(--app-space-3);
  font-size: var(--app-font-label);
  color: var(--el-text-color-secondary);
}

/* 降级提示紧贴正文上方，让"这不是正式结论"先于内容被看到 */
.answer-degraded {
  margin-bottom: var(--app-space-3);
}

/* 数据来源：弱于正文的补充信息，说明答案查了哪些数据 */
.answer-sources {
  margin: var(--app-space-3) 0 0;
  padding-top: var(--app-space-2);
  border-top: 1px solid var(--el-border-color-lighter);
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.answer-content {
  white-space: pre-wrap;
  line-height: 1.8;
  color: var(--el-text-color-primary);
}

/* 待答：预留高度避免跳动，用共享骨架条而非文字占位 */
.answer-skeleton {
  display: grid;
  gap: var(--app-space-2);
}

.answer-skeleton .skeleton-bar:nth-child(1) { width: 92%; }
.answer-skeleton .skeleton-bar:nth-child(2) { width: 78%; }
.answer-skeleton .skeleton-bar:nth-child(3) { width: 60%; }

/* ---- 研判书 ---- */
.sheet-head {
  display: grid;
  gap: 2px;
}

.sheet-title {
  margin: 0;
  font-size: 20px;
  font-weight: 650;
  line-height: 1.35;
  color: var(--app-blue-800);
}

.sheet-sub {
  margin: 0;
  font-size: var(--app-font-micro);
  font-weight: 700;
  letter-spacing: 1.2px;
  text-transform: uppercase;
  color: var(--el-text-color-secondary);
}

.sheet-meta {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: var(--app-space-3) var(--app-space-4);
  margin: 0 0 var(--app-space-5);
  padding: var(--app-space-3) var(--app-space-4);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--app-radius-md);
  background: var(--el-fill-color-extra-light);
}

.sheet-meta-item {
  display: grid;
  gap: 2px;
  min-width: 0;
}

.sheet-meta-item dt {
  font-size: var(--app-font-caption);
  color: var(--el-text-color-secondary);
}

.sheet-meta-item dd {
  margin: 0;
  font-size: var(--app-font-body);
  color: var(--el-text-color-primary);
  overflow-wrap: anywhere;
}

/* 正文：可读行宽 + 1.8 行高 + 克制的水蓝分节锚点，按纯文本渲染不改写内容 */
.sheet-body {
  max-width: 66ch;
  padding-left: var(--app-space-4);
  border-left: 3px solid rgba(8, 125, 128, 0.32);
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.8;
  font-size: var(--app-font-body);
  color: var(--el-text-color-primary);
}

@media (prefers-reduced-motion: reduce) {
  .gen-button.is-loading::before {
    animation: none;
  }
}

@media (max-width: 768px) {
  .ask-row {
    flex-direction: column;
  }

  .ask-context {
    max-width: none;
    padding-top: 0;
  }

  .ask-input {
    width: 100%;
  }

  .sheet-meta {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>

<!-- 研判书弹窗由自身承担滚动，避免正文出现嵌套独立滚动条 -->
<style>
.ai-sheet-dialog .el-dialog__body {
  max-height: 70vh;
  overflow-y: auto;
}
</style>
