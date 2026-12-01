<script setup lang="ts">
import {onMounted,reactive,ref} from 'vue'
import {Plus,Search} from '@element-plus/icons-vue'
import {ElMessage,ElMessageBox,type UploadFile} from 'element-plus'
import {api,type Envelope} from '@/api'
import {formatCourseDate,formatFileSize} from '@/utils/course'
import {uploadWithStorageFallback} from '@/storageTransfer'
import {ROLE_LABELS} from '@/utils/role'

type Option={id:number;name?:string;employee_no?:string;label?:string}
const rows=ref<any[]>([]),summary=ref<any>({}),loading=ref(false)
const keyword=ref(''),category=ref(''),status=ref(''),page=ref(1),size=ref(20),total=ref(0)
const roleOptions=Object.entries(ROLE_LABELS).map(([value,label])=>({value,label}))
const batches=ref<Option[]>([]),businessUnits=ref<Option[]>([]),stations=ref<Option[]>([])
const classes=ref<Option[]>([]),classPositions=ref<Option[]>([]),employeeOptions=ref<Option[]>([])

const dialogOpen=ref(false),dialogMode=ref<'create'|'edit'>('create'),editingId=ref<number|null>(null),saving=ref(false)
const selectedFile=ref<File|null>(null)
const form=reactive({
  category:'',description:'',requiresApproval:true,allVisible:false,
  roles:[] as string[],batchIds:[] as number[],businessUnitIds:[] as number[],stationIds:[] as number[],
  classIds:[] as number[],classPositionIds:[] as number[],employeeIds:[] as number[]
})

async function loadList(){
  loading.value=true
  try{
    const result=(await api.get<any,Envelope<{records:any[];total:number}>>('/managed-files',{params:{keyword:keyword.value||undefined,category:category.value||undefined,status:status.value||undefined,page:page.value,size:size.value}})).data
    rows.value=result.records
    total.value=result.total
  }finally{loading.value=false}
}
async function loadSummary(){summary.value=(await api.get<any,Envelope<any>>('/managed-files/summary')).data}
async function loadOptions(){
  const [batch,businessUnit,station,dictionaries]=await Promise.all([
    api.get<any,Envelope<Option[]>>('/batches'),
    api.get<any,Envelope<Option[]>>('/business-units'),
    api.get<any,Envelope<Option[]>>('/stations'),
    api.get<any,Envelope<any[]>>('/dictionaries')
  ])
  batches.value=batch.data
  businessUnits.value=businessUnit.data
  stations.value=station.data
  classes.value=(dictionaries.data.find(type=>type.code==='CLASS')?.items||[]).map((item:any)=>({id:item.id,label:item.label}))
  classPositions.value=(dictionaries.data.find(type=>type.code==='CLASS_POSITION')?.items||[]).map((item:any)=>({id:item.id,label:item.label}))
}
async function searchEmployees(keyword:string){
  const result=(await api.get<any,Envelope<{records:any[]}>>('/employees',{params:{keyword:keyword||undefined,page:1,size:20}})).data
  employeeOptions.value=result.records.map((item:any)=>({id:item.id,name:item.name,employee_no:item.employee_no}))
}
function changeFilter(){page.value=1;void loadList()}

function resetForm(){
  Object.assign(form,{category:'',description:'',requiresApproval:true,allVisible:false,roles:[],batchIds:[],businessUnitIds:[],stationIds:[],classIds:[],classPositionIds:[],employeeIds:[]})
  selectedFile.value=null
}
function openCreate(){
  resetForm();dialogMode.value='create';editingId.value=null;dialogOpen.value=true
}
async function openEdit(row:any){
  resetForm();dialogMode.value='edit';editingId.value=row.id
  const detail=(await api.get<any,Envelope<any>>(`/managed-files/${row.id}`)).data
  form.category=detail.category||''
  form.description=detail.description||''
  form.requiresApproval=Boolean(detail.requires_approval)
  for(const scope of detail.scopes||[]){
    if(scope.scope_type==='ALL')form.allVisible=true
    else if(scope.scope_type==='ROLE')form.roles.push(scope.scope_value)
    else if(scope.scope_type==='BATCH')form.batchIds.push(Number(scope.scope_value))
    else if(scope.scope_type==='BUSINESS_UNIT')form.businessUnitIds.push(Number(scope.scope_value))
    else if(scope.scope_type==='STATION')form.stationIds.push(Number(scope.scope_value))
    else if(scope.scope_type==='CLASS')form.classIds.push(Number(scope.scope_value))
    else if(scope.scope_type==='CLASS_POSITION')form.classPositionIds.push(Number(scope.scope_value))
    else if(scope.scope_type==='EMPLOYEE')form.employeeIds.push(Number(scope.scope_value))
  }
  for(const id of form.employeeIds){
    try{const item=(await api.get<any,Envelope<any>>(`/employees/${id}`)).data;employeeOptions.value.push({id:item.id,name:item.name,employee_no:item.employee_no})}catch{}
  }
  dialogOpen.value=true
}
function onFileChange(file:UploadFile){selectedFile.value=(file.raw as File)||null}
function buildScopes(){
  if(form.allVisible)return [{type:'ALL',value:'*'}]
  const scopes:any[]=[]
  form.roles.forEach(value=>scopes.push({type:'ROLE',value}))
  form.batchIds.forEach(value=>scopes.push({type:'BATCH',value:String(value)}))
  form.businessUnitIds.forEach(value=>scopes.push({type:'BUSINESS_UNIT',value:String(value)}))
  form.stationIds.forEach(value=>scopes.push({type:'STATION',value:String(value)}))
  form.classIds.forEach(value=>scopes.push({type:'CLASS',value:String(value)}))
  form.classPositionIds.forEach(value=>scopes.push({type:'CLASS_POSITION',value:String(value)}))
  form.employeeIds.forEach(value=>scopes.push({type:'EMPLOYEE',value:String(value)}))
  return scopes
}
function validateScope(){
  if(form.allVisible)return true
  return buildScopes().length>0
}
async function submit(){
  if(!validateScope()){ElMessage.warning('请至少选择一个可见范围');return}
  saving.value=true
  if(dialogMode.value==='create'){
    if(!selectedFile.value){ElMessage.warning('请选择要上传的文件');saving.value=false;return}
    let createdId:number|null=null
    try{
      createdId=(await api.post<any,Envelope<number>>('/managed-files',{
        originalName:selectedFile.value.name,
        contentType:selectedFile.value.type||'application/octet-stream',
        size:selectedFile.value.size,
        category:form.category||null,
        description:form.description||null,
        requiresApproval:form.requiresApproval,
        scopes:buildScopes()
      })).data
      await uploadWithStorageFallback({
        file:selectedFile.value,
        legacyUrl:`/managed-files/${createdId}/content`,
        ticketUrl:`/managed-files/${createdId}/upload-ticket`,
        completeUrl:ticketId=>`/managed-files/${createdId}/upload-complete/${ticketId}`
      })
      ElMessage.success('文件已上传')
      dialogOpen.value=false
      await Promise.all([loadList(),loadSummary()])
    }catch(error){
      if(createdId)await api.delete(`/managed-files/${createdId}`).catch(()=>{})
      throw error
    }finally{saving.value=false}
    return
  }
  try{
    await api.put(`/managed-files/${editingId.value}`,{
      category:form.category||null,
      description:form.description||null,
      requiresApproval:form.requiresApproval,
      scopes:buildScopes()
    })
    ElMessage.success('文件信息已更新')
    dialogOpen.value=false
    await Promise.all([loadList(),loadSummary()])
  }finally{saving.value=false}
}
async function toggleStatus(row:any){
  if(row.status==='DRAFT'){
    await ElMessageBox.confirm(`确认作废未完成上传的草稿“${row.original_name}”？`,'作废草稿',{type:'warning'})
    await api.delete(`/managed-files/${row.id}`)
    ElMessage.success('草稿已作废')
    await Promise.all([loadList(),loadSummary()])
    return
  }
  const target=row.status==='ACTIVE'?'ARCHIVED':'ACTIVE'
  await ElMessageBox.confirm(target==='ARCHIVED'?`确认下架“${row.original_name}”？`:`确认重新上架“${row.original_name}”？`,'调整文件状态',{type:'warning'})
  await api.put(`/managed-files/${row.id}/status`,{status:target})
  ElMessage.success(target==='ACTIVE'?'已上架':'已下架')
  await Promise.all([loadList(),loadSummary()])
}
onMounted(async()=>{await loadOptions();await Promise.all([loadList(),loadSummary()])})
</script>

<template>
  <div class="file-page">
    <header class="file-head">
      <div><span>资源共享 · 文件管理</span><h1>文件管理</h1><p>维护文件、可见范围与下载审批开关。</p></div>
      <el-button type="primary" :icon="Plus" @click="openCreate">上传文件</el-button>
    </header>
    <section class="summary">
      <article><small>已上架</small><strong>{{summary.activeFiles||0}}</strong></article>
      <article><small>已归档</small><strong>{{summary.archivedFiles||0}}</strong></article>
      <article><small>待审批</small><strong>{{summary.pendingRequests||0}}</strong></article>
      <article><small>近 30 天下载</small><strong>{{summary.downloads30d||0}}</strong></article>
    </section>
    <section class="workspace">
      <div class="toolbar">
        <el-input v-model="keyword" clearable :prefix-icon="Search" placeholder="搜索文件名、分类或说明" @keyup.enter="changeFilter" @clear="changeFilter"/>
        <el-input v-model="category" clearable placeholder="分类" @keyup.enter="changeFilter" @clear="changeFilter"/>
        <el-select v-model="status" clearable placeholder="状态" @change="changeFilter">
          <el-option value="DRAFT" label="草稿"/><el-option value="ACTIVE" label="已上架"/><el-option value="ARCHIVED" label="已归档"/>
        </el-select>
        <el-button type="primary" @click="changeFilter">查询</el-button>
      </div>
      <el-table :data="rows" v-loading="loading" row-key="id" empty-text="暂无文件">
        <el-table-column label="文件" min-width="260">
          <template #default="s"><div class="file-name"><strong>{{s.row.original_name}}</strong><small>{{s.row.category||'未分类'}} · {{formatFileSize(s.row.size)}} · {{s.row.uploader_name}} · {{formatCourseDate(s.row.created_at)}}</small></div></template>
        </el-table-column>
        <el-table-column label="审批" width="100" align="center"><template #default="s"><el-tag :type="s.row.requires_approval?'warning':'success'" effect="plain">{{s.row.requires_approval?'需审批':'免审批'}}</el-tag></template></el-table-column>
        <el-table-column label="状态" width="100" align="center"><template #default="s"><el-tag :type="s.row.status==='ACTIVE'?'success':s.row.status==='DRAFT'?'info':'warning'" effect="plain">{{s.row.status==='ACTIVE'?'已上架':s.row.status==='DRAFT'?'草稿':'已归档'}}</el-tag></template></el-table-column>
        <el-table-column prop="pending_requests" label="待审批" width="90" align="center"/>
        <el-table-column prop="download_count" label="下载次数" width="100" align="center"/>
        <el-table-column label="操作" width="190">
          <template #default="s">
            <el-button link @click="openEdit(s.row)">编辑</el-button>
            <el-button link :type="s.row.status==='ACTIVE'?'warning':s.row.status==='DRAFT'?'danger':'primary'" @click="toggleStatus(s.row)">{{s.row.status==='ACTIVE'?'下架':s.row.status==='DRAFT'?'作废':'上架'}}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="pager"><el-pagination v-model:current-page="page" v-model:page-size="size" :total="total" :page-sizes="[20,50,100]" layout="total, sizes, prev, pager, next" @current-change="loadList" @size-change="loadList"/></div>
    </section>

    <el-dialog v-model="dialogOpen" :title="dialogMode==='create'?'上传文件':'编辑文件'" width="min(760px, 96vw)" class="file-dialog" destroy-on-close>
      <el-form label-width="96px" label-position="top">
        <el-form-item v-if="dialogMode==='create'" label="选择文件">
          <el-upload :auto-upload="false" :show-file-list="true" :limit="1" :on-change="onFileChange" accept=".pdf,.doc,.docx,.xls,.xlsx,.ppt,.pptx,.ofd,.png,.jpg,.jpeg,.zip">
            <el-button>选择文件</el-button>
            <template #tip><div class="tip">支持 PDF、Word、Excel、PPT、OFD、图片和 ZIP，单个不超过 50MB。</div></template>
          </el-upload>
        </el-form-item>
        <div class="form-grid">
          <el-form-item label="分类"><el-input v-model="form.category" maxlength="64" placeholder="例如：制度文件"/></el-form-item>
          <el-form-item label="下载审批"><el-switch v-model="form.requiresApproval" active-text="需审批" inactive-text="免审批"/></el-form-item>
        </div>
        <el-form-item label="说明"><el-input v-model="form.description" type="textarea" :rows="2" maxlength="1000"/></el-form-item>
        <el-form-item label="可见范围">
          <div class="scope-editor">
            <el-checkbox v-model="form.allVisible">全部可见（所有已登录账号）</el-checkbox>
            <div v-if="!form.allVisible" class="scope-grid">
              <div class="scope-row"><label>角色</label><el-select v-model="form.roles" multiple collapse-tags placeholder="选择角色"><el-option v-for="item in roleOptions" :key="item.value" :value="item.value" :label="item.label"/></el-select></div>
              <div class="scope-row"><label>批次</label><el-select v-model="form.batchIds" multiple collapse-tags placeholder="选择批次"><el-option v-for="item in batches" :key="item.id" :value="item.id" :label="item.name"/></el-select></div>
              <div class="scope-row"><label>板块</label><el-select v-model="form.businessUnitIds" multiple collapse-tags placeholder="选择板块"><el-option v-for="item in businessUnits" :key="item.id" :value="item.id" :label="item.name"/></el-select></div>
              <div class="scope-row"><label>服务站</label><el-select v-model="form.stationIds" multiple collapse-tags placeholder="选择服务站"><el-option v-for="item in stations" :key="item.id" :value="item.id" :label="item.name"/></el-select></div>
              <div class="scope-row"><label>班级</label><el-select v-model="form.classIds" multiple collapse-tags placeholder="选择班级"><el-option v-for="item in classes" :key="item.id" :value="item.id" :label="item.label"/></el-select></div>
              <div class="scope-row"><label>班级职务</label><el-select v-model="form.classPositionIds" multiple collapse-tags placeholder="选择班级职务"><el-option v-for="item in classPositions" :key="item.id" :value="item.id" :label="item.label"/></el-select></div>
              <div class="scope-row"><label>指定人员</label><el-select v-model="form.employeeIds" multiple filterable remote collapse-tags reserve-keyword placeholder="输入姓名或工号搜索" :remote-method="searchEmployees"><el-option v-for="item in employeeOptions" :key="item.id" :value="item.id" :label="`${item.name}（${item.employee_no}）`"/></el-select></div>
            </div>
          </div>
        </el-form-item>
      </el-form>
      <template #footer><el-button @click="dialogOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="submit">{{dialogMode==='create'?'上传':'保存'}}</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.file-page{padding:24px}.file-head{display:flex;align-items:flex-start;justify-content:space-between;gap:16px;margin-bottom:18px}.file-head span{color:var(--app-primary);font-size:14px}.file-head h1{margin:6px 0;color:#313131}.file-head p{margin:0;color:#868686}.summary{display:grid;grid-template-columns:repeat(4,1fr);gap:14px;margin-bottom:16px}.summary article{padding:18px;border:1px solid #e9e9e9;border-radius:12px;background:#fff}.summary small,.summary strong{display:block}.summary small{color:#8f8f8f}.summary strong{margin-top:5px;color:#313131;font-size:28px}.workspace{padding:18px;border:1px solid #e9e9e9;border-radius:12px;background:#fff}.toolbar{display:flex;gap:12px;margin-bottom:14px;flex-wrap:wrap}.toolbar .el-input{width:230px}.file-name{display:flex;flex-direction:column;gap:5px;min-width:0}.file-name strong,.file-name small{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.file-name strong{color:#3f3f3f}.file-name small{color:#959595}.pager{display:flex;justify-content:flex-end;margin-top:14px}.form-grid{display:grid;grid-template-columns:1fr 1fr;gap:14px}.scope-editor{width:100%}.scope-grid{display:grid;grid-template-columns:1fr 1fr;gap:12px;margin-top:12px}.scope-row{display:flex;flex-direction:column;gap:6px}.scope-row label{color:#6f6f6f;font-size:13px}.tip{color:#9a9a9a;font-size:12px;margin-top:4px}.file-dialog :deep(.el-dialog__body){max-height:66vh;overflow-y:auto}@media(max-width:800px){.file-page{padding:14px}.file-head{flex-direction:column}.summary{grid-template-columns:repeat(2,1fr)}.form-grid,.scope-grid{grid-template-columns:1fr}}
</style>
