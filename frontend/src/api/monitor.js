import request from './request'

export function listMonitorData(params) {
  return request.get('/monitor-data', { params })
}

export function getMonitorStatistics(reservoirId) {
  return request.get('/monitor-data/statistics', { params: { reservoirId } })
}

export function getTrendHint(reservoirId, params = {}) {
  return request.get('/monitor-data/trend-hint', { params: { reservoirId, ...params } })
}

export function createMonitorData(data) {
  return request.post('/monitor-data', data)
}

export function updateMonitorData(id, data) {
  return request.put(`/monitor-data/${id}`, data)
}

export function deleteMonitorData(id) {
  return request.delete(`/monitor-data/${id}`)
}
