import request from './request'

/**
 * 获取角色驱动的个人工作台待办汇总（GET /workbench/todos）。
 * ADMIN/MANAGER 返回 managerSummary；INSPECTOR 返回 inspectorSummary。
 */
export function getWorkbenchTodos() {
  return request.get('/workbench/todos')
}
