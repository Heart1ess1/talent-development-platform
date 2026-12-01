<script setup lang="ts">
import {onMounted,ref} from 'vue'
import {useRouter} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {formatCourseDate,formatFileSize} from '@/utils/course'

const router=useRouter()
const rows=ref<any[]>([]),loading=ref(false),status=ref(''),page=ref(1),size=ref(20),total=ref(0)
const statusOptions=[{value:'',label:'全部'},{value:'PENDING',label:'待审批'},{value:'APPROVED',label:'已通过'},{value:'REJECTED',label:'已驳回'},{value:'CANCELLED',label:'已取消'}]

function statusLabel(value:string){return ({PENDING:'待审批',APPROVED:'已通过',REJECTED:'已驳回',CANCELLED:'已取消',EXPIRED:'已过期'} as Record<string,string>)[value]||value}
function statusType(value:string){return ({PENDING:'warning',APPROVED:'success',REJECTED:'danger',CANCELLED:'info',EXPIRED:'info'} as Record<string,string>)[value]||'info'}
async function load(){
  loading.value=true
  try{
    const result=(await api.get<any,Envelope<{records:any[];total:number}>>(`/managed-files/download-requests/mine`,{params:{status:status.value||undefined,page:page.value,size:size.value}})).data
    rows.value=result.records
    total.value=result.total
  }finally{loading.value=false}
}
function changeStatus(){page.value=1;void load()}
async function cancel(row:any){
  await ElMessageBox.confirm(`确认取消对“${row.file_name}”的下载申请？`,'取消申请',{type:'warning'})
  await api.post(`/managed-files/download-requests/${row.id}/cancel`)
  ElMessage.success('已取消申请')
  await load()
}
async function getLink(row:any){
  const token=(await api.post<any,Envelope<{token:string}>>(`/managed-files/download-requests/${row.id}/token`)).data
  router.push(`/files/download/${token.token}`)
}
onMounted(load)
</script>

<template>
  <div class="file-page">
    <header class="file-head"><div><span>文件中心 · 下载申请</span><h1>我的下载申请</h1><p>审批通过后可生成 24 小时有效的一次性下载链接。</p></div></header>
    <section class="file-workspace">
      <el-radio-group v-model="status" class="filters" @change="changeStatus">
        <el-radio-button v-for="item in statusOptions" :key="item.value" :value="item.value">{{item.label}}</el-radio-button>
      </el-radio-group>
      <el-table :data="rows" v-loading="loading" row-key="id" empty-text="暂无下载申请">
        <el-table-column prop="file_name" label="文件" min-width="240"/>
        <el-table-column label="大小" width="110"><template #default="s">{{formatFileSize(s.row.size)}}</template></el-table-column>
        <el-table-column label="状态" width="100"><template #default="s"><el-tag :type="statusType(s.row.status)" effect="plain">{{statusLabel(s.row.status)}}</el-tag></template></el-table-column>
        <el-table-column prop="reason" label="申请理由" min-width="160" show-overflow-tooltip/>
        <el-table-column prop="review_comment" label="审批意见" min-width="160" show-overflow-tooltip/>
        <el-table-column prop="reviewer_name" label="审批人" width="110"/>
        <el-table-column label="申请时间" width="150"><template #default="s">{{formatCourseDate(s.row.created_at)}}</template></el-table-column>
        <el-table-column label="操作" width="130">
          <template #default="s">
            <el-button v-if="s.row.status==='PENDING'" link type="danger" @click="cancel(s.row)">取消</el-button>
            <el-button v-if="s.row.status==='APPROVED'&&!Number(s.row.downloaded_count)" link type="primary" @click="getLink(s.row)">获取链接</el-button>
            <el-tag v-else-if="s.row.status==='APPROVED'" type="success" effect="plain">已下载</el-tag>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager"><el-pagination v-model:current-page="page" v-model:page-size="size" :total="total" :page-sizes="[20,50,100]" layout="total, sizes, prev, pager, next" @current-change="load" @size-change="load"/></div>
    </section>
  </div>
</template>

<style scoped>
.file-page{padding:24px}.file-head span{color:var(--app-primary);font-size:14px}.file-head h1{margin:6px 0;color:#313131}.file-head p{margin:0 0 18px;color:#868686}.file-workspace{padding:18px;border:1px solid #e9e9e9;border-radius:12px;background:#fff}.filters{margin-bottom:14px}.pager{display:flex;justify-content:flex-end;margin-top:14px}@media(max-width:800px){.file-page{padding:14px}}
</style>
