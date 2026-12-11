import request from './request'

/**
 * 操作日志分页查询（P3）。仅 ADMIN / MANAGER 可调用。
 * 业务详情页查某条记录的全过程轨迹时，只需传 targetType + targetId。
 */
export function listLogs(params) {
  return request.get('/logs', { params })
}
