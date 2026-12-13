<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Document, Position, Refresh } from '@element-plus/icons-vue'
import { aiChat, generateAiReport, listAiReports } from '@/api/aiReport'
import { usePagedList } from '@/composables/usePagedList'
import { usePermission } from '@/composables/usePermission'
import { useWorkspaceStore } from '@/stores/workspace'
import { AI_FUNCTION_LABELS } from '@/constants/dict'
import { formatTime } from '@/utils/format'
import TableState from '@/components/TableState.vue'
import ObjectInspector from '@/components/ObjectInspector.vue'

const workspace = useWorkspaceStore()
const { canManage } = usePermission()

// AI 报告与问答按单库维度，若全局为“全部水库”，默认绑定列表第一座水库但允许在顶部或本页切换
const activeReservoirId = computed({
  get: () => workspace.reservoirId ?? workspace.reservoirs[0]?.id ?? null,
  set: (val) => workspace.setReservoirId(val),
})

const activeReservoirName = computed(() =>
  activeReservoirId.value ? workspace.nameOf(activeReservoirId.value) : '',
)

function reportReservoirName(row) {
  if (!row?.reservoirId) return '—'
  return workspace.reservoirMap[row.reservoirId]?.reservoirName || '—'
}

// ---- 运行简报列表 ----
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
} = usePagedList(
  (params) => listAiReports({ ...params, reservoirId: activeReservoirId.value || undefined }),
  {},
)

const reportTypeOptions = ['日报', '周报', '月报']
const reportType = ref('日报')
const generating = ref(false)

async function handleGenerate() {
  if (!activeReservoirId.value) {
    ElMessage.warning('请先选择水库')
    return
  }
  generating.value = true
  try {
    const report = await generateAiReport({
      reservoirId: activeReservoirId.value,
      reportType: reportType.value,
    })
    ElMessage.success('运行简报已生成')
    openBriefing(report)
    await load()
  } finally {
    generating.value = false
  }
}

// ---- 正式技术简报阅读器（ObjectInspector，绝不使用 v-html）----
const readerOpen = ref(false)
const currentReport = ref(null)

function openBriefing(row) {
  currentReport.value = row
  readerOpen.value = true
}

// ---- 事实溯源问答（Function Calling，展示 7 个只读工具中文名 + 降级提示）----
const question = ref('')
const asking = ref(false)
const answer = reactive({
  question: '',
  content: '',
  calledFunctions: [],
  degradedReason: '',
})

const exampleQuestions = [
  '当前水位距离警戒水位还有多少安全裕度？',
  '近期有哪些未闭环隐患或异常巡检需要重点关注？',
  '目前库区设备整体运行状态如何？',
]

async function handleAsk() {
  if (!activeReservoirId.value) {
    ElMessage.warning('请先选择水库')
    return
  }
  if (!question.value.trim()) {
    ElMessage.warning('请输入要问询的内容')
    return
  }
  asking.value = true
  try {
    const q = question.value.trim()
    const data = await aiChat({ reservoirId: activeReservoirId.value, question: q })
    answer.question = q
    answer.content = data?.answer || ''
    answer.calledFunctions = Array.isArray(data?.calledFunctions) ? data.calledFunctions : []
    answer.degradedReason = data?.degradedReason || ''
  } finally {
    asking.value = false
  }
}

function onAskKeydown(event) {
  if (event.key !== 'Enter' || event.shiftKey) return
  event.preventDefault()
  handleAsk()
}

watch(activeReservoirId, () => {
  readerOpen.value = false
  pagination.current = 1
  load()
})

onMounted(async () => {
  await workspace.ensureReservoirs()
  await load()
})
</script>

<template>
  <div class="journal-workspace">
    <div class="journal-main">
      <!-- 上区：运行简报生成与归档台账（标题已由顶栏承载） -->
      <section class="surface-panel">
        <div class="panel-bar">
          <div class="panel-bar-left">
            <h2 class="section-heading">运行简报</h2>
            <el-select
              v-model="activeReservoirId"
              filterable
              size="small"
              placeholder="选择水库"
              style="width: 172px"
            >
              <el-option
                v-for="r in workspace.reservoirs"
                :key="r.id"
                :label="r.reservoirName"
                :value="r.id"
              />
            </el-select>
          </div>
          <div class="panel-bar-right">
            <template v-if="canManage">
              <el-radio-group v-model="reportType" size="small">
                <el-radio-button v-for="t in reportTypeOptions" :key="t" :value="t">{{ t }}</el-radio-button>
              </el-radio-group>
              <el-button
                type="primary"
                size="small"
                :icon="Document"
                :loading="generating"
                :disabled="!activeReservoirId"
                @click="handleGenerate"
              >
                生成{{ reportType }}
              </el-button>
            </template>
            <el-button size="small" :icon="Refresh" @click="load">刷新</el-button>
          </div>
        </div>

        <div class="table-container">
          <el-table :data="records" v-loading="loading" highlight-current-row @row-click="openBriefing">
            <el-table-column prop="reportTitle" label="简报标题" min-width="240" show-overflow-tooltip />
            <el-table-column label="周期" width="84">
              <template #default="{ row }">
                <el-tag size="small" effect="plain" disable-transitions>{{ row.reportType }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="生成人" width="94" class-name="cell-numeric">
              <template #default="{ row }">#{{ row.generatedBy }}</template>
            </el-table-column>
            <el-table-column label="生成时间" min-width="160" class-name="cell-numeric">
              <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="90" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click.stop="openBriefing(row)">阅读</el-button>
              </template>
            </el-table-column>

            <template #empty>
              <TableState
                :loading="loading"
                :error="error"
                :is-filtered="isFiltered"
                :can-create="canManage && Boolean(activeReservoirId)"
                :empty-text="activeReservoirId ? '该水库暂无运行简报' : '请先选择水库'"
                create-text="生成运行简报"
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
        </div>
      </section>

      <!-- 下区：事实溯源问询控制台 -->
      <section class="surface-panel">
        <div class="panel-bar">
          <div class="panel-bar-left">
            <h2 class="section-heading">数据问询</h2>
          </div>
          <span class="disclaimer-pill">AI 辅助分析仅供参考</span>
        </div>

        <div class="qa-body">
          <div class="qa-examples">
            <span class="qa-examples-label">参考问询：</span>
            <button
              v-for="ex in exampleQuestions"
              :key="ex"
              type="button"
              class="qa-chip"
              @click="question = ex"
            >
              {{ ex }}
            </button>
          </div>

          <div class="qa-input-row">
            <el-input
              v-model="question"
              type="textarea"
              :rows="2"
              maxlength="200"
              show-word-limit
              aria-label="问询内容"
              placeholder="输入关于当前水库运行状态的问题（Enter 提交，Shift+Enter 换行）"
              @keydown="onAskKeydown"
            />
            <el-button
              type="primary"
              :icon="Position"
              :loading="asking"
              :disabled="!activeReservoirId"
              class="qa-submit"
              @click="handleAsk"
            >
              提交问询
            </el-button>
          </div>

          <div v-if="asking" class="qa-result" role="status" aria-live="polite">
            <el-skeleton :rows="3" animated />
          </div>

          <article v-else-if="answer.content" class="qa-result" aria-live="polite">
            <div class="qa-result-head">
              <strong>问：{{ answer.question }}</strong>
              <span class="qa-result-scope">{{ activeReservoirName }}</span>
            </div>

            <el-alert
              v-if="answer.degradedReason"
              type="warning"
              :closable="false"
              show-icon
              :title="`降级说明：${answer.degradedReason}`"
              class="qa-degraded"
            />

            <!-- 严格纯文本渲染，禁止 v-html -->
            <div class="qa-answer-text">{{ answer.content }}</div>

            <footer class="qa-result-foot">
              <div v-if="answer.calledFunctions.length" class="qa-sources">
                <span class="qa-sources-label">调用数据接口：</span>
                <span
                  v-for="fn in answer.calledFunctions"
                  :key="fn"
                  class="atlas-pill atlas-pill--teal"
                >
                  {{ AI_FUNCTION_LABELS[fn] || fn }}
                </span>
              </div>
              <span class="qa-disclaimer">以上结论基于上述系统只读查询生成，仅供值守参考。</span>
            </footer>
          </article>
        </div>
      </section>
    </div>

    <!-- 右侧正式技术简报阅读器 -->
    <ObjectInspector
      v-model="readerOpen"
      :title="currentReport?.reportTitle || '运行简报阅读'"
      :subtitle="currentReport ? `${reportReservoirName(currentReport)} · ${formatTime(currentReport.createTime)}` : ''"
      :badge="currentReport?.reportType || ''"
      badge-tone="teal"
      width="540px"
    >
      <template v-if="currentReport">
        <div class="wo-section">
          <div class="wo-meta-grid">
            <div class="wo-meta-item">
              <label>所属水库</label>
              <span>{{ reportReservoirName(currentReport) }}</span>
            </div>
            <div class="wo-meta-item">
              <label>简报周期</label>
              <span>{{ currentReport.reportType || '—' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>生成人</label>
              <span class="cell-numeric">#{{ currentReport.generatedBy ?? '—' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>生成时间</label>
              <span class="cell-numeric">{{ formatTime(currentReport.createTime) || '—' }}</span>
            </div>
          </div>
        </div>

        <article class="briefing-article">{{ currentReport.reportContent }}</article>

        <p class="briefing-disclaimer">
          免责声明：本运行简报由 AI 辅助结合系统真实业务快照生成，仅供防汛值守与运行管理参考，不替代现场工程专业判断。
        </p>
      </template>

      <template #footer>
        <el-button type="primary" @click="readerOpen = false">关闭阅读</el-button>
      </template>
    </ObjectInspector>
  </div>
</template>

<style scoped>
.journal-workspace {
  display: flex;
  align-items: stretch;
  min-height: calc(100vh - var(--atlas-topbar-height) - 40px);
}

.journal-main {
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
  flex-wrap: wrap;
  gap: var(--app-space-2);
}

.surface-panel {
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.panel-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-3);
  padding: 10px var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.panel-bar-left,
.panel-bar-right {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-2);
}

.section-heading {
  margin: 0;
  font-size: var(--app-font-body);
  font-weight: 600;
  color: var(--atlas-ink);
}

.scope-tag {
  padding: 2px 8px;
  border-radius: var(--app-radius-sm);
  background: var(--water-mist);
  color: var(--basin-green);
  font-size: var(--app-font-caption);
  font-weight: 500;
}

.scope-hint {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.disclaimer-pill {
  font-size: 11px;
  color: var(--atlas-ink-muted);
}

.table-container {
  padding: 0 var(--app-space-4) var(--app-space-4);
}

.table-container :deep(.el-table__row) {
  cursor: pointer;
}

.qa-body {
  padding: var(--app-space-4);
  display: flex;
  flex-direction: column;
  gap: var(--app-space-3);
}

.qa-examples {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.qa-examples-label {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.qa-chip {
  padding: 4px 10px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-pill);
  background: var(--paper-subtle);
  color: var(--atlas-ink);
  font-size: 11.5px;
  cursor: pointer;
}

.qa-chip:hover {
  border-color: var(--basin-green);
  background: var(--water-mist);
}

.qa-input-row {
  display: flex;
  align-items: flex-start;
  gap: var(--app-space-3);
}

.qa-submit {
  flex: none;
  height: 52px;
}

.qa-result {
  padding: var(--app-space-4);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-md);
  background: var(--paper-subtle);
  display: flex;
  flex-direction: column;
  gap: var(--app-space-3);
}

.qa-result-head {
  display: flex;
  justify-content: space-between;
  gap: var(--app-space-2);
  font-size: var(--app-font-label);
  color: var(--atlas-ink);
  padding-bottom: var(--app-space-2);
  border-bottom: 1px solid var(--contour-line-light);
}

.qa-result-scope {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  white-space: nowrap;
}

.qa-answer-text {
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.75;
  font-size: var(--app-font-body);
  color: var(--atlas-ink);
  max-width: 72ch;
}

.qa-result-foot {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding-top: var(--app-space-2);
  border-top: 1px solid var(--contour-line-light);
}

.qa-sources {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.qa-sources-label,
.qa-disclaimer {
  font-size: 11.5px;
  color: var(--atlas-ink-muted);
}

.briefing-article {
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.82;
  font-size: var(--app-font-body);
  color: var(--atlas-ink);
  max-width: 66ch;
  padding: var(--app-space-3) 0;
}

.briefing-disclaimer {
  margin: var(--app-space-3) 0 0;
  padding-top: var(--app-space-3);
  border-top: 1px solid var(--contour-line-light);
  font-size: 11.5px;
  color: var(--atlas-ink-muted);
  line-height: 1.5;
}

@media (max-width: 768px) {
  .qa-input-row {
    flex-direction: column;
  }

  .qa-submit {
    width: 100%;
    height: auto;
  }
}
</style>
