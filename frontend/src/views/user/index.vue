<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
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

const userStore = useUserStore()

const loading = ref(false)
const error = ref(null)
const users = ref([])
const roles = ref([])
const keyword = ref('')

const filteredUsers = computed(() => {
  const key = keyword.value.trim().toLowerCase()
  if (!key) {
    return users.value
  }
  return users.value.filter(
    (row) =>
      row.username.toLowerCase().includes(key) ||
      (row.realName || '').toLowerCase().includes(key),
  )
})

// 用户列表接口不分页、也不支持关键字，筛选在本地完成，
// 因此这里自行区分「一个用户都没有」和「搜不到」两种情况
const isFiltered = computed(() => keyword.value.trim() !== '')

async function load() {
  loading.value = true
  error.value = null
  try {
    const [userList, roleList] = await Promise.all([listUsers(), listRoles()])
    users.value = userList
    roles.value = roleList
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

onMounted(load)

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
  password: [
    { min: 6, max: 64, message: '长度需为 6-64 个字符', trigger: 'blur' },
  ],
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
      ElMessage.success('修改成功')
    } else {
      await createUser({
        username: form.username,
        realName: form.realName,
        phone: form.phone || null,
        roleId: form.roleId,
        password: form.password || null,
      })
      ElMessage.success('新增成功')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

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
    ElMessage.success(`已重置「${pwdForm.username}」的密码`)
    pwdVisible.value = false
  } finally {
    pwdSaving.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(
      `确定删除用户「${row.realName || row.username}」？存在关联巡检、隐患或报告数据时将无法删除。`,
      '删除确认',
      { type: 'warning' },
    )
  } catch {
    return
  }
  await deleteUser(row.id)
  ElMessage.success('删除成功')
  await load()
}
</script>

<template>
  <div class="page">
    <el-card shadow="never">
      <div class="page-toolbar">
        <el-form class="page-filters" inline @submit.prevent>
          <el-form-item label="搜索">
            <el-input
              v-model="keyword"
              placeholder="按登录账号或姓名搜索"
              clearable
              :prefix-icon="Search"
              class="filter-input"
            />
          </el-form-item>
        </el-form>
        <div class="page-actions">
          <el-button :icon="Refresh" @click="load">刷新</el-button>
          <el-button type="primary" :icon="Plus" @click="openCreate">新增用户</el-button>
        </div>
      </div>

      <el-table :data="filteredUsers" v-loading="loading">
        <el-table-column prop="username" label="登录账号" min-width="120" />
        <el-table-column prop="realName" label="姓名" min-width="100" />
        <el-table-column label="电话" min-width="120" class-name="cell-numeric">
          <template #default="{ row }">{{ row.phone || '—' }}</template>
        </el-table-column>
        <el-table-column label="角色" min-width="110">
          <template #default="{ row }">
            <el-tag>{{ row.roleName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="USER_STATUS_TAG[row.status] || 'info'">
              {{ USER_STATUS_TEXT[row.status] || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" min-width="160" class-name="cell-numeric">
          <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" @click="openResetPassword(row)">重置密码</el-button>
            <el-button
              v-if="row.id !== userStore.userInfo?.id"
              link
              type="danger"
              @click="handleDelete(row)"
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
            empty-text="还没有用户"
            create-text="新增用户"
            can-create
            @retry="load"
            @reset="clearKeyword"
            @create="openCreate"
          />
        </template>
      </el-table>
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑用户' : '新增用户'"
      width="480px"
      destroy-on-close
    >
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <div class="form-group">
          <p class="form-group-title">账号信息</p>
          <el-form-item label="登录账号" prop="username">
            <el-input v-model="form.username" :disabled="isEdit" placeholder="登录时使用，创建后不可改" />
          </el-form-item>
          <el-form-item label="姓名" prop="realName">
            <el-input v-model="form.realName" />
          </el-form-item>
          <el-form-item label="电话" prop="phone">
            <el-input v-model="form.phone" />
          </el-form-item>
        </div>

        <div class="form-group">
          <p class="form-group-title">权限与状态</p>
          <el-form-item label="角色" prop="roleId">
            <el-select v-model="form.roleId" placeholder="请选择角色" style="width: 100%">
              <el-option
                v-for="role in roles"
                :key="role.id"
                :label="role.roleName"
                :value="role.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item v-if="!isEdit" label="初始密码" prop="password">
            <el-input
              v-model="form.password"
              type="password"
              show-password
              placeholder="留空则默认为 123456"
            />
          </el-form-item>
          <el-form-item v-if="isEdit" label="状态">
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

    <el-dialog v-model="pwdVisible" title="重置密码" width="420px" destroy-on-close>
      <p class="dialog-hint">重置后该用户已有的登录将立即失效，需用新密码重新登录。</p>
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

