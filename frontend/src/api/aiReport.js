import request from './request'

// 生成运行分析报告（query 参数：reservoirId、reportType：日报/周报/月报）
// 未配置 AI Key 时后端降级生成本地基础报告
export function generateAiReport(params) {
  return request.post('/ai/reports', null, { params })
}

// 报告分页查询（query 参数：reservoirId 必填）
export function listAiReports(params) {
  return request.get('/ai/reports', { params })
}

// 智能问答（query 参数：reservoirId、question ≤200 字）；AI 不可用时返回本地基础提示
export function aiChat(params) {
  return request.post('/ai/chat', null, { params })
}
