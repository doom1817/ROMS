<script setup>
import { computed } from 'vue'
import { TREND_RISK_LEVEL_TAG, TREND_RISK_LEVEL_TEXT } from '@/constants/dict'

const props = defineProps({
  reservoir: { type: Object, required: true },
  latestMonitor: { type: Object, default: null },
  trendHint: { type: Object, default: null },
  zoneCounts: {
    type: Object,
    default: () => ({}),
  },
  activeZone: { type: String, default: '' },
  unprocessedWarningCount: { type: Number, default: 0 },
})

const emit = defineEmits(['select-zone', 'select-water', 'select-forecast', 'select-warning'])

// 四大工程分区：标签统一置于顶部开放标注带（y=28），通过细引线连接工程热点，数学上杜绝文字与剖面线重叠
const ZONES = [
  {
    id: '库岸边坡',
    badgeX: 174,
    badgeW: 102,
    pinX: 138,
    pinY: 196,
    elbowX: 174,
    elbowY: 162,
    hitPath: 'M 92 146 Q 134 156 172 226 L 208 272 L 92 272 Z',
  },
  {
    id: '坝体坝坡',
    badgeX: 396,
    badgeW: 102,
    pinX: 410,
    pinY: 148,
    elbowX: 396,
    elbowY: 100,
    hitPath: 'M 336 272 L 382 104 L 444 104 L 516 272 Z',
  },
  {
    id: '泄水建筑物',
    badgeX: 558,
    badgeW: 110,
    pinX: 522,
    pinY: 186,
    elbowX: 558,
    elbowY: 148,
    hitPath: 'M 444 114 L 584 236 L 584 272 L 502 272 L 444 156 Z',
  },
  {
    id: '周边排水通道',
    badgeX: 718,
    badgeW: 118,
    pinX: 686,
    pinY: 254,
    elbowX: 718,
    elbowY: 214,
    hitPath: 'M 588 238 L 786 238 L 786 278 L 588 278 Z',
  },
]

// 高程标尺绘图范围（与顶部标注带留出 46px 净空）
const RULER_TOP = 104
const RULER_BOTTOM = 266

const scaleBounds = computed(() => {
  const vals = [
    props.reservoir?.normalWaterLevel,
    props.reservoir?.warningWaterLevel,
    props.reservoir?.guaranteeWaterLevel,
    props.latestMonitor?.waterLevel,
    props.trendHint?.estimable ? props.trendHint.forecastWaterLevel : null,
    props.trendHint?.estimable ? props.trendHint.intervalUpper : null,
  ]
    .map((v) => (v != null ? Number(v) : null))
    .filter((v) => v != null && Number.isFinite(v))

  if (!vals.length) return { min: 0, max: 100 }
  const rawMax = Math.max(...vals)
  const rawMin = Math.min(...vals)
  const span = Math.max(rawMax - rawMin, rawMax * 0.14, 4)
  const min = Math.max(0, Math.floor((rawMin - span * 0.55) * 10) / 10)
  const max = Math.ceil((rawMax + span * 0.25) * 10) / 10
  return { min, max: max > min ? max : min + 10 }
})

function levelToY(level) {
  if (level == null || !Number.isFinite(Number(level))) return null
  const { min, max } = scaleBounds.value
  const ratio = Math.max(0, Math.min(1, (Number(level) - min) / (max - min)))
  return Number((RULER_BOTTOM - ratio * (RULER_BOTTOM - RULER_TOP)).toFixed(1))
}

const normalY = computed(() => levelToY(props.reservoir?.normalWaterLevel))
const warningY = computed(() => levelToY(props.reservoir?.warningWaterLevel))
const guaranteeY = computed(() => levelToY(props.reservoir?.guaranteeWaterLevel))
const currentWaterY = computed(() => levelToY(props.latestMonitor?.waterLevel) ?? 186)

const forecastY = computed(() =>
  props.trendHint?.estimable ? levelToY(props.trendHint.forecastWaterLevel) : null,
)
const forecastUpperY = computed(() =>
  props.trendHint?.estimable ? levelToY(props.trendHint.intervalUpper) : null,
)
const forecastLowerY = computed(() =>
  props.trendHint?.estimable ? levelToY(props.trendHint.intervalLower) : null,
)

// 根据实测水位高度计算大坝上游斜坡（336,272 -> 382,104）上的准确交点 X，让水面严丝合缝贴合坝坡
const waterRightX = computed(() => {
  const t = (272 - currentWaterY.value) / (272 - 104)
  const clamped = Math.max(0, Math.min(1, t))
  return Number((336 + clamped * (382 - 336)).toFixed(1))
})

// 水位卡片安放在水体开阔中心区，始终位于水面下方且不压底线
const waterCalloutY = computed(() => {
  const ideal = currentWaterY.value + 28
  return Math.max(134, Math.min(242, ideal))
})

const waterState = computed(() => {
  const cur = props.latestMonitor?.waterLevel
  if (cur == null) return { label: '暂无实测水位', tone: 'neutral' }
  const guar = props.reservoir?.guaranteeWaterLevel
  const warn = props.reservoir?.warningWaterLevel
  if (guar != null && cur >= guar) return { label: '超保证水位', tone: 'danger' }
  if (warn != null && cur >= warn) return { label: '超警戒水位', tone: 'attention' }
  return { label: '水位正常', tone: 'success' }
})

const rulerTicks = computed(() => {
  const { min, max } = scaleBounds.value
  const steps = 4
  const arr = []
  for (let i = 0; i <= steps; i++) {
    const val = min + ((max - min) * i) / steps
    arr.push({
      val: val.toFixed(1),
      y: levelToY(val),
    })
  }
  return arr
})

const trendBadgeText = computed(() => {
  if (!props.trendHint?.estimable) return ''
  return TREND_RISK_LEVEL_TEXT[props.trendHint.riskLevel] || ''
})

const trendBadgeTone = computed(() => {
  const tag = TREND_RISK_LEVEL_TAG[props.trendHint?.riskLevel]
  if (tag === 'danger') return 'danger'
  if (tag === 'warning') return 'attention'
  return 'info'
})

function onZoneKey(zoneId, event) {
  if (event.key === 'Enter' || event.key === ' ') {
    event.preventDefault()
    emit('select-zone', zoneId)
  }
}
</script>

<template>
  <section class="dam-diagram" aria-label="水库工程结构示意图">
    <header class="diagram-head">
      <div class="diagram-title-wrap">
        <h2 class="diagram-title">{{ reservoir.reservoirName }}</h2>
        <span class="diagram-schematic-badge">剖面示意</span>
        <span class="atlas-pill" :class="`atlas-pill--${waterState.tone}`">
          {{ waterState.label }}
        </span>
      </div>
      <div class="diagram-head-right">
        <button
          v-if="unprocessedWarningCount > 0"
          type="button"
          class="diagram-alert-pill"
          @click="emit('select-warning')"
        >
          <span class="alert-tri" aria-hidden="true" />
          <span>待处置预警 <b class="cell-numeric">{{ unprocessedWarningCount }}</b></span>
        </button>
        <span v-if="reservoir.designedCapacity != null" class="diagram-cap cell-numeric">
          总库容 {{ reservoir.designedCapacity }} 万m³
        </span>
      </div>
    </header>

    <!-- 独立清晰的水位特征值图例带（与剖面线条颜色/线型一一对应，彻底避免线条上堆字） -->
    <div class="level-legend-bar" aria-label="水位特征值图例">
      <span class="lvl-chip">
        <i class="lvl-swatch lvl-swatch--water" />
        实测水位 <b class="cell-numeric">{{ latestMonitor?.waterLevel != null ? `${latestMonitor.waterLevel} m` : '暂无' }}</b>
      </span>
      <span v-if="reservoir.normalWaterLevel != null" class="lvl-chip">
        <i class="lvl-swatch lvl-swatch--normal" />
        正常蓄水 <b class="cell-numeric">{{ reservoir.normalWaterLevel }} m</b>
      </span>
      <span v-if="reservoir.warningWaterLevel != null" class="lvl-chip">
        <i class="lvl-swatch lvl-swatch--warn" />
        警戒水位 <b class="cell-numeric">{{ reservoir.warningWaterLevel }} m</b>
      </span>
      <span v-if="reservoir.guaranteeWaterLevel != null" class="lvl-chip">
        <i class="lvl-swatch lvl-swatch--guar" />
        保证水位 <b class="cell-numeric">{{ reservoir.guaranteeWaterLevel }} m</b>
      </span>
      <button
        v-if="trendHint?.estimable"
        type="button"
        class="lvl-chip lvl-chip--interactive"
        @click="emit('select-forecast')"
      >
        <i class="lvl-swatch lvl-swatch--forecast" />
        6h 外推 <b class="cell-numeric">{{ trendHint.forecastWaterLevel }} m</b>
      </button>
    </div>

    <div class="diagram-canvas-wrap">
      <svg
        class="diagram-svg"
        viewBox="0 0 820 338"
        role="img"
        :aria-label="`${reservoir.reservoirName} 工程剖面结构示意图与水位高程标尺`"
      >
        <defs>
          <!-- 水体冷青工程渐变 -->
          <linearGradient id="atlas-water-grad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="#2E746B" stop-opacity="0.24" />
            <stop offset="55%" stop-color="#2E746B" stop-opacity="0.12" />
            <stop offset="100%" stop-color="#1F3D34" stop-opacity="0.06" />
          </linearGradient>

          <!-- 混凝土/土石大坝斜线剖面阴影纹理 -->
          <pattern id="atlas-dam-hatch" width="8" height="8" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
            <line x1="0" y1="0" x2="0" y2="8" stroke="#1F3D34" stroke-width="0.7" stroke-opacity="0.13" />
          </pattern>

          <!-- 库岸山坡冷石灰底纹 -->
          <linearGradient id="atlas-hill-grad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="#E6ECEA" />
            <stop offset="100%" stop-color="#D7DFDC" />
          </linearGradient>

          <!-- 基岩地质层底纹 -->
          <linearGradient id="atlas-bedrock-grad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="#EAEEEC" />
            <stop offset="100%" stop-color="#DFE5E2" />
          </linearGradient>
        </defs>

        <!-- 1. 细腻水平等高基准线（仅在库区背景轻描） -->
        <g stroke="#DCE0D6" stroke-width="0.75" fill="none">
          <line v-for="t in rulerTicks" :key="t.val" x1="92" :y1="t.y" x2="788" :y2="t.y" stroke-dasharray="2 5" />
        </g>

        <!-- 2. 左侧高程标尺（x = 88） -->
        <g class="svg-ruler">
          <text x="86" y="88" text-anchor="end" fill="#58665E" font-size="10.5" font-weight="600">高程 (m)</text>
          <line x1="88" :y1="RULER_TOP - 6" x2="88" :y2="RULER_BOTTOM + 6" stroke="#8C9990" stroke-width="1.2" />
          <g v-for="t in rulerTicks" :key="t.val">
            <line x1="82" :y1="t.y" x2="88" :y2="t.y" stroke="#8C9990" stroke-width="1" />
            <text x="77" :y="t.y + 3.5" text-anchor="end" fill="#58665E" font-size="10.5" class="svg-num">
              {{ t.val }}
            </text>
          </g>
        </g>

        <!-- 3. 库区水体（点击进入水情观测） -->
        <g
          class="svg-water-group"
          role="button"
          tabindex="0"
          :aria-label="`当前库区实测水位 ${latestMonitor?.waterLevel ?? '暂无'} 米，点击前往水情观测`"
          @click="emit('select-water')"
          @keydown.enter.prevent="emit('select-water')"
          @keydown.space.prevent="emit('select-water')"
        >
          <path
            :d="`M 92 ${currentWaterY} L ${waterRightX} ${currentWaterY} L 336 272 L 92 272 Z`"
            fill="url(#atlas-water-grad)"
          />
          <!-- 精致水平水面纹路 -->
          <line x1="92" :y1="currentWaterY" :x2="waterRightX" :y2="currentWaterY" stroke="#2E746B" stroke-width="2" />
          <line x1="196" :y1="currentWaterY + 9" x2="292" :y2="currentWaterY + 9" stroke="#2E746B" stroke-width="0.9" stroke-opacity="0.38" />
          <line x1="214" :y1="currentWaterY + 17" x2="274" :y2="currentWaterY + 17" stroke="#2E746B" stroke-width="0.8" stroke-opacity="0.25" />

          <!-- 高程尺实测水位指针 -->
          <polygon :points="`88,${currentWaterY} 96,${currentWaterY - 4} 96,${currentWaterY + 4}`" fill="#2E746B" />
        </g>

        <!-- 4. 三级水位控制线（仅优雅细线 + 左侧标尺指针，数值已收归顶部图例带，绝不堆字） -->
        <g v-if="normalY != null">
          <line x1="92" :y1="normalY" x2="364" :y2="normalY" stroke="#3B6E53" stroke-width="1.2" stroke-dasharray="2 4" />
          <circle cx="88" :cy="normalY" r="2.8" fill="#3B6E53" />
        </g>
        <g v-if="warningY != null">
          <line x1="92" :y1="warningY" x2="372" :y2="warningY" stroke="#AD6D2B" stroke-width="1.5" stroke-dasharray="6 4" />
          <circle cx="88" :cy="warningY" r="3.2" fill="#AD6D2B" />
        </g>
        <g v-if="guaranteeY != null">
          <line x1="92" :y1="guaranteeY" x2="376" :y2="guaranteeY" stroke="#B3433D" stroke-width="1.6" />
          <circle cx="88" :cy="guaranteeY" r="3.2" fill="#B3433D" />
        </g>

        <!-- 实测水位铭牌置于控制线图层之上，不透明纸面底色干净遮盖背后细线 -->
        <g
          class="svg-water-group"
          :transform="`translate(206, ${waterCalloutY})`"
          @click="emit('select-water')"
        >
          <rect x="0" y="-12" width="114" height="24" rx="3" fill="#FFFFFF" stroke="#2E746B" stroke-width="1" />
          <circle cx="14" cy="0" r="3" fill="#2E746B" />
          <text x="23" y="4" fill="#13201C" font-size="11" font-weight="600" class="svg-num">
            {{ latestMonitor?.waterLevel != null ? `${latestMonitor.waterLevel} m` : '暂无水位' }}
          </text>
        </g>

        <!-- 5. 6h 趋势外推微带（紧贴坝前水面右侧，简洁不干扰） -->
        <g
          v-if="forecastY != null"
          class="svg-forecast-group"
          role="button"
          tabindex="0"
          :aria-label="`6小时趋势外推水位 ${trendHint.forecastWaterLevel} 米，点击进入观测工作区`"
          @click="emit('select-forecast')"
          @keydown.enter.prevent="emit('select-forecast')"
          @keydown.space.prevent="emit('select-forecast')"
        >
          <rect
            v-if="forecastUpperY != null && forecastLowerY != null"
            x="306"
            :y="Math.min(forecastUpperY, forecastLowerY)"
            width="44"
            :height="Math.max(4, Math.abs(forecastLowerY - forecastUpperY))"
            fill="#AD6D2B"
            fill-opacity="0.18"
            rx="2"
          />
          <line x1="306" :y1="forecastY" x2="352" :y2="forecastY" stroke="#AD6D2B" stroke-width="1.8" stroke-dasharray="3 2" />
        </g>

        <!-- 6. 左侧库岸山体边坡 -->
        <path
          d="M 92 150 Q 128 156 156 202 Q 178 242 212 272 L 92 272 Z"
          fill="url(#atlas-hill-grad)"
          stroke="#9BA69E"
          stroke-width="1.1"
        />
        <path d="M 92 184 Q 124 190 146 226" fill="none" stroke="#B7C0B8" stroke-width="0.9" stroke-dasharray="3 3" />
        <path d="M 92 218 Q 118 224 138 256" fill="none" stroke="#B7C0B8" stroke-width="0.9" stroke-dasharray="3 3" />

        <!-- 7. 大坝主体建筑剖面（含防浪墙、坝顶路面、建筑剖面斜线、阶梯溢洪道与消力池） -->
        <g class="svg-dam-architecture">
          <!-- 主坝体底色 + 建筑斜线纹理 -->
          <path
            d="M 336 272 L 382 104 L 444 104 L 520 272 Z"
            fill="#F0F3F2"
            stroke="#1F3D34"
            stroke-width="1.5"
            stroke-linejoin="round"
          />
          <path
            d="M 336 272 L 382 104 L 444 104 L 520 272 Z"
            fill="url(#atlas-dam-hatch)"
          />
          <!-- 坝顶防浪墙与检修通道 -->
          <rect x="380" y="96" width="12" height="8" rx="1" fill="#1F3D34" />
          <line x1="382" y1="104" x2="444" y2="104" stroke="#1F3D34" stroke-width="2.4" />
          <!-- 坝体内部排水廊道示意 -->
          <path d="M 402 224 A 9 9 0 0 1 420 224 L 420 242 L 402 242 Z" fill="#FFFFFF" stroke="#1F3D34" stroke-width="1" />

          <!-- 泄水建筑物（溢洪道闸墩 + 弧形闸门 + 阶梯泄槽 + 消力池） -->
          <path
            d="M 444 126 L 468 126 L 542 232 L 584 232 L 584 272 L 516 272 Z"
            fill="#E3EAE9"
            stroke="#4C6B7F"
            stroke-width="1.2"
            stroke-linejoin="round"
          />
          <!-- 泄槽流水细线 -->
          <path
            d="M 466 130 L 540 235 L 584 235"
            fill="none"
            stroke="#2E746B"
            stroke-width="1.6"
            stroke-opacity="0.7"
          />
          <!-- 弧形闸门与启闭结构示意 -->
          <rect x="444" y="106" width="22" height="20" rx="2" fill="#FFFFFF" stroke="#4C6B7F" stroke-width="1.2" />
          <line x1="450" y1="112" x2="460" y2="112" stroke="#4C6B7F" stroke-width="1.2" />
          <line x1="450" y1="118" x2="460" y2="118" stroke="#4C6B7F" stroke-width="1.2" />
          <!-- 消力池尾坎 -->
          <rect x="578" y="246" width="10" height="26" fill="#D5DACF" stroke="#1F3D34" stroke-width="1" />

          <!-- 下游排水通道与尾水 -->
          <path
            d="M 588 250 L 786 250 L 786 272 L 588 272 Z"
            fill="rgba(57, 125, 115, 0.16)"
            stroke="#2E746B"
            stroke-width="1.1"
          />
          <line x1="612" y1="260" x2="668" y2="260" stroke="#2E746B" stroke-width="1" stroke-opacity="0.45" />
          <line x1="704" y1="262" x2="758" y2="262" stroke="#2E746B" stroke-width="1" stroke-opacity="0.45" />
        </g>

        <!-- 8. 地质基岩底座（干净等高线收底） -->
        <g>
          <path
            d="M 92 272 L 788 272 L 788 318 L 92 318 Z"
            fill="url(#atlas-bedrock-grad)"
            stroke="#C5C9BD"
            stroke-width="1"
          />
          <path d="M 104 290 Q 260 282 420 294 T 776 288" fill="none" stroke="#C8CDC0" stroke-width="1" />
          <path d="M 104 306 Q 290 312 480 302 T 776 308" fill="none" stroke="#C8CDC0" stroke-width="0.9" />
          <text x="776" y="311" text-anchor="end" fill="#7E8B84" font-size="9.5">
            注：结构示意图仅用于四分区现场数据关联，不代表真实工程测绘比例
          </text>
        </g>

        <!-- 9. 四大可交互工程分区：热区高亮 + 建筑细引线 + 顶部独立净空标注带 -->
        <g
          v-for="(zone, zIdx) in ZONES"
          :key="zone.id"
          class="svg-zone"
          :class="{ 'is-active': activeZone === zone.id, 'has-issue': (zoneCounts[zone.id] || 0) > 0 }"
          role="button"
          tabindex="0"
          :aria-label="`工程分区：${zone.id}${zoneCounts[zone.id] ? `，关联异常或事项 ${zoneCounts[zone.id]} 项` : ''}，点击探查详情`"
          @click="emit('select-zone', zone.id)"
          @keydown="onZoneKey(zone.id, $event)"
        >
          <!-- 可点击/悬停工程区域高亮 -->
          <path :d="zone.hitPath" class="svg-zone-hit" />

          <!-- 折线引线（连接顶部净空铭牌与下方热点圆环） -->
          <polyline
            :points="`${zone.badgeX},44 ${zone.elbowX},${zone.elbowY} ${zone.pinX},${zone.pinY}`"
            fill="none"
            class="svg-leader"
          />

          <!-- 工程热点双环标记 -->
          <circle :cx="zone.pinX" :cy="zone.pinY" r="9" class="svg-pin-halo" />
          <circle :cx="zone.pinX" :cy="zone.pinY" r="4.5" class="svg-pin-dot" />

          <!-- 顶部开放标注带内的建筑铭牌 -->
          <g :transform="`translate(${zone.badgeX}, 28)`">
            <rect
              :x="-zone.badgeW / 2"
              y="-13"
              :width="zone.badgeW"
              height="26"
              rx="3"
              class="svg-zone-pill"
            />
            <text
              :x="zoneCounts[zone.id] ? -8 : 0"
              y="4"
              text-anchor="middle"
              font-size="11.5"
              font-weight="600"
              class="svg-zone-text"
            >
              0{{ zIdx + 1 }} {{ zone.id }}
            </text>
            <g v-if="zoneCounts[zone.id]" :transform="`translate(${zone.badgeW / 2 - 14}, 0)`">
              <circle cx="0" cy="0" r="8.5" class="svg-count-bg" />
              <text x="0" y="3.5" text-anchor="middle" font-size="10" font-weight="700" class="svg-count-text svg-num">
                {{ zoneCounts[zone.id] }}
              </text>
            </g>
          </g>
        </g>
      </svg>
    </div>

    <footer class="diagram-foot">
      <div class="zone-legend">
        <button
          v-for="(zone, zIdx) in ZONES"
          :key="zone.id"
          type="button"
          class="zone-chip"
          :class="{ 'is-active': activeZone === zone.id }"
          @click="emit('select-zone', zone.id)"
        >
          <span class="zone-chip-dot" :class="{ 'is-warn': (zoneCounts[zone.id] || 0) > 0 }" />
          <span>0{{ zIdx + 1 }} {{ zone.id }}</span>
          <span v-if="zoneCounts[zone.id]" class="zone-chip-count cell-numeric">{{ zoneCounts[zone.id] }}</span>
        </button>
      </div>
      <div v-if="trendBadgeText" class="diagram-trend-pill">
        <span class="atlas-pill" :class="`atlas-pill--${trendBadgeTone}`">
          <i class="atlas-pill-dot" aria-hidden="true" />
          趋势评估：{{ trendBadgeText }}
        </span>
      </div>
    </footer>
  </section>
</template>

<style scoped>
.dam-diagram {
  display: flex;
  flex-direction: column;
  background: var(--paper-surface);
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-lg);
  overflow: hidden;
}

.diagram-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-3);
  padding: var(--app-space-3) var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.diagram-title-wrap {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-2);
}

.diagram-title {
  margin: 0;
  font-size: var(--app-font-section);
  font-weight: 600;
  color: var(--atlas-ink);
}

.diagram-schematic-badge {
  padding: 2px 8px;
  border-radius: var(--app-radius-sm);
  border: 1px solid var(--contour-line);
  background: var(--paper-surface);
  color: var(--atlas-ink-muted);
  font-size: 11px;
  font-weight: 500;
}

.diagram-head-right {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-3);
}

.diagram-alert-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 10px;
  border: 1px solid rgba(184, 78, 72, 0.36);
  border-radius: var(--app-radius-pill);
  background: var(--status-danger-bg);
  color: var(--status-danger-text);
  font-size: var(--app-font-caption);
  cursor: pointer;
}

.diagram-alert-pill:hover {
  border-color: var(--status-danger);
}

.alert-tri {
  width: 0;
  height: 0;
  border-left: 5px solid transparent;
  border-right: 5px solid transparent;
  border-bottom: 8px solid var(--status-danger);
}

.diagram-cap {
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

/* ---- 水位特征值独立图例带 ---- */
.level-legend-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 16px;
  padding: 8px var(--app-space-4);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-surface);
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
}

.lvl-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.lvl-chip b {
  color: var(--atlas-ink);
  font-weight: 600;
}

.lvl-chip--interactive {
  padding: 2px 8px;
  border: 1px solid rgba(181, 122, 61, 0.35);
  border-radius: var(--app-radius-pill);
  background: var(--status-attention-bg);
  color: var(--status-attention-text);
  font: inherit;
  cursor: pointer;
}

.lvl-chip--interactive b {
  color: var(--status-attention-text);
}

.lvl-swatch {
  display: inline-block;
  width: 14px;
  height: 0;
}

.lvl-swatch--water {
  border-top: 2px solid #2E746B;
}

.lvl-swatch--normal {
  border-top: 1.5px dotted #3B6E53;
}

.lvl-swatch--warn {
  border-top: 1.5px dashed #AD6D2B;
}

.lvl-swatch--guar {
  border-top: 2px solid #B3433D;
}

.lvl-swatch--forecast {
  border-top: 2px dashed #AD6D2B;
}

/* ---- 剖面画布 ---- */
.diagram-canvas-wrap {
  padding: var(--app-space-3) var(--app-space-4);
  background: var(--paper-surface);
}

.diagram-svg {
  display: block;
  width: 100%;
  height: auto;
  max-height: 360px;
  user-select: none;
}

.svg-num {
  font-family: var(--app-font-mono);
  font-variant-numeric: tabular-nums;
}

.svg-water-group,
.svg-forecast-group,
.svg-zone {
  cursor: pointer;
  outline: none;
}

.svg-zone-hit {
  fill: transparent;
  stroke: transparent;
  stroke-width: 1.4;
  transition: fill var(--app-duration-fast) var(--app-ease), stroke var(--app-duration-fast) var(--app-ease);
}

.svg-zone:hover .svg-zone-hit,
.svg-zone:focus-visible .svg-zone-hit {
  fill: rgba(57, 125, 115, 0.12);
  stroke: rgba(41, 72, 61, 0.45);
}

.svg-zone.is-active .svg-zone-hit {
  fill: rgba(57, 125, 115, 0.18);
  stroke: #1F3D34;
  stroke-dasharray: 4 3;
}

.svg-leader {
  stroke: #9AA69E;
  stroke-width: 1;
  stroke-dasharray: 2 2;
  transition: stroke var(--app-duration-fast) var(--app-ease);
}

.svg-zone:hover .svg-leader,
.svg-zone:focus-visible .svg-leader,
.svg-zone.is-active .svg-leader {
  stroke: #1F3D34;
  stroke-width: 1.3;
  stroke-dasharray: none;
}

.svg-pin-halo {
  fill: rgba(41, 72, 61, 0.12);
  stroke: rgba(41, 72, 61, 0.35);
  stroke-width: 1;
}

.svg-zone.has-issue .svg-pin-halo {
  fill: rgba(181, 122, 61, 0.18);
  stroke: rgba(181, 122, 61, 0.5);
}

.svg-zone.is-active .svg-pin-halo {
  fill: rgba(57, 125, 115, 0.24);
  stroke: #2E746B;
}

.svg-pin-dot {
  fill: #1F3D34;
  stroke: #FFFFFF;
  stroke-width: 1.5;
}

.svg-zone.has-issue .svg-pin-dot {
  fill: #AD6D2B;
}

.svg-zone.is-active .svg-pin-dot {
  fill: #2E746B;
}

.svg-zone-pill {
  fill: #FFFFFF;
  stroke: #CBD3CF;
  stroke-width: 1;
  transition: fill var(--app-duration-fast) var(--app-ease), stroke var(--app-duration-fast) var(--app-ease);
}

.svg-zone:hover .svg-zone-pill,
.svg-zone:focus-visible .svg-zone-pill {
  fill: #E4EEEB;
  stroke: #1F3D34;
}

.svg-zone.is-active .svg-zone-pill {
  fill: #1F3D34;
  stroke: #1F3D34;
}

.svg-zone-text {
  fill: #13201C;
}

.svg-zone.is-active .svg-zone-text {
  fill: #FFFFFF;
}

.svg-count-bg {
  fill: #FCF4EA;
  stroke: #AD6D2B;
  stroke-width: 1;
}

.svg-count-text {
  fill: #7D4A14;
}

.svg-zone.is-active .svg-count-bg {
  fill: rgba(255, 255, 255, 0.22);
  stroke: transparent;
}

.svg-zone.is-active .svg-count-text {
  fill: #FFFFFF;
}

/* ---- 底部交互分区快捷切换 ---- */
.diagram-foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--app-space-2);
  padding: var(--app-space-3) var(--app-space-4);
  border-top: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
}

.zone-legend {
  display: flex;
  flex-wrap: wrap;
  gap: var(--app-space-2);
}

.zone-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border: 1px solid var(--contour-line);
  border-radius: var(--app-radius-pill);
  background: var(--paper-surface);
  color: var(--atlas-ink);
  font-size: var(--app-font-caption);
  cursor: pointer;
  transition: border-color var(--app-duration-fast) var(--app-ease), background-color var(--app-duration-fast) var(--app-ease);
}

.zone-chip:hover {
  border-color: var(--basin-green);
}

.zone-chip.is-active {
  background: var(--basin-green);
  border-color: var(--basin-green);
  color: var(--paper-surface);
}

.zone-chip-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--status-normal);
}

.zone-chip-dot.is-warn {
  background: var(--status-attention);
}

.zone-chip.is-active .zone-chip-dot {
  background: var(--paper-surface);
}

.zone-chip-count {
  padding: 0 5px;
  border-radius: var(--app-radius-pill);
  background: var(--status-attention-bg);
  color: var(--status-attention-text);
  font-size: 11px;
  font-weight: 600;
}

.zone-chip.is-active .zone-chip-count {
  background: rgba(250, 249, 244, 0.22);
  color: var(--paper-surface);
}
</style>
