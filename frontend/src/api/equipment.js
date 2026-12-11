import request from './request'

export function listEquipment(params) {
  return request.get('/equipment', { params })
}

export function getEquipment(id) {
  return request.get(`/equipment/${id}`)
}

export function createEquipment(data) {
  return request.post('/equipment', data)
}

export function updateEquipment(id, data) {
  return request.put(`/equipment/${id}`, data)
}

export function deleteEquipment(id) {
  return request.delete(`/equipment/${id}`)
}

// ---- 设备维修记录（设备台账子资源）----
// 查询对所有角色开放；登记/删除限 ADMIN/MANAGER，记录不属于该设备按 404

export function listMaintenances(equipmentId, params) {
  return request.get(`/equipment/${equipmentId}/maintenances`, { params })
}

// data: { maintenanceTime?, maintenanceContent, maintenancePerson?, maintenanceCost?, remark? }
// 维修时间不填默认当前时间；登记后后端同步设备最近维护日期（仅当本次更晚时）
export function createMaintenance(equipmentId, data) {
  return request.post(`/equipment/${equipmentId}/maintenances`, data)
}

export function deleteMaintenance(equipmentId, id) {
  return request.delete(`/equipment/${equipmentId}/maintenances/${id}`)
}
