import request from './request'

export function listUsers() {
  return request.get('/users')
}

export function listUserOptions() {
  return request.get('/users/options')
}

export function createUser(data) {
  return request.post('/users', data)
}

export function updateUser(id, data) {
  return request.put(`/users/${id}`, data)
}

export function resetPassword(id, newPassword) {
  return request.put(`/users/${id}/password`, { newPassword })
}

export function deleteUser(id) {
  return request.delete(`/users/${id}`)
}

export function listRoles() {
  return request.get('/roles')
}
