<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
import { login } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { useWorkspaceStore } from '@/stores/workspace'

const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const workspace = useWorkspaceStore()

const formRef = ref()
const loading = ref(false)
const form = reactive({
  username: '',
  password: '',
})

const rules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }],
}

// 演示账号来自 docs/database/schema.sql 真实种子，点击仅填充表单，不代替提交
const presets = [
  { label: '系统管理员', username: 'admin', password: '123456' },
  { label: '水库管理员', username: 'manager01', password: '123456' },
  { label: '巡检人员', username: 'inspector01', password: '123456' },
]

function applyPreset(preset) {
  form.username = preset.username
  form.password = preset.password
}

async function handleLogin() {
  await formRef.value.validate()
  loading.value = true
  try {
    const data = await login(form)
    workspace.resetForSessionChange()
    userStore.setAuth(data.token, data.user)
    ElMessage.success('登录成功')
    router.push(route.query.redirect || '/')
  } catch {
    // 错误提示已由 request.js 统一处理
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="atlas-login">
    <!-- 左：Watershed Atlas 地形等高线图版（纯几何示意，零伪造遥测数字） -->
    <section class="login-plate" aria-hidden="true">
      <svg class="plate-contours" viewBox="0 0 800 640" preserveAspectRatio="xMidYMid slice">
        <g fill="none" stroke="currentColor" stroke-width="1">
          <path d="M-40,510 C120,440 240,540 420,450 C590,365 710,410 860,340" opacity="0.28" />
          <path d="M-40,450 C140,380 260,475 430,390 C600,305 700,350 860,280" opacity="0.24" />
          <path d="M-40,390 C150,320 270,410 440,330 C610,250 700,290 860,220" opacity="0.2" />
          <path d="M-40,330 C160,260 280,345 450,270 C620,195 705,230 860,160" opacity="0.16" />
          <path d="M-40,270 C170,205 290,280 460,210 C630,140 710,175 860,105" opacity="0.12" />
          <path d="M-40,210 C180,150 300,215 470,150 C635,90 715,120 860,55" opacity="0.09" />
          <!-- 简明坝体剖面示意线 -->
          <path d="M80,560 L230,560 L290,460 L355,460 L435,560 L720,560" stroke="#CBE2DD" stroke-width="1.6" opacity="0.45" />
          <line x1="80" y1="505" x2="264" y2="505" stroke="#CBE2DD" stroke-width="1.4" stroke-dasharray="6 4" opacity="0.55" />
        </g>
      </svg>

      <div class="plate-content">
        <div class="plate-brand">
          <svg class="plate-crest" viewBox="0 0 28 28" fill="none">
            <path d="M4 20 L10 8 L18 8 L24 20" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round" />
            <path d="M6 15.5 C9.5 14 12.5 17 16 15.5 C19.5 14 21 15.5 22 15.5" stroke="#CBE2DD" stroke-width="1.6" stroke-linecap="round" />
            <line x1="3" y1="22.5" x2="25" y2="22.5" stroke="currentColor" stroke-width="1.4" opacity="0.65" />
          </svg>
          <span>ROMS · Watershed Atlas</span>
        </div>

        <h1 class="plate-title">水库运行管理系统</h1>
        <p class="plate-lead">
          面向中小型山地水库的运行观测与处置闭环工作台，将水情监测、短期趋势提示、四区现场巡检与隐患复核串联在同一证据链中。
        </p>

        <dl class="plate-pillars">
          <div class="plate-pillar">
            <dt>双通道风险识别</dt>
            <dd>警戒/保证二级静态阈值叠加近 24 小时加权水位趋势外推</dd>
          </div>
          <div class="plate-pillar">
            <dt>统一处置责任链</dt>
            <dd>预警转隐患与巡检异常转隐患汇入四态复核闭环与操作留痕</dd>
          </div>
          <div class="plate-pillar">
            <dt>有据可查研判</dt>
            <dd>按真实周期生成运行简报，智能问答逐项核对系统数据出处</dd>
          </div>
        </dl>
      </div>
    </section>

    <!-- 右：纸面登录工作卡 -->
    <section class="login-surface">
      <div class="login-card">
        <div class="login-mobile-brand">
          <span class="mobile-brand-mark">ROMS</span>
          <span class="mobile-brand-title">水库运行管理系统</span>
        </div>
        <h2 class="login-heading">账号登录</h2>
        <p class="login-sub">请使用管理员分配的账号进入观测工作台</p>

        <el-form ref="formRef" :model="form" :rules="rules" size="large" @keyup.enter="handleLogin">
          <el-form-item prop="username">
            <el-input
              v-model="form.username"
              placeholder="用户名"
              aria-label="用户名"
              autocomplete="username"
              :prefix-icon="User"
            />
          </el-form-item>
          <el-form-item prop="password">
            <el-input
              v-model="form.password"
              type="password"
              placeholder="密码"
              aria-label="密码"
              autocomplete="current-password"
              :prefix-icon="Lock"
              show-password
            />
          </el-form-item>
          <el-form-item class="login-submit-item">
            <el-button
              type="primary"
              class="login-submit"
              :loading="loading"
              @click="handleLogin"
            >
              登录工作台
            </el-button>
          </el-form-item>
        </el-form>

        <div class="login-presets">
          <span class="presets-title">演示账号快速填入</span>
          <div class="presets-row">
            <button
              v-for="preset in presets"
              :key="preset.username"
              type="button"
              class="preset-btn"
              @click="applyPreset(preset)"
            >
              {{ preset.label }}
            </button>
          </div>
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.atlas-login {
  min-height: 100%;
  display: grid;
  grid-template-columns: minmax(0, 1.2fr) minmax(380px, 480px);
  background: var(--stone-canvas);
}

.login-plate {
  position: relative;
  overflow: hidden;
  background: linear-gradient(155deg, var(--basin-green) 0%, var(--atlas-ink) 100%);
  color: #FFFFFF;
  display: flex;
  align-items: center;
  padding: clamp(32px, 6vw, 72px);
}

.plate-contours {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  color: #CBE2DD;
  pointer-events: none;
}

.plate-content {
  position: relative;
  z-index: 1;
  max-width: 500px;
}

.plate-brand {
  display: inline-flex;
  align-items: center;
  gap: var(--app-space-2);
  padding: 5px 12px;
  border: 1px solid rgba(220, 235, 228, 0.28);
  border-radius: var(--app-radius-pill);
  background: rgba(23, 41, 35, 0.34);
  font-size: var(--app-font-label);
  font-weight: 500;
  color: #CBE2DD;
}

.plate-crest {
  width: 20px;
  height: 20px;
  color: #FFFFFF;
}

.plate-title {
  margin: var(--app-space-5) 0 0;
  font-size: 30px;
  font-weight: 650;
  line-height: 1.3;
  letter-spacing: 0;
}

.plate-lead {
  margin: var(--app-space-3) 0 0;
  font-size: 14px;
  line-height: 1.7;
  color: rgba(250, 249, 244, 0.82);
}

.plate-pillars {
  margin: var(--app-space-8) 0 0;
  padding: var(--app-space-5) 0 0;
  border-top: 1px solid rgba(220, 235, 228, 0.22);
  display: grid;
  gap: var(--app-space-4);
}

.plate-pillar dt {
  font-size: 13px;
  font-weight: 600;
  color: #FFFFFF;
}

.plate-pillar dd {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.55;
  color: rgba(220, 235, 228, 0.78);
}

.login-surface {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--app-space-6);
  background: var(--stone-canvas);
}

.login-card {
  width: min(360px, 100%);
  padding: var(--app-space-6);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  background: var(--paper-surface);
}

.login-heading {
  margin: 0;
  font-size: 22px;
  font-weight: 650;
  color: var(--atlas-ink);
}

.login-sub {
  margin: var(--app-space-2) 0 var(--app-space-5);
  font-size: var(--app-font-label);
  color: var(--atlas-ink-muted);
}

.login-submit-item {
  margin-top: var(--app-space-2);
  margin-bottom: 0;
}

.login-submit {
  width: 100%;
  height: 42px;
  font-size: 14px;
}

.login-presets {
  margin-top: var(--app-space-5);
  padding-top: var(--app-space-4);
  border-top: 1px solid var(--contour-line-light);
}

.presets-title {
  display: block;
  margin-bottom: var(--app-space-2);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.presets-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-2);
}

.preset-btn {
  padding: 5px 12px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-pill);
  background: var(--paper-subtle);
  font: inherit;
  font-size: var(--app-font-label);
  color: var(--atlas-ink-regular);
  cursor: pointer;
  transition:
    border-color var(--app-duration-fast) var(--app-ease),
    background-color var(--app-duration-fast) var(--app-ease);
}

.preset-btn:hover {
  border-color: var(--water-teal);
  background: var(--water-mist);
  color: var(--atlas-ink);
}

.login-mobile-brand {
  display: none;
  align-items: center;
  gap: var(--app-space-2);
  margin-bottom: var(--app-space-4);
  padding-bottom: var(--app-space-3);
  border-bottom: 1px solid var(--contour-line-light);
}

.mobile-brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 3px 8px;
  border-radius: var(--app-radius-sm);
  background: var(--basin-green);
  color: var(--paper-surface);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.06em;
}

.mobile-brand-title {
  font-size: var(--app-font-section);
  font-weight: 600;
  color: var(--atlas-ink);
}

@media (max-width: 900px) {
  .atlas-login {
    grid-template-columns: minmax(0, 1fr);
  }
  .login-plate {
    display: none;
  }
  .login-mobile-brand {
    display: flex;
  }
}
</style>
