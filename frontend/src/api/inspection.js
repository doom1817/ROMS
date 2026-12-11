import request from './request'

export function listInspections(params) {
  return request.get('/inspections', { params })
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
