<script setup>
import { ElMessage } from 'element-plus'
import { Plus, Delete } from '@element-plus/icons-vue'
import { useImageUpload } from '@/composables/useImageUpload'
import { deleteFile, updateCaption } from '@/api/file'

const props = defineProps({
  modelValue: { type: Array, default: () => [] },
  max: { type: Number, default: 6 },
})
const emit = defineEmits(['update:modelValue'])
const { uploading, upload } = useImageUpload()

async function onChange(uploadFile) {
  if (props.modelValue.length >= props.max) {
    ElMessage.warning(`最多 ${props.max} 张图片`)
    return
  }
  try {
    const item = await upload(uploadFile.raw)
    emit('update:modelValue', [...props.modelValue, item])
  } catch (error) {
    ElMessage.error(error.message || '上传失败')
  }
}

async function remove(index) {
  const item = props.modelValue[index]
  try {
    if (item.fileId) await deleteFile(item.fileId)
  } catch {
    // 文件已被手工删除时也允许从表单移除
  }
  emit('update:modelValue', props.modelValue.filter((_, i) => i !== index))
}

async function saveCaption(item) {
  if (!item.fileId) return
  try {
    await updateCaption(item.fileId, item.caption || '')
  } catch {
    ElMessage.warning('图片说明保存失败')
  }
}
</script>

<template>
  <div class="image-uploader">
    <div v-if="modelValue.length" class="image-list">
      <div v-for="(item, index) in modelValue" :key="item.fileId || index" class="image-item">
        <el-image :src="item.url" fit="cover" class="image-thumb">
          <template #error><div class="image-broken">图片失效</div></template>
        </el-image>
        <el-input v-model="item.caption" size="small" placeholder="这张图拍的是什么"
                  maxlength="200" @blur="saveCaption(item)" />
        <el-button size="small" :icon="Delete" @click="remove(index)" />
      </div>
    </div>
    <el-upload :auto-upload="false" :show-file-list="false"
               accept="image/jpeg,image/png" :on-change="onChange">
      <el-button :icon="Plus" :loading="uploading">添加图片</el-button>
    </el-upload>
    <div class="image-hint">最多 {{ max }} 张；手机照片自动按方向转正并压缩</div>
  </div>
</template>

<style scoped>
.image-uploader { display: flex; flex-wrap: wrap; align-items: flex-start; gap: var(--app-space-3); }
.image-list { display: flex; flex-wrap: wrap; gap: var(--app-space-3); }
.image-item { display: flex; flex-direction: column; gap: 4px; width: 132px; }
.image-thumb { width: 132px; height: 96px; border: 1px solid var(--el-border-color); border-radius: var(--app-radius-sm); }
.image-broken { display: grid; place-items: center; height: 100%; color: var(--el-text-color-secondary); font-size: 12px; }
.image-hint { align-self: center; color: var(--el-text-color-secondary); font-size: 12px; }
</style>
