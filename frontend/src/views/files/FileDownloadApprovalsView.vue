<script setup lang="ts">
import {onMounted,ref} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {useAuthStore} from '@/stores/auth'
import {clearRoleTodos} from '@/utils/roleTodo'
import {formatCourseDate,formatFileSize} from '@/utils/course'

const auth=useAuthStore()

const rows=ref<any[]>([]),loading=ref(false),status=ref('PENDING'),page=ref(1),size=ref(20),total=ref(0)
const statusOptions=[{value:'PENDING',label:'待审批'},{value:'APPROVED',label:'已通过'},{value:'REJECTED',label:'已驳回'},{value:'',label:'全部'}]
function statusLabel(value:string){return ({PENDING:'待审批',APPROVED:'已通过',REJECTED:'已驳回',CANCELLED:'已取消',EXPIRED:'已过期'} as Record<string,string>)[value]||value}
function statusType(value:string){return ({PENDING:'warning',APPROVED:'success',REJECTED:'danger',CANCELLED:'info',EXPIRED:'info'} as Record<string,string>)[value]||'info'}
async function load(){
  loading.value=true
  try{
    const result=(await api.get<any,Envelope<{records:any[];total:number}>>(`/managed-files/download-requests`,{params:{status:status.value||undefined,page:page.value,size:size.value}})).data
    rows.value=result.records
    total.value=result.total
  }finally{loading.value=false}
}
function changeStatus(){page.value=1;void load()}
async function approve(row:any){
  const result=await ElMessageBox.prompt(`通过“${row.requester_name}”对“${row.file_name}”的下载申请？可填写审批意见。`,'通过申请',{inputPlaceholder:'审批意见（可选）',confirmButtonText:'通过',cancelButtonText:'取消'}).catch(()=>null)
  if(!result)return
  await api.post(`/managed-files/download-requests/${row.id}/approve`,{comment:result.value||''})
  ElMessage.success('已通过')
  clearRoleTodos(auth.user?.id)
  await load()
}
async function reject(row:any){
  const result=await ElMessageBox.prompt(`驳回“${row.requester_name}”对“${row.file_name}”的下载申请，请填写原因。`,'驳回申请',{inputPlaceholder:'驳回原因（必填）',confirmButtonText:'驳回',cancelButtonText:'取消',inputValidator:value=>Boolean(value&&value.trim())||'驳回原因必填'}).catch(()=>null)
  if(!result)return
  await api.post(`/managed-files/download-requests/${row.id}/reject`,{comment:result.value})
  ElMessage.success('已驳回')
  clearRoleTodos(auth.user?.id)
  await load()
}
onMounted(load)
</script>

<template>
  <div class="file-page">
    <header class="file-head"><div><span>文件中心 · 下载审批</span><h1>下载审批</h1><p>审批人为培训管理员，管理员与超级管理员可代为审批。</p></div></header>
    <section class="file-workspace">
      <el-radio-group v-model="status" class="filters" @change="changeStatus">
        <el-radio-button v-for="item in statusOptions" :key="item.value" :value="item.value">{{item.label}}</el-radio-button>
      </el-radio-group>
      <el-table :data="rows" v-loading="loading" row-key="id" empty-text="暂无下载申请">
        <el-table-column label="申请人" width="140"><template #default="s">{{s.row.requester_name||s.row.requester_username}}</template></el-table-column>
        <el-table-column prop="file_name" label="文件" min-width="220"/>
        <el-table-column label="大小" width="110"><template #default="s">{{formatFileSize(s.row.size)}}</template></el-table-column>
        <el-table-column prop="reason" label="申请理由" min-width="160" show-overflow-tooltip/>
        <el-table-column label="状态" width="100"><template #default="s"><el-tag :type="statusType(s.row.status)" effect="plain">{{statusLabel(s.row.status)}}</el-tag></template></el-table-column>
        <el-table-column prop="review_comment" label="审批意见" min-width="150" show-overflow-tooltip/>
        <el-table-column label="申请时间" width="150"><template #default="s">{{formatCourseDate(s.row.created_at)}}</template></el-table-column>
        <el-table-column label="操作" width="140">
          <template #default="s">
            <template v-if="s.row.status==='PENDING'">
              <el-button link type="primary" @click="approve(s.row)">通过</el-button>
              <el-button link type="danger" @click="reject(s.row)">驳回</el-button>
            </template>
            <span v-else class="muted">{{s.row.reviewer_name||'—'}}</span>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager"><el-pagination v-model:current-page="page" v-model:page-size="size" :total="total" :page-sizes="[20,50,100]" layout="total, sizes, prev, pager, next" @current-change="load" @size-change="load"/></div>
    </section>
  </div>
</template>

<style scoped>
.file-page{padding:24px}.file-head span{color:var(--app-primary);font-size:14px}.file-head h1{margin:6px 0;color:#313131}.file-head p{margin:0 0 18px;color:#868686}.file-workspace{padding:18px;border:1px solid #e9e9e9;border-radius:12px;background:#fff}.filters{margin-bottom:14px}.pager{display:flex;justify-content:flex-end;margin-top:14px}.muted{color:#a0a0a0}@media(max-width:800px){.file-page{padding:14px}}
</style>
