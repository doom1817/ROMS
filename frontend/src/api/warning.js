import request from './request'

export function listWarnings(params) {
  return request.get('/warnings', { params })
}

export function processWarning(id, result) {
  return request.put(`/warnings/${id}/process`, { result })
}
