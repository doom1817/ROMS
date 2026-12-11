import request from './request'

export function uploadFile(file) {
  const form = new FormData()
  form.append('file', file)
  return request.post('/files/upload', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export function deleteFile(id) {
  return request.delete(`/files/${id}`)
}

export function updateCaption(id, caption) {
  return request.put(`/files/${id}/caption`, { caption })
}

export function listAttachments(targetType, targetId) {
  return request.get('/files', { params: { targetType, targetId } })
}
