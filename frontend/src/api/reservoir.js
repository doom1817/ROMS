import request from './request'

export function listReservoirs(params) {
  return request.get('/reservoirs', { params })
}

// 下拉专用接口：不分页，仅 {id, reservoirName}
export function getReservoirOptions() {
  return request.get('/reservoirs/options')
}

// 完整列表第一页（含阈值字段），用于监测页超阈值标红
export async function listReservoirOptions() {
  const page = await listReservoirs({ current: 1, size: 100 })
  return page.records
}

export function getReservoir(id) {
  return request.get(`/reservoirs/${id}`)
}

export function createReservoir(data) {
  return request.post('/reservoirs', data)
}

export function updateReservoir(id, data) {
  return request.put(`/reservoirs/${id}`, data)
}

export function deleteReservoir(id) {
  return request.delete(`/reservoirs/${id}`)
}
