import request from './request'

export function listInspections(params) {
  return request.get('/inspections', { params })
}

/** 按水库与工程分区一次批量查询近期巡检及该分区检查项，消除 N+1 */
export function listInspectionsByZone(params) {
  return request.get('/inspections/by-zone', { params })
}

export function getInspection(id) {
  return request.get(`/inspections/${id}`)
}

export function createInspection(data) {
  return request.post('/inspections', data)
}

export function updateInspection(id, data) {
  return request.put(`/inspections/${id}`, data)
}

export function deleteInspection(id) {
  return request.delete(`/inspections/${id}`)
}

/** 逻辑作废巡检记录（必须传 { reason }） */
export function voidInspection(id, data) {
  return request.post(`/inspections/${id}/void`, data)
}

/** 巡检异常一键转隐患（全部字段可选，留空由后端根据异常检查项自动带出） */
export function transferInspectionToHazard(id, data = {}) {
  return request.post(`/inspections/${id}/transfer-hazard`, data)
}
