<script setup>
import { useRoute } from 'vue-router'

// 导航菜单：宽屏固定在侧栏，窄屏放进抽屉，两处复用同一份分组与同一套配色，
// 避免菜单项、分组与选中态写两遍。分组来自 AdminLayout 的 DOMAIN_GROUPS。
defineProps({
  // [{ domain: 'TELEMETRY', label: '实时测控', items: [{ path, title, icon }] }]
  groups: { type: Array, required: true },
})

const route = useRoute()
</script>

<template>
  <el-menu :default-active="route.path" router class="app-menu">
    <template v-for="group in groups" :key="group.domain">
      <div class="app-menu-group">
        <span class="app-menu-group-en">{{ group.domain }}</span>
        <span class="app-menu-group-cn">{{ group.label }}</span>
      </div>
      <el-menu-item
        v-for="item in group.items"
        :key="item.path"
        :index="item.path"
        class="app-menu-item"
      >
        <el-icon>
          <component :is="item.icon" />
        </el-icon>
        <span>{{ item.title }}</span>
      </el-menu-item>
    </template>
  </el-menu>
</template>

<style scoped>
/* 深色导航是内容区之上的第二中性层，配色从令牌取，不写死色值 */
.app-menu {
  border-right: none;
  background-color: transparent;
  --el-menu-bg-color: transparent;
  --el-menu-text-color: var(--app-aside-text);
  --el-menu-hover-bg-color: var(--app-aside-bg-hover);
  --el-menu-active-color: var(--app-aside-text-active);
  padding: var(--app-space-2) 0;
  flex: 1 1 auto;
  overflow-y: auto;
}

/* 域内分组标签：灰白、英文大写 + 中文、10px/1.5px 字距，低强调（DESIGN.md §5） */
.app-menu-group {
  display: flex;
  align-items: baseline;
  gap: var(--app-space-2);
  padding: var(--app-space-4) var(--app-space-5) var(--app-space-1);
  color: var(--app-nav-300);
  pointer-events: none;
}

.app-menu-group-en {
  font-size: var(--app-font-micro);
  font-weight: 700;
  letter-spacing: 1.5px;
  text-transform: uppercase;
}

.app-menu-group-cn {
  font-size: var(--app-font-micro);
  font-weight: 700;
  letter-spacing: 0.5px;
  color: rgba(159, 184, 183, 0.66);
}

.app-menu-item {
  height: 44px;
  line-height: 44px;
  margin: 2px var(--app-space-3);
  padding: 0 14px !important;
  border: 1px solid transparent;
  border-radius: var(--app-radius-lg);
  transition:
    background-color var(--app-duration) var(--app-ease),
    color var(--app-duration) var(--app-ease),
    border-color var(--app-duration) var(--app-ease);
}

.app-menu-item:hover {
  background-color: rgba(255, 255, 255, 0.06);
  border-color: rgba(255, 255, 255, 0.08);
}

.app-menu-item .el-icon {
  width: 18px;
  margin-right: var(--app-space-2);
  font-size: 17px;
}

/* 当前项：开放端而非实心药丸——左侧 3px 春泉绿 rail + 自左向右淡出的江水青层 +
   白色 semibold 文字 + 极弱文字反射；不铺满整块（DESIGN.md §5） */
.app-menu-item.is-active {
  position: relative;
  background: linear-gradient(90deg, rgba(8, 125, 128, 0.28), transparent 90%);
  border-color: rgba(255, 255, 255, 0.08);
  color: var(--app-aside-text-active);
  font-weight: 600;
  text-shadow: 0 1px 0 rgba(255, 255, 255, 0.18);
}

.app-menu-item.is-active::before {
  content: '';
  position: absolute;
  top: 50%;
  left: 0;
  width: 3px;
  height: 24px;
  transform: translateY(-50%);
  border-radius: 0 2px 2px 0;
  background-color: var(--app-spring);
  box-shadow: 0 0 10px rgba(52, 211, 153, 0.55);
}

.app-menu-item:focus-visible {
  outline: 2px solid var(--el-color-primary-light-3);
  outline-offset: -2px;
}
</style>
