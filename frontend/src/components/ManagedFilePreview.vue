<script setup lang="ts">
import {onBeforeUnmount,ref,watch} from 'vue'
import {ArrowLeft,ArrowRight} from '@element-plus/icons-vue'
import {ElMessage} from 'element-plus'
import {api,type Envelope} from '@/api'

const props=defineProps<{modelValue:boolean;file:any|null}>()
const emit=defineEmits<{'update:modelValue':[boolean]}>()
const loading=ref(false),pageCount=ref(0),current=ref(1),imageUrl=ref('')

function release(){if(imageUrl.value)URL.revokeObjectURL(imageUrl.value);imageUrl.value=''}
async function loadPage(page:number){
  if(!props.file||page<1||page>pageCount.value)return
  loading.value=true
  try{
    const blob=await api.get<any,Blob>(`/managed-files/${props.file.id}/preview/pages/${page}`,{responseType:'blob'})
    release()
    imageUrl.value=URL.createObjectURL(blob)
    current.value=page
  }finally{loading.value=false}
}
async function open(){
  if(!props.modelValue||!props.file)return
  loading.value=true
  try{
    const info=(await api.get<any,Envelope<{previewable:boolean;pageCount:number}>>(`/managed-files/${props.file.id}/preview/info`)).data
    if(!info.previewable){ElMessage.warning('该文件类型暂不支持在线预览');emit('update:modelValue',false);return}
    pageCount.value=info.pageCount
    await loadPage(1)
  }catch{
    emit('update:modelValue',false)
  }finally{loading.value=false}
}
function close(){emit('update:modelValue',false)}
watch(()=>props.modelValue,value=>{if(value)void open();else{release();pageCount.value=0;current.value=1}})
onBeforeUnmount(release)
</script>

<template>
  <el-dialog :model-value="modelValue" :title="`文件预览 · ${file?.original_name||''}`" width="min(980px, 96vw)" destroy-on-close :close-on-click-modal="false" @close="close">
    <div v-loading="loading" class="file-preview">
      <el-alert title="文件仅供在线查看，如需保存请发起下载申请。" type="info" :closable="false" show-icon/>
      <div v-if="imageUrl" class="preview-stage">
        <img :src="imageUrl" :alt="`第 ${current} 页`" @contextmenu.prevent @dragstart.prevent/>
      </div>
      <div v-else-if="!loading" class="preview-empty">暂无可预览页面</div>
      <div v-if="pageCount>1" class="preview-pager">
        <el-button :icon="ArrowLeft" :disabled="current<=1||loading" @click="loadPage(current-1)">上一页</el-button>
        <span>第 {{current}} / {{pageCount}} 页</span>
        <el-button :icon="ArrowRight" :disabled="current>=pageCount||loading" @click="loadPage(current+1)">下一页</el-button>
      </div>
    </div>
    <template #footer><el-button type="primary" @click="close">关闭</el-button></template>
  </el-dialog>
</template>

<style scoped>
.file-preview{min-height:320px}.preview-stage{display:flex;justify-content:center;margin-top:16px;padding:16px;background:var(--app-primary-soft);user-select:none}.preview-stage img{display:block;max-width:100%;height:auto;box-shadow:0 4px 18px rgba(0,0,0,.16);pointer-events:none}.preview-empty{display:flex;min-height:300px;align-items:center;justify-content:center;color:#949494}.preview-pager{display:flex;align-items:center;justify-content:center;gap:14px;margin-top:14px;color:#6f6f6f}
</style>
