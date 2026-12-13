<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Key, Lock, Plus, Refresh, Search, User } from '@element-plus/icons-vue'
import {
  createUser,
  deleteUser,
  listRoles,
  listUsers,
  resetPassword,
  updateUser,
} from '@/api/user'
import { USER_STATUS_TAG, USER_STATUS_TEXT } from '@/constants/dict'
import { formatTime } from '@/utils/format'
import { useUserStore } from '@/stores/user'
import TableState from '@/components/TableState.vue'
import ObjectInspector from '@/components/ObjectInspector.vue'

const userStore = useUserStore()

const activeTab = ref('users') // 'users' | 'matrix'

const loading = ref(false)
const error = ref(null)
const users = ref([])
const roles = ref([])
const keyword = ref('')

const filteredUsers = computed(() => {
  const key = keyword.value.trim().toLowerCase()
  if (!key) return users.value
  return users.value.filter(
    (row) =>
      row.username.toLowerCase().includes(key) ||
      (row.realName || '').toLowerCase().includes(key) ||
      (row.roleName || '').toLowerCase().includes(key),
  )
})

const isFiltered = computed(() => keyword.value.trim() !== '')

// 各角色当前实际在册与启用人数（从真实 users 列表统计）
const roleSummaries = computed(() =>
  roles.value.map((role) => {
    const members = users.value.filter((u) => u.roleId === role.id)
    const enabledCount = members.filter((u) => u.status === 1).length
    return {
      ...role,
      totalCount: members.length,
      enabledCount,
    }
  }),
)

// 与后端 @RequireRoles 及服务层行级隔离规则逐项一致的只读权限矩阵
const PERMISSION_MATRIX = [
  {
    module: '水库图志与工作台 (/dashboard)',
    admin: '全部水库图志 + 管理员待办 + 全局运行统计',
    manager: '全部水库图志 + 管理员待办 + 全局运行统计',
    inspector: '全部水库图志 + 个人待办（不调用统计汇总接口）',
  },
  {
    module: '水库工程档案 (/reservoir)',
    admin: '查看 / 新增 / 编辑（含保证水位） / 删除',
    manager: '查看 / 新增 / 编辑（含保证水位） / 删除',
    inspector: '仅只读查看水库基础参数与阈值',
  },
  {
    module: '水情监测与趋势 (/monitor)',
    admin: '查看曲线与台账 / 录入 / 编辑 / 作废 / 删除 / CSV 导入导出',
    manager: '查看曲线与台账 / 录入 / 编辑 / 作废 / 删除 / CSV 导入导出',
    inspector: '查看实测数据、趋势提示与导出 CSV（不可写操作）',
  },
  {
    module: '防汛预警处置 (/warning)',
    admin: '查看 / 三方式处置（处理·无需处理·转隐患） / 逻辑作废',
    manager: '查看 / 三方式处置（处理·无需处理·转隐患） / 逻辑作废',
    inspector: '仅只读查看预警队列与工单详情',
  },
  {
    module: '隐患排查闭环 (/hazard)',
    admin: '全量查看 / 上报 / 分派责任人 / 提交 / 复核关闭或退回 / 作废',
    manager: '全量查看 / 上报 / 分派责任人 / 提交 / 复核关闭或退回 / 作废',
    inspector: '仅看本人上报或被指派隐患 / 上报 / 提交本人名下整改结果',
  },
  {
    module: '设备设施与维修 (/equipment)',
    admin: '设备与维修记录全量增删改查',
    manager: '设备与维修记录全量增删改查',
    inspector: '仅只读查看设备护照与维修历史',
  },
  {
    module: '日常巡检日志 (/inspection)',
    admin: '全量查看 / 登记 / 编辑 / 异常转隐患 / 作废 / 删除',
    manager: '全量查看 / 登记 / 编辑 / 异常转隐患 / 作废 / 删除',
    inspector: '仅看与改本人巡检 / 登记 / 本人异常巡检一键转隐患',
  },
  {
    module: 'AI 研判简报与问答 (/ai-report)',
    admin: '查看与生成日/周/月报 / 全库数据溯源问答',
    manager: '查看与生成日/周/月报 / 全库数据溯源问答',
    inspector: '查看历史简报 / 数据溯源问答（隐患工具自动限定本人范围）',
  },
  {
    module: '操作审计日志 (/logs)',
    admin: '全量查询与按人员/对象追溯',
    manager: '全量查询与按人员/对象追溯',
    inspector: '无访问权限（后端 403，前端隐藏并重定向）',
  },
  {
    module: '员工账号与角色 (/user)',
    admin: '新增 / 编辑 / 切换角色 / 停用下线 / 重置密码 / 删除',
    manager: '无管理权限（仅可读取启用员工精简选项用于分派）',
    inspector: '无访问权限（后端 403，前端隐藏并重定向）',
  },
]

// ---- 右侧用户详情 Inspector ----
const inspectorOpen = ref(false)
const currentUser = ref(null)

function openInspector(row) {
  currentUser.value = row
  inspectorOpen.value = true
}

async function load() {
  loading.value = true
  error.value = null
  try {
    const [userList, roleList] = await Promise.all([listUsers(), listRoles()])
    users.value = userList || []
    roles.value = roleList || []
    if (currentUser.value) {
      currentUser.value = users.value.find((u) => u.id === currentUser.value.id) || null
    }
  } catch (err) {
    error.value = err
    users.value = []
    roles.value = []
  } finally {
    loading.value = false
  }
}

function clearKeyword() {
  keyword.value = ''
}

// ---- 新增 / 编辑用户 ----
const dialogVisible = ref(false)
const isEdit = ref(false)
const saving = ref(false)
const formRef = ref()
const form = reactive({
  id: null,
  username: '',
  realName: '',
  phone: '',
  roleId: null,
  password: '',
  status: 1,
})

const rules = {
  username: [
    { required: true, message: '请输入登录账号', trigger: 'blur' },
    { max: 50, message: '长度不超过 50 个字符', trigger: 'blur' },
  ],
  realName: [
    { required: true, message: '请输入姓名', trigger: 'blur' },
    { max: 50, message: '长度不超过 50 个字符', trigger: 'blur' },
  ],
  phone: [{ max: 20, message: '长度不超过 20 个字符', trigger: 'blur' }],
  roleId: [{ required: true, message: '请选择角色', trigger: 'change' }],
  password: [{ min: 6, max: 64, message: '长度需为 6-64 个字符', trigger: 'blur' }],
}

function openCreate() {
  isEdit.value = false
  Object.assign(form, {
    id: null,
    username: '',
    realName: '',
    phone: '',
    roleId: null,
    password: '',
    status: 1,
  })
  dialogVisible.value = true
}

function openEdit(row) {
  isEdit.value = true
  Object.assign(form, {
    id: row.id,
    username: row.username,
    realName: row.realName,
    phone: row.phone || '',
    roleId: row.roleId,
    password: '',
    status: row.status,
  })
  dialogVisible.value = true
}

async function handleSave() {
  await formRef.value.validate()
  saving.value = true
  try {
    if (isEdit.value) {
      await updateUser(form.id, {
        realName: form.realName,
        phone: form.phone || null,
        roleId: form.roleId,
        status: form.status,
      })
      ElMessage.success('员工信息已更新（变更角色或停用将立即撤销旧会话）')
    } else {
      await createUser({
        username: form.username,
        realName: form.realName,
        phone: form.phone || null,
        roleId: form.roleId,
        password: form.password || null,
      })
      ElMessage.success('员工账号已创建')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

// ---- 重置密码 ----
const pwdVisible = ref(false)
const pwdSaving = ref(false)
const pwdFormRef = ref()
const pwdForm = reactive({ id: null, username: '', newPassword: '' })
const pwdRules = {
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 64, message: '长度需为 6-64 个字符', trigger: 'blur' },
  ],
}

function openResetPassword(row) {
  Object.assign(pwdForm, { id: row.id, username: row.username, newPassword: '' })
  pwdVisible.value = true
}

async function handleResetPassword() {
  await pwdFormRef.value.validate()
  pwdSaving.value = true
  try {
    await resetPassword(pwdForm.id, pwdForm.newPassword)
    ElMessage.success(`已重置「${pwdForm.username}」的密码，原有会话已失效`)
    pwdVisible.value = false
  } finally {
    pwdSaving.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除员工账号「${row.realName || row.username}」？存在关联巡检、隐患、预警或报告数据时将拒绝删除。`,
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteUser(row.id)
  ElMessage.success('账号已删除')
  if (currentUser.value?.id === row.id) inspectorOpen.value = false
  await load()
}

onMounted(load)
</script>

<template>
  <div class="admin-workspace">
    <div class="admin-main">
      <!-- 紧凑工具行（主标题已由顶栏承载） -->
      <div class="user-toolbar-top">
        <el-radio-group v-model="activeTab" aria-label="治理视图切换">
          <el-radio-button value="users">
            <el-icon><User /></el-icon>
            <span>员工账号</span>
          </el-radio-button>
          <el-radio-button value="matrix">
            <el-icon><Lock /></el-icon>
            <span>角色与权限</span>
          </el-radio-button>
        </el-radio-group>
        <div class="workspace-actions">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button type="primary" :icon="Plus" @click="openCreate">新增员工</el-button>
        </div>
      </div>

      <!-- 视图 1：员工账号管理 -->
      <section v-if="activeTab === 'users'" class="surface-panel">
        <div class="filter-bar">
          <el-input
            v-model="keyword"
            placeholder="按账号、姓名或角色搜索"
            clearable
            :prefix-icon="Search"
            style="width: 240px"
          />
          <span class="user-count cell-numeric">共 {{ filteredUsers.length }} 位员工</span>
        </div>

        <div class="table-container">
          <el-table :data="filteredUsers" v-loading="loading" highlight-current-row @row-click="openInspector">
            <el-table-column prop="username" label="登录账号" min-width="124" />
            <el-table-column prop="realName" label="姓名" min-width="104" />
            <el-table-column label="联系电话" min-width="126" class-name="cell-numeric">
              <template #default="{ row }">{{ row.phone || '—' }}</template>
            </el-table-column>
            <el-table-column label="岗位角色" min-width="116">
              <template #default="{ row }">
                <el-tag size="small">{{ row.roleName }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag size="small" :type="USER_STATUS_TAG[row.status] || 'info'">
                  {{ USER_STATUS_TEXT[row.status] || row.status }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="创建时间" min-width="156" class-name="cell-numeric">
              <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="210" fixed="right">
              <template #default="{ row }">
                <el-button link type="primary" @click.stop="openEdit(row)">编辑</el-button>
                <el-button link type="primary" @click.stop="openResetPassword(row)">重置密码</el-button>
                <el-button
                  v-if="row.id !== userStore.userInfo?.id"
                  link
                  type="danger"
                  @click.stop="handleDelete(row)"
                >
                  删除
                </el-button>
              </template>
            </el-table-column>

            <template #empty>
              <TableState
                :loading="loading"
                :error="error"
                :is-filtered="isFiltered"
                empty-text="还没有员工账号"
                create-text="新增员工"
                can-create
                @retry="load"
                @reset="clearKeyword"
                @create="openCreate"
              />
            </template>
          </el-table>
        </div>
      </section>

      <!-- 视图 2：三岗角色概览 + 模块权限与行级隔离矩阵 -->
      <template v-else>
        <section class="role-card-grid" aria-label="系统角色概览">
          <article v-for="role in roleSummaries" :key="role.id" class="role-card">
            <header class="role-card-head">
              <div>
                <h2 class="role-card-name">{{ role.roleName }}</h2>
                <span class="role-card-code cell-mono">{{ role.roleCode }}</span>
              </div>
              <span class="atlas-pill atlas-pill--teal cell-numeric">
                启用 {{ role.enabledCount }} / 共 {{ role.totalCount }} 人
              </span>
            </header>
            <p class="role-card-desc">{{ role.description || '水库运行管理标准岗位角色' }}</p>
          </article>
        </section>

        <section class="surface-panel">
          <div class="filter-bar">
            <div class="matrix-head-left">
              <strong class="matrix-title">三岗权限矩阵</strong>
            </div>
          </div>

          <div class="table-container">
            <el-table :data="PERMISSION_MATRIX">
              <el-table-column prop="module" label="业务模块" min-width="196" fixed="left" />
              <el-table-column prop="admin" label="系统管理员 (ADMIN)" min-width="230" />
              <el-table-column prop="manager" label="水库管理员 (MANAGER)" min-width="230" />
              <el-table-column prop="inspector" label="巡检人员 (INSPECTOR)" min-width="240" />
            </el-table>
          </div>
        </section>
      </template>
    </div>

    <!-- 右侧员工档案检查器 -->
    <ObjectInspector
      v-model="inspectorOpen"
      :title="currentUser ? `${currentUser.realName || currentUser.username}` : '员工档案'"
      :subtitle="currentUser ? `账号：${currentUser.username} · ID #${currentUser.id}` : ''"
      :badge="currentUser ? (USER_STATUS_TEXT[currentUser.status] || String(currentUser.status)) : ''"
      :badge-tone="currentUser?.status === 1 ? 'success' : 'neutral'"
    >
      <template v-if="currentUser">
        <div class="wo-section">
          <div class="wo-section-title">账号与岗位权限</div>
          <div class="wo-meta-grid">
            <div class="wo-meta-item">
              <label>登录账号</label>
              <span class="cell-numeric">{{ currentUser.username }}</span>
            </div>
            <div class="wo-meta-item">
              <label>姓名</label>
              <span>{{ currentUser.realName || '—' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>岗位角色</label>
              <span>{{ currentUser.roleName }}</span>
            </div>
            <div class="wo-meta-item">
              <label>联系电话</label>
              <span class="cell-numeric">{{ currentUser.phone || '未填写' }}</span>
            </div>
            <div class="wo-meta-item">
              <label>创建时间</label>
              <span class="cell-numeric">{{ formatTime(currentUser.createTime) }}</span>
            </div>
          </div>
        </div>
      </template>

      <template #footer>
        <el-button @click="inspectorOpen = false">关闭</el-button>
        <el-button v-if="currentUser" :icon="Key" @click="openResetPassword(currentUser)">重置密码</el-button>
        <el-button v-if="currentUser" type="primary" @click="openEdit(currentUser)">编辑</el-button>
      </template>
    </ObjectInspector>

    <!-- 新增 / 编辑员工弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑员工账号' : '新增员工账号'"
      width="480px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="92px">
        <div class="form-group">
          <p class="form-group-title">员工信息</p>
          <el-form-item label="登录账号" prop="username">
            <el-input v-model="form.username" :disabled="isEdit" placeholder="登录时使用，创建后不可修改" />
          </el-form-item>
          <el-form-item label="姓名" prop="realName">
            <el-input v-model="form.realName" />
          </el-form-item>
          <el-form-item label="联系电话" prop="phone">
            <el-input v-model="form.phone" />
          </el-form-item>
        </div>

        <div class="form-group">
          <p class="form-group-title">岗位角色与状态</p>
          <el-form-item label="岗位角色" prop="roleId">
            <el-select v-model="form.roleId" placeholder="请选择岗位角色" style="width: 100%">
              <el-option v-for="role in roles" :key="role.id" :label="role.roleName" :value="role.id" />
            </el-select>
            <div v-if="isEdit" class="field-hint">变更角色后，该员工现有的登录凭证将立即失效</div>
          </el-form-item>
          <el-form-item v-if="!isEdit" label="初始密码" prop="password">
            <el-input v-model="form.password" type="password" show-password placeholder="留空则默认为 123456" />
          </el-form-item>
          <el-form-item v-if="isEdit" label="账号状态">
            <el-radio-group v-model="form.status">
              <el-radio :value="1">正常</el-radio>
              <el-radio :value="0">禁用（存量登录立即失效）</el-radio>
            </el-radio-group>
          </el-form-item>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">保存</el-button>
      </template>
    </el-dialog>

    <!-- 重置密码弹窗 -->
    <el-dialog v-model="pwdVisible" title="重置密码" width="420px" destroy-on-close>
      <p class="dialog-hint">重置后该员工已有的登录将立即失效，需使用新密码重新登录。</p>
      <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="90px">
        <el-form-item label="登录账号">
          <el-input :model-value="pwdForm.username" disabled />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="6-64 个字符" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdVisible = false">取消</el-button>
        <el-button type="primary" :loading="pwdSaving" @click="handleResetPassword">确认重置</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-workspace {
  display: flex;
  align-items: stretch;
  min-height: calc(100vh - var(--atlas-topbar-height) - 40px);
}

.admin-main {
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

.user-toolbar-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2);
}

.user-toolbar-top :deep(.el-radio-button__inner) {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.workspace-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-2);
}

.workspace-actions :deep(.el-radio-button__inner) {
  display: inline-flex;
  align-items: center;
  gap: 5px;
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

.user-count {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.table-container {
  padding: 0 var(--app-space-4) var(--app-space-4);
}

.table-container :deep(.el-table__row) {
  cursor: pointer;
}

.role-card-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--app-space-3);
}

.role-card {
  padding: var(--app-space-4);
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  display: flex;
  flex-direction: column;
  gap: var(--app-space-2);
}

.role-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--app-space-2);
}

.role-card-name {
  margin: 0;
  font-size: var(--app-font-section);
  font-weight: 600;
  color: var(--atlas-ink);
}

.role-card-code {
  font-size: 11px;
  color: var(--atlas-ink-muted);
}

.role-card-desc {
  margin: 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  line-height: 1.55;
}

.matrix-head-left {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--app-space-3);
}

.matrix-title {
  font-size: var(--app-font-body);
  color: var(--atlas-ink);
}

.matrix-note {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

@media (max-width: 992px) {
  .role-card-grid {
    grid-template-columns: 1fr;
  }
}
</style>
