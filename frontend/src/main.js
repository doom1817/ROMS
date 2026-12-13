import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import 'element-plus/dist/index.css'
// 顺序：Watershed Atlas 令牌 -> 全局基础层 -> 页面共享类
import './styles/tokens.css'
import './styles/index.css'
import './styles/page.css'

// Element Plus el-table 在右侧 ObjectInspector 展开缩窄容器时会在同一布局帧内触发 ResizeObserver 循环告警，
// 将回调推迟至下一帧执行即可从根源消除同步布局抖动。
if (typeof window !== 'undefined' && typeof window.ResizeObserver !== 'undefined') {
  const NativeResizeObserver = window.ResizeObserver
  window.ResizeObserver = class DeferredResizeObserver extends NativeResizeObserver {
    constructor(callback) {
      super((entries, observer) => {
        window.requestAnimationFrame(() => callback(entries, observer))
      })
    }
  }
}

import App from './App.vue'
import router from './router'

const app = createApp(App)

for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

app.use(createPinia())
app.use(router)
app.use(ElementPlus, { locale: zhCn })

app.mount('#app')
