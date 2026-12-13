<script setup>
import { useRoute, useRouter } from 'vue-router'

defineProps({
  modes: { type: Array, required: true },
})

const emit = defineEmits(['navigate'])
const route = useRoute()
const router = useRouter()

function go(path) {
  router.push(path)
  emit('navigate', path)
}
</script>

<template>
  <nav class="drawer-nav" aria-label="主导航菜单">
    <div v-for="mode in modes" :key="mode.key" class="drawer-group">
      <div class="drawer-group-title">{{ mode.title }}</div>
      <button
        v-for="item in mode.routes"
        :key="item.path"
        type="button"
        class="drawer-item"
        :class="{ 'is-active': route.path === item.path }"
        @click="go(item.path)"
      >
        <el-icon class="drawer-item-icon"><component :is="item.icon" /></el-icon>
        <span>{{ item.label }}</span>
      </button>
    </div>
  </nav>
</template>

<style scoped>
.drawer-nav {
  padding: var(--app-space-3);
  display: flex;
  flex-direction: column;
  gap: var(--app-space-4);
}

.drawer-group {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.drawer-group-title {
  padding: var(--app-space-1) var(--app-space-3);
  font-size: var(--app-font-micro);
  font-weight: 600;
  color: var(--atlas-rail-text);
  opacity: 0.72;
}

.drawer-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: var(--app-space-2);
  padding: var(--app-space-2) var(--app-space-3);
  border: 0;
  border-radius: var(--app-radius-sm);
  background: transparent;
  color: var(--atlas-rail-text);
  font: inherit;
  font-weight: 500;
  text-align: left;
  cursor: pointer;
  position: relative;
}

.drawer-item:hover {
  background: var(--atlas-rail-hover);
  color: var(--atlas-rail-text-active);
}

.drawer-item.is-active {
  background: var(--atlas-rail-active-bg);
  color: var(--atlas-rail-text-active);
  font-weight: 600;
}

.drawer-item.is-active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 6px;
  bottom: 6px;
  width: 3px;
  border-radius: 0 2px 2px 0;
  background: var(--atlas-rail-accent);
}

.drawer-item-icon {
  font-size: 16px;
}
</style>
