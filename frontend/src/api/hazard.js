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
