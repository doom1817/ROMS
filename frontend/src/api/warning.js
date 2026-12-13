import request from './request'

export function listWarnings(params) {
  return request.get('/warnings', { params })
}

export function processWarning(id, payload) {
  // P2：payload 含 decision/result/hazardTitle/hazardLevel/version，decision 缺省由后端按已处理路由
  return request.put(`/warnings/${id}/process`, payload)
}

/** 逻辑作废预警记录（必须传 { reason }） */
export function voidWarning(id, data) {
  return request.post(`/warnings/${id}/void`, data)
}
