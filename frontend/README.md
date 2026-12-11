# 水库运行管理系统 - 前端

## 技术栈

- Vue 3（组合式 API，JavaScript）
- Vite 6
- Vue Router 4（路由 + 登录守卫）
- Pinia（用户状态，localStorage 持久化）
- Element Plus + Icons（UI 组件，中文语言包）
- ECharts（图表，待接入）
- Axios（统一封装：Bearer token、ApiResponse 解包、401 跳转登录）

## 开发

```bash
npm install
npm run dev
```

开发服务器运行在 `http://localhost:5173`，`/api` 请求代理到 `http://localhost:8080`（后端 context-path 为 `/api`），需要先启动后端。

## 目录结构

```
src/
├── api/          # 接口封装（request.js 为 axios 实例）
├── layout/       # 主布局（侧边菜单 + 顶栏）
├── router/       # 路由与守卫
├── stores/       # Pinia（user：token 与用户信息）
├── styles/       # 全局样式
└── views/        # 页面（login、dashboard 及各业务模块）
```

## 约定

- 后端统一响应 `ApiResponse{code, message, data}`，`request.js` 直接返回 `data`
- 分页参数 `current` / `size`，响应 `PageResult{records, total, current, size}`
- 角色：ADMIN（系统管理员）/ MANAGER（水库管理员）/ INSPECTOR（巡检人员），菜单与路由按 `meta.roles` 控制
