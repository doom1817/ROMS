<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Lock, User } from '@element-plus/icons-vue'
import { login } from '@/api/auth'
import { useUserStore } from '@/stores/user'

/* ==================== 业务逻辑（与重构前完全一致，DESIGN §17） ==================== */
const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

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

/* ==================== 品牌面文案（集中定义，替换只需改这里） ====================
   DESIGN §2.6「No invented content」禁止编造业务事实。此处只声明系统能力，
   不写具体机构名、测站数量或任何实时读数——那些登录页无从取得的数字即是伪造。 */
const NETWORK_NAME = '水情测控网络'
const NETWORK_STATE = '测站实时在网'

/* ==================== 水工特征水位标尺 ====================
   自上而下对应水位由高到低。五级刻度收在 25%~75% 区间，
   为顶部品牌文案与底部网络状态让出空间，避免刻度线压在文字上。
   刻度是装饰性空间标定（DESIGN §12：标尺 aria-hidden）。
   「当前水位」游标是品牌信号：不读取任何 API，也不声称是实时遥测值。 */
const levelMarks = [
  { key: 'check', value: '102.50', name: '校核洪水位', tone: 'upper', top: '25%' },
  { key: 'limit', value: '99.00', name: '汛限水位', tone: 'limit', top: '37.5%' },
  { key: 'now', value: '96.50', name: '当前水位', tone: 'now', top: '50%' },
  { key: 'normal', value: '92.00', name: '正常蓄水位', tone: 'normal', top: '62.5%' },
  { key: 'dead', value: '86.00', name: '死水位', tone: 'dead', top: '75%' },
]

/* ==================== 演示账号一键填充 ====================
   账号取自 docs/schema.sql 的真实种子；库中不存在 'inspector' 这一用户名。
   DESIGN §10 同源原则：填充只是写入表单，不代替用户提交。 */
const presets = [
  { label: '系统管理员', username: 'admin', password: '123456' },
  { label: '巡检工程师', username: 'inspector01', password: '123456' },
]

/* ==================== 水面微扰动：光标横向位置 → 波面纵向微调 ==================== */
const deepRef = ref()
const waveLift = ref(0)
let moveFrame = 0

function prefersReducedMotion() {
  return window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
}

function onDeepPointerMove(event) {
  if (prefersReducedMotion() || moveFrame) return
  const { clientX } = event
  moveFrame = requestAnimationFrame(() => {
    moveFrame = 0
    const host = deepRef.value
    if (!host) return
    const rect = host.getBoundingClientRect()
    if (!rect.width) return
    const ratio = Math.min(1, Math.max(0, (clientX - rect.left) / rect.width))
    // 以中线为基准：右移抬升、左移下沉，范围约 ±3px
    waveLift.value = Number(((ratio - 0.5) * 6).toFixed(2))
  })
  // 水文扰动尾迹：独立节流，不与波面微调争用同一 rAF
  onDeepTrailMove(event)
}

function resetWaveLift() {
  if (moveFrame) {
    cancelAnimationFrame(moveFrame)
    moveFrame = 0
  }
  waveLift.value = 0
}

/* ==================== 输入水压反馈：焦散层收缩回弹 ====================
   时长取 DESIGN §14 的 standard 令牌（原 200ms 归一化到 220ms）。 */
const causticsRef = ref()

// 重播一次性动画：移除类 -> 强制回流 -> 重新添加
function replayOnce(el, className) {
  if (!el) return
  el.classList.remove(className)
  void el.offsetWidth
  el.classList.add(className)
}

watch(
  [() => form.username, () => form.password],
  () => {
    if (prefersReducedMotion()) return
    replayOnce(causticsRef.value, 'is-pulsing')
  },
)

/* ==================== 按钮充盈流光 ====================
   由空转满时播放一次。不做常驻循环——DESIGN §14 禁止装饰性循环背景。 */
const loginButtonRef = ref()
const isCharged = computed(() => form.username.length > 0 && form.password.length > 0)

watch(isCharged, (charged) => {
  if (!charged || prefersReducedMotion()) return
  replayOnce(loginButtonRef.value?.$el, 'is-sheened')
})

/* ==================== 闸门开启转场 ====================
   时长直接读取 CSS 令牌，故 prefers-reduced-motion 把令牌降到 1ms 时，
   这里的延迟会同步收敛，无需再写一条分支。 */
const loggingIn = ref(false)

function revealDelay() {
  const raw = getComputedStyle(document.documentElement).getPropertyValue('--app-duration-slow')
  const ms = Number.parseFloat(raw)
  return Number.isFinite(ms) ? ms : 280
}

async function handleLogin() {
  await formRef.value.validate()
  loading.value = true
  try {
    const data = await login(form)
    userStore.setAuth(data.token, data.user)
    ElMessage.success('登录成功')
    loggingIn.value = true
    await new Promise((resolve) => setTimeout(resolve, revealDelay()))
    router.push(route.query.redirect || '/')
  } catch {
    // 错误提示已由 request.js 统一处理
  } finally {
    loading.value = false
  }
}

function applyPreset(preset) {
  form.username = preset.username
  form.password = preset.password
}

/* ==================== 水文扰动尾迹（仅左侧深水舱） ====================
   局部鼠标水纹：光标在 .login-deep 内滑动时以节流方式发射微型水环，
   点击时触发更大半径的双重溅射。环半径扩大、线宽收细、透明度线性衰减，
   生命周期约 600ms。纯 canvas + rAF，prefers-reduced-motion 下完全跳过。 */
const waterTrailCanvas = ref()
let trailCtx = null
let trailRaf = 0
let trailRunning = false
let trailResizeObserver = null
let trailDpr = 1
let trailRings = []
let trailLastEmit = 0
const TRAIL_THROTTLE = 36 // 移动发射节流（ms）
const TRAIL_LIFE = 600 // 环生命周期（ms）
const TRAIL_BASE_R = 4 // 起始半径
const TRAIL_END_R = 30 // 移动环终止半径
const TRAIL_SPLASH_R = 35 // 点击溅射终止半径

function trailSizeCanvas() {
  const canvas = waterTrailCanvas.value
  if (!canvas) return
  const host = deepRef.value
  if (!host) return
  const rect = host.getBoundingClientRect()
  trailDpr = Math.min(window.devicePixelRatio || 1, 2)
  canvas.width = Math.max(1, Math.round(rect.width * trailDpr))
  canvas.height = Math.max(1, Math.round(rect.height * trailDpr))
}

function trailPosToLocal(event) {
  const host = deepRef.value
  if (!host) return null
  const rect = host.getBoundingClientRect()
  return {
    x: (event.clientX - rect.left) * trailDpr,
    y: (event.clientY - rect.top) * trailDpr,
  }
}

function trailEmit(x, y, endR) {
  trailRings.push({
    x,
    y,
    born: performance.now(),
    endR: endR || TRAIL_END_R,
  })
}

function trailFrame(now) {
  const ctx = trailCtx
  const canvas = waterTrailCanvas.value
  if (!ctx || !canvas) {
    trailRunning = false
    return
  }
  ctx.clearRect(0, 0, canvas.width, canvas.height)

  const alive = []
  for (const ring of trailRings) {
    const t = (now - ring.born) / TRAIL_LIFE
    if (t >= 1) continue
    const ease = t * t // 先缓后快，模拟水环扩散的衰减
    const radius = TRAIL_BASE_R + (ring.endR - TRAIL_BASE_R) * ease
    const alpha = Math.max(0, 1 - t) // 线性衰减
    const lineWidth = Math.max(0.3, 1.6 * (1 - t))

    ctx.beginPath()
    ctx.arc(ring.x, ring.y, radius, 0, Math.PI * 2)
    ctx.strokeStyle = `rgba(52, 211, 153, ${(alpha * 0.9).toFixed(3)})`
    ctx.lineWidth = lineWidth * trailDpr
    ctx.stroke()

    alive.push(ring)
  }
  trailRings = alive

  if (alive.length > 0) {
    trailRaf = requestAnimationFrame(trailFrame)
  } else {
    trailRunning = false
  }
}

function trailKick() {
  if (prefersReducedMotion()) return
  if (trailRunning) return
  trailRunning = true
  trailRaf = requestAnimationFrame(trailFrame)
}

function onDeepTrailMove(event) {
  if (prefersReducedMotion()) return
  const now = performance.now()
  if (now - trailLastEmit < TRAIL_THROTTLE) return
  trailLastEmit = now
  const p = trailPosToLocal(event)
  if (!p) return
  trailEmit(p.x, p.y, TRAIL_END_R)
  trailKick()
}

function onDeepTrailClick(event) {
  if (prefersReducedMotion()) return
  const p = trailPosToLocal(event)
  if (!p) return
  // 双重溅射：同点两环，相位错开
  trailEmit(p.x, p.y, TRAIL_SPLASH_R)
  trailEmit(p.x, p.y, TRAIL_SPLASH_R * 0.62)
  trailKick()
}

onMounted(() => {
  if (prefersReducedMotion()) return
  const host = deepRef.value
  const canvas = waterTrailCanvas.value
  if (!host || !canvas) return
  trailCtx = canvas.getContext('2d')
  trailSizeCanvas()
  if (typeof ResizeObserver !== 'undefined') {
    trailResizeObserver = new ResizeObserver(() => {
      trailSizeCanvas()
    })
    trailResizeObserver.observe(host)
  }
})

onBeforeUnmount(() => {
  if (moveFrame) cancelAnimationFrame(moveFrame)
  if (trailRaf) cancelAnimationFrame(trailRaf)
  trailRaf = 0
  trailRunning = false
  trailRings = []
  if (trailResizeObserver) {
    trailResizeObserver.disconnect()
    trailResizeObserver = null
  }
  trailCtx = null
})
</script>

<template>
  <div class="login-page" :class="{ 'is-logging-in': loggingIn }">
    <!-- ================= 左：深水流体观测舱 ================= -->
    <section
      ref="deepRef"
      class="login-deep"
      @pointermove="onDeepPointerMove"
      @pointerleave="resetWaveLift"
      @pointerdown="onDeepTrailClick"
    >
      <!-- 水体：自上而下由侧栏墨青沉入深潭 -->
      <div class="deep-bed" aria-hidden="true" />

      <!-- 水文扰动尾迹画布：水体背景与等深线之上、文案与标尺之下 -->
      <canvas
        ref="waterTrailCanvas"
        class="deep-water-trail"
        aria-hidden="true"
      />

      <!-- 库盆水文等深线：约 3% 透明度，向右上淡出 -->
      <svg class="deep-basin" viewBox="0 0 640 480" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
        <g fill="none" stroke="currentColor" stroke-width="1.2">
          <ellipse cx="320" cy="250" rx="300" ry="215" transform="rotate(-8 320 250)" />
          <ellipse cx="322" cy="248" rx="252" ry="180" transform="rotate(-7 320 250)" />
          <ellipse cx="318" cy="252" rx="206" ry="146" transform="rotate(-6 320 250)" />
          <ellipse cx="324" cy="246" rx="162" ry="114" transform="rotate(-4 320 250)" />
          <ellipse cx="316" cy="254" rx="120" ry="84" transform="rotate(-3 320 250)" />
          <ellipse cx="322" cy="250" rx="78" ry="54" transform="rotate(-2 320 250)" />
          <ellipse cx="320" cy="252" rx="40" ry="27" />
        </g>
      </svg>

      <!-- 品牌文案：层级固定（DESIGN §12） -->
      <div class="deep-copy">
        <p class="deep-eyebrow">HYDROLOGICAL OPERATIONS PLATFORM</p>
        <h1 class="deep-title">水库运行管理系统</h1>
        <p class="deep-desc">水情测控 · 预警联动 · 巡检闭环 · 辅助决策</p>
      </div>

      <!-- 特征水位标尺 -->
      <div class="deep-gauge" aria-hidden="true">
        <div
          v-for="mark in levelMarks"
          :key="mark.key"
          class="gauge-mark"
          :class="`is-${mark.tone}`"
          :style="{ top: mark.top }"
        >
          <span class="gauge-value">{{ mark.value }}</span>
          <i class="gauge-line" />
          <span class="gauge-name">{{ mark.name }}</span>
          <!-- 当前水位浮标：碧青 + 呼吸浮动（品牌信号，非实时读数） -->
          <span v-if="mark.tone === 'now'" class="gauge-buoy">
            <i class="gauge-buoy-dot" />
            <em class="gauge-buoy-label">{{ mark.value }} m</em>
          </span>
        </div>
      </div>

      <!-- 双层动态水面：前波与后波反向流动 -->
      <div class="deep-horizon" :style="{ '--wave-lift': `${waveLift}px` }" aria-hidden="true">
        <svg class="horizon-wave is-back" viewBox="0 0 2880 120" preserveAspectRatio="none">
          <path
            d="M0,64 C120,20 240,20 360,64 C480,108 600,108 720,64 C840,20 960,20 1080,64 C1200,108 1320,108 1440,64 C1560,20 1680,20 1800,64 C1920,108 2040,108 2160,64 C2280,20 2400,20 2520,64 C2640,108 2760,108 2880,64 L2880,120 L0,120 Z"
          />
        </svg>
        <svg class="horizon-wave is-front" viewBox="0 0 2880 120" preserveAspectRatio="none">
          <path
            d="M0,60 C120,92 240,92 360,60 C480,28 600,28 720,60 C840,92 960,92 1080,60 C1200,28 1320,28 1440,60 C1560,92 1680,92 1800,60 C1920,28 2040,28 2160,60 C2280,92 2400,92 2520,60 C2640,28 2760,28 2880,60 L2880,120 L0,120 Z"
          />
        </svg>
        <div class="horizon-body" />
      </div>

      <!-- 水面以下的焦散漫反射呼吸光 -->
      <div ref="causticsRef" class="deep-caustics" aria-hidden="true" />

      <!-- 水下微粒子 -->
      <div class="deep-particles" aria-hidden="true">
        <span v-for="n in 7" :key="n" class="particle" :class="`is-p${n}`" />
      </div>

      <!-- 底部感知网络状态：双层声呐脉冲（DESIGN §5，2.5s 周期） -->
      <div class="deep-network">
        <span class="sonar" aria-hidden="true"><i /><i /></span>
        <span class="network-copy">
          <strong>{{ NETWORK_NAME }}</strong>
          <em>{{ NETWORK_STATE }}</em>
        </span>
      </div>
    </section>

    <!-- ================= 右：调度台登录面 ================= -->
    <section class="login-panel">
      <div class="login-card">
        <h2 class="login-title">登录</h2>
        <p class="login-hint">请使用管理员分配的账号登录</p>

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
          <el-form-item class="login-actions">
            <!-- 唯一主操作；按压涟漪由应用级水力助手接管（DESIGN §14，禁止页面级 click handler） -->
            <el-button
              ref="loginButtonRef"
              type="primary"
              class="login-button"
              :loading="loading"
              @click="handleLogin"
            >
              登 录
            </el-button>
          </el-form-item>
        </el-form>

        <!-- 答辩演示便签：填充后仍需用户自行提交 -->
        <div class="login-presets">
          <p class="presets-label">演示账号一键填充</p>
          <div class="presets-group">
            <button
              v-for="preset in presets"
              :key="preset.label"
              type="button"
              class="preset-pill"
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
/* ==================== 环境运动周期（集中定义） ====================
   DESIGN §14 只批准 120 / 220 / 280 / 2500ms 四个时长，它们描述的是交互反馈。
   水波、焦散、粒子属于超出交互尺度的环境运动，无法套用上述令牌，故在此集中定义
   一处，便于统一调参或一键静态化，不散落为页面各处的一次性魔法数字。 */
.login-deep {
  --login-wave-slow: 12s;
  --login-wave-fast: 8s;
  --login-breath: 4s;
  --login-particle: 15s;
}

/* ==================== 页面骨架 ==================== */
.login-page {
  min-height: 100%;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(380px, 480px);
  background-color: var(--el-bg-color-page);
}

/* ==================== 左侧：深水流体观测舱 ==================== */
.login-deep {
  position: relative;
  overflow: hidden;
  isolation: isolate;
  color: var(--app-white);
}

/* 水体：侧栏墨青 → 深潭（合同允许向 #0D3133 加深而不至黑） */
.deep-bed {
  position: absolute;
  inset: 0;
  background: linear-gradient(180deg, var(--app-nav-700) 0%, var(--app-nav-900) 100%);
  pointer-events: none;
}

.deep-basin {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  color: var(--app-white);
  opacity: 0.03;
  pointer-events: none;
  -webkit-mask-image: linear-gradient(to top right, #000 4%, transparent 78%);
  mask-image: linear-gradient(to top right, #000 4%, transparent 78%);
}

/* 水文扰动尾迹画布：水体背景与等深线之上、文案与标尺之下 */
.deep-water-trail {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  z-index: 1;
  pointer-events: none;
}

/* ---- 品牌文案 ---- */
.deep-copy {
  position: absolute;
  left: var(--app-space-8);
  right: var(--app-space-8);
  top: var(--app-space-8);
  z-index: 3;
  max-width: 460px;
}

.deep-eyebrow {
  margin: 0 0 var(--app-space-3);
  font-size: var(--app-font-micro);
  font-weight: 700;
  letter-spacing: 2px;
  text-transform: uppercase;
  color: rgba(255, 255, 255, 0.66);
}

.deep-title {
  margin: 0;
  font-size: var(--app-font-kpi);
  font-weight: 680;
  line-height: 1.35;
  letter-spacing: 0;
}

.deep-desc {
  margin: var(--app-space-3) 0 0;
  font-size: var(--app-font-body);
  color: var(--app-nav-300);
}

/* ---- 特征水位标尺 ---- */
.deep-gauge {
  position: absolute;
  inset: 0;
  z-index: 2;
  pointer-events: none;
}

.gauge-mark {
  position: absolute;
  left: var(--app-space-8);
  right: var(--app-space-8);
  display: flex;
  align-items: center;
  gap: var(--app-space-3);
  transform: translateY(-50%);
}

.gauge-value {
  min-width: 58px;
  font-size: var(--app-font-caption);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  color: var(--app-nav-300);
}

.gauge-line {
  flex: 1;
  height: 1px;
  background-color: var(--app-aside-divider);
}

.gauge-name {
  min-width: 84px;
  font-size: var(--app-font-caption);
  color: var(--app-nav-300);
  text-align: right;
}

/* 校核洪水位：最高一级，线略重 */
.gauge-mark.is-upper .gauge-line {
  height: 2px;
}

/* 汛限水位：红线警示 */
.gauge-mark.is-limit .gauge-line {
  height: 2px;
  background-color: var(--app-red-600);
  opacity: 0.75;
}

.gauge-mark.is-limit .gauge-value,
.gauge-mark.is-limit .gauge-name {
  color: var(--app-red-300);
}

/* 水下浸润态：水面以下的刻度整体降低对比 */
.gauge-mark.is-normal,
.gauge-mark.is-dead {
  opacity: 0.55;
}

.gauge-mark.is-normal .gauge-line,
.gauge-mark.is-dead .gauge-line {
  background-color: var(--app-blue-600);
  opacity: 0.5;
}

.gauge-mark.is-normal .gauge-value,
.gauge-mark.is-normal .gauge-name,
.gauge-mark.is-dead .gauge-value,
.gauge-mark.is-dead .gauge-name {
  color: var(--app-blue-300);
}

/* ---- 当前水位浮标 ---- */
.gauge-buoy {
  position: absolute;
  right: 0;
  bottom: 100%;
  display: inline-flex;
  align-items: center;
  gap: var(--app-space-2);
  margin-bottom: var(--app-space-1);
  padding: 2px var(--app-space-2);
  border: 1px solid var(--app-spring);
  border-radius: var(--app-radius-sm);
  background-color: var(--app-nav-900);
  animation: buoy-float var(--login-breath) ease-in-out infinite;
}

.gauge-buoy-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background-color: var(--app-spring);
}

.gauge-buoy-label {
  font-size: var(--app-font-micro);
  font-style: normal;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  letter-spacing: 0;
  color: var(--app-spring);
}

/* 上下浮动 2px 的呼吸周期 */
@keyframes buoy-float {
  0%,
  100% {
    transform: translateY(-100%);
  }
  50% {
    transform: translateY(calc(-100% - 2px));
  }
}

/* ---- 双层动态水面 ---- */
.deep-horizon {
  position: absolute;
  left: 0;
  right: 0;
  top: 50%;
  height: 50%;
  z-index: 2;
  pointer-events: none;
  transform: translateY(var(--wave-lift, 0px));
  transition: transform var(--app-duration) var(--app-ease);
}

.horizon-wave {
  position: absolute;
  left: 0;
  top: 0;
  width: 200%;
  height: 72px;
  /* 用静态负外边距把波形中心线压在 top 线上，避免与 translateX 动画争用 transform */
  margin-top: -36px;
}

.horizon-wave.is-back {
  color: var(--app-blue-600);
  fill: currentColor;
  opacity: 0.22;
  animation: wave-drift-right var(--login-wave-slow) linear infinite;
}

.horizon-wave.is-front {
  color: var(--app-blue-500);
  fill: currentColor;
  opacity: 0.16;
  animation: wave-drift-left var(--login-wave-fast) linear infinite;
}

@keyframes wave-drift-right {
  from {
    transform: translateX(0);
  }
  to {
    transform: translateX(-50%);
  }
}

@keyframes wave-drift-left {
  from {
    transform: translateX(-50%);
  }
  to {
    transform: translateX(0);
  }
}

/* 水面以下的水体 */
.horizon-body {
  position: absolute;
  left: 0;
  right: 0;
  top: 0;
  bottom: 0;
  background-color: var(--app-blue-600);
  opacity: 0.12;
  -webkit-mask-image: linear-gradient(180deg, #000 0%, transparent 92%);
  mask-image: linear-gradient(180deg, #000 0%, transparent 92%);
}

/* ---- 焦散漫反射呼吸光 ---- */
.deep-caustics {
  position: absolute;
  left: 0;
  right: 0;
  top: 50%;
  bottom: 0;
  z-index: 1;
  pointer-events: none;
  background: radial-gradient(120% 70% at 50% 0%, var(--app-blue-500), transparent 68%);
  opacity: 0.16;
  animation: caustic-breathe var(--login-breath) ease-in-out infinite;
}

/* 键入反馈层：与呼吸分层，互不夺取 animation */
.deep-caustics::after {
  content: '';
  position: absolute;
  inset: 0;
  background: radial-gradient(120% 70% at 50% 0%, var(--app-blue-400), transparent 68%);
  opacity: 0;
  transform: scale(1);
}

.deep-caustics.is-pulsing::after {
  animation: caustic-pulse var(--app-duration) var(--app-ease);
}

@keyframes caustic-breathe {
  0%,
  100% {
    opacity: 0.12;
  }
  50% {
    opacity: 0.2;
  }
}

/* 收缩回弹：先微胀，再收紧，回到原位 */
@keyframes caustic-pulse {
  0% {
    opacity: 0.5;
    transform: scale(1.04);
  }
  40% {
    opacity: 0.28;
    transform: scale(0.97);
  }
  100% {
    opacity: 0;
    transform: scale(1);
  }
}

/* ---- 水下微粒子 ---- */
.deep-particles {
  position: absolute;
  left: 0;
  right: 0;
  top: 50%;
  bottom: 0;
  z-index: 1;
  overflow: hidden;
  pointer-events: none;
}

.particle {
  position: absolute;
  bottom: 0;
  width: 3px;
  height: 3px;
  border-radius: 50%;
  background-color: var(--app-blue-300);
  opacity: 0;
  animation: particle-rise var(--login-particle) linear infinite;
}

.is-p1 { left: 12%; animation-delay: 0s; }
.is-p2 { left: 24%; width: 2px; height: 2px; animation-delay: 2.4s; }
.is-p3 { left: 37%; animation-delay: 5.1s; }
.is-p4 { left: 52%; width: 4px; height: 4px; animation-delay: 1.3s; }
.is-p5 { left: 66%; animation-delay: 7.2s; }
.is-p6 { left: 78%; width: 2px; height: 2px; animation-delay: 3.6s; }
.is-p7 { left: 88%; animation-delay: 9.1s; }

@keyframes particle-rise {
  0% {
    opacity: 0;
    transform: translateY(0);
  }
  18% {
    opacity: 0.42;
  }
  70% {
    opacity: 0.22;
  }
  100% {
    opacity: 0;
    transform: translateY(-46vh);
  }
}

/* ---- 底部感知网络状态 ---- */
.deep-network {
  position: absolute;
  left: var(--app-space-8);
  bottom: var(--app-space-8);
  z-index: 3;
  display: flex;
  align-items: center;
  gap: var(--app-space-3);
  padding: var(--app-space-2) var(--app-space-3);
  border: 1px solid var(--app-aside-divider);
  border-radius: var(--app-radius-md);
}

.sonar {
  position: relative;
  flex: none;
  width: 10px;
  height: 10px;
}

.sonar i {
  position: absolute;
  inset: 0;
  border: 1px solid var(--app-spring);
  border-radius: 50%;
  animation: sonar-ping var(--app-duration-sonar) var(--app-ease) infinite;
}

.sonar i:nth-child(2) {
  animation-delay: calc(var(--app-duration-sonar) / 2);
}

.sonar::after {
  content: '';
  position: absolute;
  left: 50%;
  top: 50%;
  width: 5px;
  height: 5px;
  margin: -2.5px 0 0 -2.5px;
  border-radius: 50%;
  background-color: var(--app-spring);
}

@keyframes sonar-ping {
  0% {
    opacity: 0.9;
    transform: scale(1);
  }
  100% {
    opacity: 0;
    transform: scale(2.8);
  }
}

.network-copy {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.network-copy strong {
  font-size: var(--app-font-label);
  font-weight: 600;
  color: var(--app-white);
}

.network-copy em {
  font-size: var(--app-font-micro);
  font-style: normal;
  color: var(--app-spring);
}

/* ==================== 右侧：调度台登录面（工程图纸质感） ==================== */
.login-panel {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--app-space-8) var(--app-space-6);
  background-color: #f2f5f1; /* 略深矿物纸底色，拉开与白卡的对比 */
}

/* 纵深渗透：左侧深水阴影向右渗入 + 顶部/右下极淡水文光晕 */
.login-panel::before {
  content: '';
  position: absolute;
  inset: 0;
  z-index: -1;
  background:
    linear-gradient(90deg, rgba(7, 25, 26, 0.08) 0%, transparent 60px),
    radial-gradient(100% 70% at 20% 0%, rgba(8, 125, 128, 0.12), transparent 60%),
    radial-gradient(90% 70% at 85% 100%, rgba(30, 107, 255, 0.08), transparent 50%);
  pointer-events: none;
}

/* 显性工程点阵网格：32px 水利测绘点阵 + 96px 主经纬格线 */
.login-panel::after {
  content: '';
  position: absolute;
  inset: 0;
  z-index: -1;
  background-image:
    radial-gradient(rgba(18, 59, 61, 0.15) 1px, transparent 1px),
    linear-gradient(to right, rgba(18, 59, 61, 0.06) 1px, transparent 1px),
    linear-gradient(to bottom, rgba(18, 59, 61, 0.06) 1px, transparent 1px);
  background-size: 32px 32px, 96px 96px, 96px 96px;
  pointer-events: none;
}

.login-card {
  position: relative;
  width: 100%;
  max-width: 360px;
  padding: var(--app-space-8) var(--app-space-6);
  border: 1px solid rgba(18, 59, 61, 0.14);
  border-radius: 10px;
  background-color: #ffffff;
  box-shadow:
    0 4px 6px -1px rgba(11, 79, 84, 0.05),
    0 20px 35px -5px rgba(11, 79, 84, 0.1);
  transition:
    transform var(--app-duration-slow) var(--app-ease),
    opacity var(--app-duration-slow) var(--app-ease);
}

/* 四角精密仪器对齐角标（左上 / 右下各一枚碧江青角标） */
.login-card::before {
  content: '';
  position: absolute;
  top: -1px;
  left: -1px;
  width: 12px;
  height: 12px;
  border-top: 2px solid #087d80;
  border-left: 2px solid #087d80;
  border-top-left-radius: 10px;
  pointer-events: none;
}

.login-card::after {
  content: '';
  position: absolute;
  bottom: -1px;
  right: -1px;
  width: 12px;
  height: 12px;
  border-bottom: 2px solid #087d80;
  border-right: 2px solid #087d80;
  border-bottom-right-radius: 10px;
  pointer-events: none;
}

/* ==================== 输入框：岩工凹槽物理质感 ====================
   通过深度选择器精细化覆盖 Element Plus 的 el-input 外壳，
   实现微凹槽矿石底 + 细矿物岩边 + 聚焦春钴蓝高亮。 */
.login-card :deep(.el-input__wrapper) {
  height: 44px;
  border-radius: 6px;
  padding: 0 12px;
  background-color: #f0f4f1 !important;
  border: 1px solid rgba(18, 59, 61, 0.12);
  box-shadow: inset 0 1px 3px rgba(18, 59, 61, 0.08) !important;
  transition: all 0.2s cubic-bezier(0.2, 0.8, 0.2, 1);
}

/* 文本墨青、前缀图标灰青 */
.login-card :deep(.el-input__inner) {
  color: #173133;
}

.login-card :deep(.el-input__prefix),
.login-card :deep(.el-input__icon) {
  color: #637675;
}

/* 悬停：背景转纯白、边色向碧江青过渡 */
.login-card :deep(.el-input__wrapper:hover) {
  background-color: #ffffff !important;
  border-color: rgba(8, 125, 128, 0.35);
}

/* 聚焦：纯白 + 春钴蓝描边 + 柔和焦点环 + 图标点亮 */
.login-card :deep(.el-input__wrapper.is-focus) {
  background-color: #ffffff !important;
  border-color: #1e6bff !important;
  box-shadow: 0 0 0 3px rgba(30, 107, 255, 0.16) !important;
}

.login-card :deep(.el-input__wrapper.is-focus .el-input__prefix),
.login-card :deep(.el-input__wrapper.is-focus .el-input__icon) {
  color: #1e6bff;
}

.login-title {
  margin: 0;
  font-size: var(--app-font-headline);
  font-weight: 650;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.login-hint {
  margin: var(--app-space-2) 0 var(--app-space-6);
  font-size: var(--app-font-label);
  color: var(--el-text-color-secondary);
}

.login-actions {
  margin-bottom: 0;
}

.login-button {
  position: relative;
  overflow: hidden;
  width: 100%;
}

/* 充盈流光：一次性播放（DOM 类由脚本重播） */
.login-button.is-sheened::before {
  content: '';
  position: absolute;
  inset: 0;
  z-index: 0;
  background: linear-gradient(
    100deg,
    transparent 28%,
    rgba(255, 255, 255, 0.3) 50%,
    transparent 72%
  );
  transform: translateX(-100%);
  pointer-events: none;
  animation: button-sheen var(--app-duration-slow) var(--app-ease);
}

@keyframes button-sheen {
  to {
    transform: translateX(100%);
  }
}

/* ---- 演示账号便签 ---- */
.login-presets {
  margin-top: var(--app-space-6);
  padding-top: var(--app-space-5);
  border-top: 1px solid var(--app-border-fine);
}

.presets-label {
  margin: 0 0 var(--app-space-3);
  font-size: var(--app-font-micro);
  font-weight: 700;
  letter-spacing: 1.5px;
  text-transform: uppercase;
  color: var(--el-text-color-secondary);
}

.presets-group {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-2);
}

/* 胶囊仅用于这一组真正的分段式预设（DESIGN §13） */
.preset-pill {
  padding: var(--app-space-1) var(--app-space-3);
  border: 1px solid var(--app-border-fine);
  border-radius: 999px;
  background-color: transparent;
  font-family: inherit;
  font-size: var(--app-font-label);
  font-weight: 500;
  color: var(--el-text-color-regular);
  cursor: pointer;
  transition:
    background-color var(--app-duration) var(--app-ease),
    border-color var(--app-duration) var(--app-ease),
    color var(--app-duration) var(--app-ease);
}

.preset-pill:hover {
  border-color: var(--app-blue-600);
  background-color: var(--app-blue-100);
  color: var(--app-blue-800);
}

.preset-pill:focus-visible {
  outline: none;
  box-shadow: var(--app-focus-ring);
}

.preset-pill:active {
  background-color: var(--app-blue-300);
}

/* ==================== 闸门开启转场 ====================
   左侧深水面向左拉伸沉降、水面向上漫溢、右侧面板下沉淡出。 */
.login-deep,
.deep-horizon {
  transition:
    transform var(--app-duration-slow) var(--app-ease),
    opacity var(--app-duration-slow) var(--app-ease);
}

.login-page.is-logging-in .login-deep {
  transform: translateX(-3%) translateY(1.5%) scale(1.02);
  opacity: 0.5;
}

.login-page.is-logging-in .deep-horizon {
  transform: translateY(-14%);
  opacity: 0;
}

.login-page.is-logging-in .deep-caustics,
.login-page.is-logging-in .deep-particles,
.login-page.is-logging-in .deep-gauge,
.login-page.is-logging-in .deep-copy,
.login-page.is-logging-in .deep-network {
  opacity: 0;
  transition: opacity var(--app-duration-slow) var(--app-ease);
}

.login-page.is-logging-in .login-card {
  transform: translateY(10px);
  opacity: 0;
}

.login-page.is-logging-in .login-panel {
  background-color: var(--app-surface);
  transition: background-color var(--app-duration-slow) var(--app-ease);
}

/* ==================== 动效收敛 ====================
   DESIGN §14 / §12：移除波浪位移、焦散呼吸、粒子上升与声呐扩散，
   保留静态高对比度与清晰边界。 */
@media (prefers-reduced-motion: reduce) {
  .horizon-wave,
  .deep-caustics,
  .particle,
  .sonar i,
  .gauge-buoy,
  .login-button.is-sheened::before,
  .deep-caustics.is-pulsing::after {
    animation: none;
  }

  .deep-caustics {
    opacity: 0.16;
  }

  .particle {
    opacity: 0.3;
  }

  .gauge-buoy {
    transform: translateY(-100%);
  }

  .deep-horizon {
    transform: none;
  }

  .login-page.is-logging-in .login-deep,
  .login-page.is-logging-in .deep-horizon,
  .login-page.is-logging-in .login-card {
    transform: none;
  }
}

/* ==================== 窄屏 ==================== */
@media (max-width: 992px) {
  .login-page {
    grid-template-columns: minmax(0, 1fr);
    grid-template-rows: auto 1fr;
  }

  /* 品牌面收成紧凑头部：先移除纹理、标尺、水面与粒子，再让出表单空间 */
  .login-deep {
    min-height: 148px;
    padding: var(--app-space-5) var(--app-space-4);
  }

  .deep-copy {
    position: static;
    max-width: none;
  }

  .deep-basin,
  .deep-gauge,
  .deep-horizon,
  .deep-caustics,
  .deep-particles,
  .deep-water-trail {
    display: none;
  }

  .deep-title {
    font-size: var(--app-font-headline);
  }

  .deep-desc {
    margin-top: var(--app-space-1);
  }

  .deep-network {
    position: static;
    margin-top: var(--app-space-4);
    align-self: flex-start;
  }

  .login-panel {
    align-items: flex-start;
    padding: var(--app-space-6) var(--app-space-4);
  }
}

@media (max-width: 400px) {
  .login-card {
    padding: var(--app-space-6) var(--app-space-5);
  }

  .preset-pill {
    flex: 1 1 auto;
  }
}
</style>
