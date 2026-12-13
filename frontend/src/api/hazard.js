import request from './request'

export function listHazards(params) {
  return request.get('/hazards', { params })
}

export function getHazard(id) {
  return request.get(`/hazards/${id}`)
}

export function createHazard(data) {
  return request.post('/hazards', data)
}

// data: { processStatus: '处理中'|'已处理', result }，目标为已处理时 result 必填
export function processHazard(id, data) {
  return request.put(`/hazards/${id}/process`, data)
}

export function assignHazard(id, data) {
  return request.post(`/hazards/${id}/assign`, data)
}

export function submitHazard(id, data) {
  return request.post(`/hazards/${id}/submit`, data)
}

export function recheckHazard(id, data) {
  return request.post(`/hazards/${id}/recheck`, data)
}

/** 逻辑作废隐患记录（必须传 { reason }） */
export function voidHazard(id, data) {
  return request.post(`/hazards/${id}/void`, data)
}
