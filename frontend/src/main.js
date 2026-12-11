import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import 'element-plus/dist/index.css'
// 顺序：令牌 -> 全局基础层（含 Element Plus 收敛）-> 页面级共享类
import './styles/tokens.css'
import './styles/index.css'
import './styles/page.css'

import App from './App.vue'
import router from './router'

// 水力主按钮反馈（DESIGN §14）：应用级事件助手统一为实心主按钮写入指针坐标，
// 页面不各自绑定 click handler，也不改变按钮尺寸与周围布局。
const RIPPLE_SELECTOR =
  '.el-button--primary:not(.is-link):not(.is-text):not(.is-disabled):not(.is-loading)'

function paintRipple(button, x, y) {
  button.style.setProperty('--hydraulic-x', `${x}px`)
  button.style.setProperty('--hydraulic-y', `${y}px`)
  // 重启动画：先移除再强制回流，避免连续点击时动画不重播
  button.classList.remove('is-hydraulic')
  void button.offsetWidth
  button.classList.add('is-hydraulic')
}

function findPrimaryButton(target) {
  return target instanceof Element ? target.closest(RIPPLE_SELECTOR) : null
}

function installHydraulicRipple() {
  document.addEventListener(
    'pointerdown',
    (event) => {
      const button = findPrimaryButton(event.target)
      if (!button) return
      const rect = button.getBoundingClientRect()
      const x = event.clientX - rect.left
      const y = event.clientY - rect.top
      paintRipple(button, x, y)
    },
    { passive: true },
  )

  // 键盘激活从按钮中心起（Enter / Space）
  document.addEventListener('keydown', (event) => {
    if (event.key !== 'Enter' && event.key !== ' ' && event.key !== 'Spacebar') return
    const button = findPrimaryButton(event.target)
    if (!button) return
    const rect = button.getBoundingClientRect()
    paintRipple(button, rect.width / 2, rect.height / 2)
  })

  document.addEventListener('animationend', (event) => {
    if (event.animationName === 'hydraulic-ripple') {
      event.target.classList?.remove('is-hydraulic')
    }
  })
}

const app = createApp(App)

for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

app.use(createPinia())
app.use(router)
app.use(ElementPlus, { locale: zhCn })

installHydraulicRipple()

app.mount('#app')
