<script setup>
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { Close } from '@element-plus/icons-vue'
import { useMediaQuery } from '@/composables/useMediaQuery'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  title: { type: String, default: '' },
  subtitle: { type: String, default: '' },
  badge: { type: String, default: '' },
  badgeTone: { type: String, default: 'neutral' }, // success | attention | danger | info | teal | neutral
  loading: { type: Boolean, default: false },
  width: { type: String, default: '400px' },
})

const emit = defineEmits(['update:modelValue', 'close'])

const isOverlay = useMediaQuery('(max-width: 1199px)')
const panelRef = ref(null)
let previouslyFocused = null

function handleClose() {
  emit('update:modelValue', false)
  emit('close')
}

function onKeydown(event) {
  if (event.key === 'Escape' && props.modelValue) {
    event.stopPropagation()
    handleClose()
  }
}

watch(
  () => props.modelValue,
  async (open) => {
    if (open) {
      previouslyFocused = document.activeElement instanceof HTMLElement ? document.activeElement : null
      window.addEventListener('keydown', onKeydown)
      await nextTick()
      requestAnimationFrame(() => {
        panelRef.value?.focus?.({ preventScroll: true })
      })
    } else {
      window.removeEventListener('keydown', onKeydown)
      if (previouslyFocused && typeof previouslyFocused.focus === 'function') {
        previouslyFocused.focus({ preventScroll: true })
      }
      previouslyFocused = null
    }
  },
)

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <!-- 宽屏：嵌入式右侧上下文检查面板；<1200px：自动切换为抽屉覆盖层，避免挤压主画布 -->
  <template v-if="!isOverlay">
    <aside
      v-if="modelValue"
      ref="panelRef"
      class="atlas-inspector"
      :style="{ '--inspector-w': width }"
      tabindex="-1"
      role="complementary"
      :aria-label="title || '对象检查器'"
    >
      <header class="inspector-header">
        <div class="inspector-title-wrap">
          <div class="inspector-title-row">
            <h3 class="inspector-title">{{ title }}</h3>
            <span v-if="badge" class="atlas-pill" :class="`atlas-pill--${badgeTone}`">
              <i class="atlas-pill-dot" aria-hidden="true" />
              {{ badge }}
            </span>
          </div>
          <p v-if="subtitle" class="inspector-subtitle">{{ subtitle }}</p>
        </div>
        <div class="inspector-header-actions">
          <slot name="header-extra" />
          <button
            type="button"
            class="inspector-close"
            aria-label="关闭检查面板"
            title="关闭 (Esc)"
            @click="handleClose"
          >
            <el-icon><Close /></el-icon>
          </button>
        </div>
      </header>

      <div v-loading="loading" class="inspector-body">
        <slot />
      </div>

      <footer v-if="$slots.footer" class="inspector-footer">
        <slot name="footer" />
      </footer>
    </aside>
  </template>

  <el-drawer
    v-else
    :model-value="modelValue"
    direction="rtl"
    size="min(420px, 92vw)"
    :with-header="false"
    class="atlas-inspector-drawer"
    @close="handleClose"
  >
    <div class="atlas-inspector atlas-inspector--in-drawer" role="complementary" :aria-label="title || '对象检查器'">
      <header class="inspector-header">
        <div class="inspector-title-wrap">
          <div class="inspector-title-row">
            <h3 class="inspector-title">{{ title }}</h3>
            <span v-if="badge" class="atlas-pill" :class="`atlas-pill--${badgeTone}`">
              <i class="atlas-pill-dot" aria-hidden="true" />
              {{ badge }}
            </span>
          </div>
          <p v-if="subtitle" class="inspector-subtitle">{{ subtitle }}</p>
        </div>
        <div class="inspector-header-actions">
          <slot name="header-extra" />
          <button
            type="button"
            class="inspector-close"
            aria-label="关闭检查面板"
            @click="handleClose"
          >
            <el-icon><Close /></el-icon>
          </button>
        </div>
      </header>

      <div v-loading="loading" class="inspector-body">
        <slot />
      </div>

      <footer v-if="$slots.footer" class="inspector-footer">
        <slot name="footer" />
      </footer>
    </div>
  </el-drawer>
</template>

<style scoped>
.atlas-inspector {
  width: var(--inspector-w, var(--atlas-inspector-width));
  flex: 0 0 auto;
  position: sticky;
  top: -16px;
  align-self: flex-start;
  display: flex;
  flex-direction: column;
  height: calc(100vh - var(--atlas-context-height));
  margin: -16px -16px -16px 16px;
  background: var(--paper-surface);
  border-left: 1px solid var(--contour-line);
  border-radius: 0;
  box-shadow: none;
  min-width: 0;
  overflow: hidden;
  outline: none;
  z-index: 12;
  contain: layout style;
}

.atlas-inspector--in-drawer {
  position: static;
  width: 100%;
  height: 100%;
  margin: 0;
  border-left: 0;
  border-radius: 0;
  box-shadow: none;
}

.inspector-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--app-space-3);
  padding: var(--app-space-4) var(--app-space-4) var(--app-space-3);
  border-bottom: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
  flex-shrink: 0;
}

.inspector-title-wrap {
  min-width: 0;
  flex: 1;
}

.inspector-title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--app-space-2);
}

.inspector-title {
  margin: 0;
  font-size: var(--app-font-section);
  font-weight: 600;
  color: var(--atlas-ink);
  line-height: 1.35;
}

.inspector-subtitle {
  margin: 4px 0 0;
  font-size: var(--app-font-caption);
  color: var(--atlas-ink-muted);
  overflow-wrap: anywhere;
}

.inspector-header-actions {
  display: flex;
  align-items: center;
  gap: var(--app-space-1);
  flex-shrink: 0;
}

.inspector-close {
  width: 28px;
  height: 28px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 1px solid transparent;
  border-radius: var(--app-radius-sm);
  background: transparent;
  color: var(--atlas-ink-muted);
  cursor: pointer;
  transition: background-color var(--app-duration-fast) var(--app-ease), color var(--app-duration-fast) var(--app-ease);
}

.inspector-close:hover {
  background: var(--water-mist);
  color: var(--atlas-ink);
}

.inspector-body {
  flex: 1 1 auto;
  overflow-y: auto;
  padding: var(--app-space-4);
  min-height: 0;
}

.inspector-footer {
  display: flex;
  justify-content: flex-end;
  gap: var(--app-space-2);
  padding: var(--app-space-3) var(--app-space-4);
  border-top: 1px solid var(--contour-line-light);
  background: var(--paper-subtle);
  flex-shrink: 0;
}

@media (max-width: 1360px) {
  .atlas-inspector:not(.atlas-inspector--in-drawer) {
    width: 360px;
  }
}
</style>

<style>
.atlas-inspector-drawer .el-drawer__body {
  padding: 0;
  overflow: hidden;
}
</style>
