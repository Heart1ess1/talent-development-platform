<script setup lang="ts">
import {onMounted,ref} from 'vue'
import {useRouter} from 'vue-router'
import {Download,Search,View} from '@element-plus/icons-vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import ManagedFilePreview from '@/components/ManagedFilePreview.vue'
import {api,type Envelope} from '@/api'
import {formatCourseDate,formatFileSize} from '@/utils/course'

const router=useRouter()
const rows=ref<any[]>([]),loading=ref(false),keyword=ref(''),page=ref(1),size=ref(20),total=ref(0)
const previewOpen=ref(false),previewFile=ref<any>(null)

async function load(){
  loading.value=true
  try{
    const result=(await api.get<any,Envelope<{records:any[];total:number}>>(`/managed-files/available`,{params:{keyword:keyword.value||undefined,page:page.value,size:size.value}})).data
    rows.value=result.records
    total.value=result.total
  }finally{loading.value=false}
}
function search(){page.value=1;void load()}
function preview(row:any){previewFile.value=row;previewOpen.value=true}
async function download(row:any){
  let reason=''
  if(row.requires_approval){
    const result=await ElMessageBox.prompt('请填写下载用途，便于培训管理员审批','申请下载文件',{inputPlaceholder:'例如：备课参考',confirmButtonText:'提交申请',cancelButtonText:'取消'}).catch(()=>null)
    if(!result)return
    reason=result.value||''
  }
  const request=(await api.post<any,Envelope<{id:number;status:string}>>(`/managed-files/${row.id}/download-requests`,{reason})).data
  if(request.status==='PENDING'){
    ElMessage.success('已提交下载审批，请等待培训管理员处理')
    router.push('/files/my-requests')
    return
  }
  const token=(await api.post<any,Envelope<{token:string}>>(`/managed-files/download-requests/${request.id}/token`)).data
  router.push(`/files/download/${token.token}`)
}
onMounted(load)
</script>

<template>
  <div class="file-page">
    <header class="file-head">
      <div><span>资源共享 · 文件中心</span><h1>文件中心</h1><p>查看权限范围内的文件，下载需按文件要求提交申请。</p></div>
      <el-button @click="router.push('/files/my-requests')">我的下载申请</el-button>
    </header>
    <section class="file-workspace">
      <div class="toolbar">
        <el-input v-model="keyword" clearable :prefix-icon="Search" placeholder="搜索文件名、分类或说明" @keyup.enter="search" @clear="search"/>
        <el-button type="primary" @click="search">搜索</el-button>
      </div>
      <el-table :data="rows" v-loading="loading" row-key="id" empty-text="暂无可查看的文件">
        <el-table-column label="文件" min-width="280">
          <template #default="s">
            <div class="file-name">
              <strong>{{s.row.original_name}}</strong>
              <small>{{s.row.category||'未分类'}} · {{formatFileSize(s.row.size)}} · {{s.row.uploader_name}} · {{formatCourseDate(s.row.created_at)}}</small>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="下载方式" width="120" align="center">
          <template #default="s"><el-tag :type="s.row.requires_approval?'warning':'success'" effect="plain">{{s.row.requires_approval?'需审批':'可直接下载'}}</el-tag></template>
        </el-table-column>
        <el-table-column label="操作" width="180">
          <template #default="s">
            <el-button link :icon="View" :disabled="!s.row.previewable" @click="preview(s.row)">预览</el-button>
            <el-button link type="primary" :icon="Download" @click="download(s.row)">下载</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager"><el-pagination v-model:current-page="page" v-model:page-size="size" :total="total" :page-sizes="[20,50,100]" layout="total, sizes, prev, pager, next" @current-change="load" @size-change="search"/></div>
    </section>
    <ManagedFilePreview v-model="previewOpen" :file="previewFile"/>
  </div>
</template>

<style scoped>
.file-page{padding:24px}.file-head{display:flex;align-items:flex-start;justify-content:space-between;gap:16px;margin-bottom:18px}.file-head span{color:var(--app-primary);font-size:14px}.file-head h1{margin:6px 0;color:#313131}.file-head p{margin:0;color:#868686}.file-workspace{padding:18px;border:1px solid #e9e9e9;border-radius:12px;background:#fff}.toolbar{display:flex;gap:12px;margin-bottom:14px}.toolbar .el-input{max-width:360px}.file-name{display:flex;flex-direction:column;gap:5px;min-width:0}.file-name strong,.file-name small{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.file-name strong{color:#3f3f3f}.file-name small{color:#959595}.pager{display:flex;justify-content:flex-end;margin-top:14px}@media(max-width:800px){.file-page{padding:14px}.file-head{flex-direction:column}.toolbar{flex-direction:column}.toolbar .el-input{max-width:none}}
</style>
