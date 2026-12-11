import request from './request'

// 系统总览统计；startTime/endTime 可选（仅过滤监测数据量，生效范围在响应 monitorStartTime/monitorEndTime 回显）
export function getStatisticsOverview(params) {
  return request.get('/statistics/overview', { params })
}

// 水库趋势统计；reservoirId/startTime/endTime 必填，超过 1000 条返回 400
export function getStatisticsTrend(params) {
  return request.get('/statistics/trend', { params })
}
