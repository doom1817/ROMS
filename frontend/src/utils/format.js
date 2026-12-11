// 后端 LocalDateTime 序列化为 ISO 格式（2026-09-17T11:57:17），展示时转为常规格式
export function formatTime(value) {
  if (!value) {
    return ''
  }
  return String(value).replace('T', ' ').slice(0, 19)
}
