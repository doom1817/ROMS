import { ref } from 'vue'
import { uploadFile } from '@/api/file'

const MAX_SIZE = 5 * 1024 * 1024
const MAX_SIDE = 1600

/** 手机拍照：按 EXIF 方向重绘 + 长边 1600 / JPEG 0.8 压缩，避免上传 3~8MB 原图 */
async function compress(file) {
  let bitmap
  try {
    // from-image 让浏览器按 EXIF Orientation 自动转正，图片不会横躺
    bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' })
  } catch {
    bitmap = await createImageBitmap(file)
  }
  const scale = Math.min(1, MAX_SIDE / Math.max(bitmap.width, bitmap.height))
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(bitmap.width * scale)
  canvas.height = Math.round(bitmap.height * scale)
  canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height)
  bitmap.close?.()

  const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.8))
  if (!blob) {
    throw new Error('图片压缩失败，请重试')
  }
  return new File([blob], file.name.replace(/\.[^.]+$/, '') + '.jpg', { type: 'image/jpeg' })
}

export function useImageUpload() {
  const uploading = ref(false)

  async function upload(rawFile) {
    if (!['image/jpeg', 'image/png'].includes(rawFile.type)) {
      throw new Error('仅支持 JPG / PNG 图片')
    }
    if (rawFile.size > 20 * 1024 * 1024) {
      throw new Error('原图过大，请先选择较小的照片')
    }
    const compressed = await compress(rawFile)
    if (compressed.size > MAX_SIZE) {
      throw new Error('压缩后仍超过 5MB，请换一张照片')
    }
    uploading.value = true
    try {
      const result = await uploadFile(compressed)
      return { fileId: result.fileId, url: result.url, caption: '', available: true }
    } finally {
      uploading.value = false
    }
  }

  return { uploading, upload }
}
