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

// 导入/导出走二进制流或需要带文件名，响应由 request.js 的 Blob 分支直接返回
export function importMonitorData(file) {
  const form = new FormData()
  form.append('file', file)
  return request.post('/monitor-data/import', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export function downloadMonitorTemplate() {
  return request.get('/monitor-data/import-template', { responseType: 'blob' })
}

export function exportMonitorData(params) {
  return request.get('/monitor-data/export', { params, responseType: 'blob' })
}
