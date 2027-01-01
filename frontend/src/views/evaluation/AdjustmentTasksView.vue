<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import ActionBar from '@/components/evaluation/ActionBar.vue'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import {useAuthStore} from '@/stores/auth'
import {peopleText} from '@/evaluation/adjustment'
import {loadDictionaryValues,loadEnabledBusinessUnits} from '@/utils/masterData'
import '@/styles/evaluation-center.css'

const auth=useAuthStore()
const isAdmin=computed(()=>['ADMIN','SUPER_ADMIN'].includes(auth.user?.role||''))
const categories=ref<any[]>([]),tasks=ref<any[]>([]),batches=ref<any[]>([]),claims=ref<any[]>([]),detail=ref<any>(null),candidates=ref<any[]>([])
const businessUnits=ref<any[]>([]),classes=ref<any[]>([])
const loading=ref(false),detailLoading=ref(false),saving=ref(false),taskOpen=ref(false),claimOpen=ref(false),drawerOpen=ref(false)
const activeSection=ref<'claims'|'entry'>('claims')
const previewCount=ref(0),previewNames=ref<string[]>([])
const filters=reactive<any>({periodType:'',status:'',batchId:null})
const claimFilters=reactive<any>({status:'',keyword:''})
const taskForm=reactive<any>({id:null,title:'',adjustType:'BONUS',periodType:'QUARTER',month:new Date().toISOString().slice(0,7),year:new Date().getFullYear(),quarter:Math.floor(new Date().getMonth()/3)+1,batchId:null,deadline:null,maxClaimsPerEmployee:3,note:'',categoryIds:[],scopeMethods:['MANUAL'],scopeBatchIds:[],scopeBusinessUnitIds:[],scopeClassIds:[],employeeIds:[],version:0})
const reviewForm=reactive<any>({id:null,employeeName:'',categoryName:'',content:'',action:'APPROVE',awardedPoints:null,comment:''})
const entryForm=reactive<any>({categoryId:null,employeeIds:[],content:'',points:null})
const scopeModeText:any={ALL:'全部员工',FILTER:'按条件筛选',MANUAL:'手动挑选','ALL+FILTER':'全部员工 + 条件筛选','ALL+MANUAL':'全部员工 + 手动挑选','FILTER+MANUAL':'条件筛选 + 手动挑选','ALL+FILTER+MANUAL':'全部员工 + 条件筛选 + 手动挑选',EMPTY:'未匹配到员工'}
const claimStatusText:any={SUBMITTED:'待评定',APPROVED:'已通过',REJECTED:'已驳回',WITHDRAWN:'已撤回',REVOKED:'已撤销'}
const participants=computed(()=>detail.value?.participants||[])
const pendingCount=computed(()=>claims.value.filter(row=>row.status==='SUBMITTED').length)
const drawerTitle=computed(()=>detail.value?`${detail.value.title} · 评定台`:'任务评定')

async function loadCategories(){categories.value=(await api.get<any,Envelope<any[]>>('/evaluation/adjustment-categories')).data}
async function loadTasks(){loading.value=true;try{tasks.value=(await api.get<any,Envelope<any[]>>('/evaluation/adjustment-tasks',{params:{periodType:filters.periodType||undefined,status:filters.status||undefined,batchId:filters.batchId||undefined}})).data}finally{loading.value=false}}
async function openTask(row:any){
  drawerOpen.value=true;detailLoading.value=true;activeSection.value='claims';claimFilters.status='';claimFilters.keyword=''
  try{
    detail.value=(await api.get<any,Envelope<any>>(`/evaluation/adjustment-tasks/${row.id}`)).data
    await loadClaims()
  }finally{detailLoading.value=false}
}
/** 行内「直接加减分登记」：打开同一个评定台并直接切到「直接登记」页。 */
async function openDirectEntry(row:any){
  await openTask(row)
  activeSection.value='entry'
  resetEntry()
}
async function loadClaims(){if(!detail.value)return;claims.value=(await api.get<any,Envelope<any[]>>(`/evaluation/adjustment-tasks/${detail.value.id}/claims`,{params:{status:claimFilters.status||undefined,keyword:claimFilters.keyword||undefined}})).data}
async function loadCandidates(){if(!taskForm.batchId){candidates.value=[];return}candidates.value=(await api.get<any,Envelope<any[]>>('/evaluation/adjustment-tasks/candidates',{params:{batchId:taskForm.batchId}})).data}
async function openCreate(type:'BONUS'|'DEDUCTION'){
  const batchId=batches.value[0]?.id||null
  Object.assign(taskForm,{id:null,title:'',adjustType:type,periodType:'QUARTER',month:new Date().toISOString().slice(0,7),year:new Date().getFullYear(),quarter:Math.floor(new Date().getMonth()/3)+1,batchId,deadline:null,maxClaimsPerEmployee:3,note:'',categoryIds:[],version:0,scopeMethods:['ALL'],scopeBatchIds:batchId?[batchId]:[],scopeBusinessUnitIds:[],scopeClassIds:[],employeeIds:[]})
  await loadCandidates();taskOpen.value=true;await refreshScopePreview()
}
async function openEdit(){
  const existing:any=detail.value,scope=existing.scope||{}
  const methods:string[]=[]
  if(scope.all)methods.push('ALL')
  if((scope.batchIds||[]).length||(scope.businessUnitIds||[]).length||(scope.classIds||[]).length)methods.push('FILTER')
  if((scope.employeeIds||[]).length)methods.push('MANUAL')
  const period=String(existing.period_key)
  Object.assign(taskForm,{id:existing.id,title:existing.title,adjustType:existing.adjust_type,periodType:existing.period_type,month:existing.period_type==='MONTH'?period:new Date().toISOString().slice(0,7),year:Number(period.slice(0,4)),quarter:existing.period_type==='QUARTER'?Number(period.slice(6)):1,batchId:existing.talent_batch_id,deadline:existing.deadline,note:existing.note,maxClaimsPerEmployee:existing.max_claims_per_employee,version:existing.version,categoryIds:(existing.categories||[]).map((x:any)=>x.id),scopeMethods:methods.length?methods:['MANUAL'],scopeBatchIds:scope.batchIds||[],scopeBusinessUnitIds:scope.businessUnitIds||[],scopeClassIds:scope.classIds||[],employeeIds:scope.employeeIds||[]})
  await loadCandidates();await refreshScopePreview();taskOpen.value=true
}
function scopePayload(){
  const methods=taskForm.scopeMethods||[]
  return {all:methods.includes('ALL'),batchIds:methods.includes('FILTER')?taskForm.scopeBatchIds:[],businessUnitIds:methods.includes('FILTER')?taskForm.scopeBusinessUnitIds:[],classIds:methods.includes('FILTER')?taskForm.scopeClassIds:[],employeeIds:methods.includes('MANUAL')?taskForm.employeeIds:[]}
}
async function refreshScopePreview(){
  if(!taskOpen.value)return
  const scope=scopePayload()
  const params:any={batchId:taskForm.batchId||undefined,all:scope.all,batchIds:scope.batchIds.length?scope.batchIds.join(','):undefined,businessUnitIds:scope.businessUnitIds.length?scope.businessUnitIds.join(','):undefined,classIds:scope.classIds.length?scope.classIds.join(','):undefined,employeeIds:scope.employeeIds.length?scope.employeeIds.join(','):undefined,limit:5}
  try{const preview=(await api.get<any,Envelope<any>>('/evaluation/adjustment-tasks/scope-preview',{params})).data;previewCount.value=preview.count||0;previewNames.value=(preview.employees||[]).map((x:any)=>x.employee_name)}catch{previewCount.value=0;previewNames.value=[]}
}
watch(()=>[taskOpen.value,taskForm.batchId,taskForm.scopeMethods.slice().sort().join(','),taskForm.scopeBatchIds.slice().sort().join(','),taskForm.scopeBusinessUnitIds.slice().sort().join(','),taskForm.scopeClassIds.slice().sort().join(','),taskForm.employeeIds.slice().sort().join(',')],refreshScopePreview)
async function saveTask(){
  if(!taskForm.title.trim())return ElMessage.warning('请填写任务名称')
  if(!taskForm.batchId)return ElMessage.warning('请选择培养批次')
  if(!taskForm.categoryIds.length)return ElMessage.warning('请选择加减分类别')
  if(!(taskForm.scopeMethods||[]).length)return ElMessage.warning('请选择参与范围方式')
  if(!previewCount.value)return ElMessage.warning('参与范围没有匹配到员工，请调整范围条件')
  const periodKey=taskForm.periodType==='QUARTER'?`${taskForm.year}-Q${taskForm.quarter}`:taskForm.month
  const body:any={title:taskForm.title,adjustType:taskForm.adjustType,periodType:taskForm.periodType,periodKey,batchId:taskForm.batchId,deadline:taskForm.deadline,maxClaimsPerEmployee:taskForm.maxClaimsPerEmployee,note:taskForm.note,categoryIds:taskForm.categoryIds,scope:scopePayload(),version:taskForm.version}
  saving.value=true
  try{
    if(taskForm.id){await api.put(`/evaluation/adjustment-tasks/${taskForm.id}`,body);ElMessage.success('任务已保存')}
    else{await api.post('/evaluation/adjustment-tasks',body);ElMessage.success('任务草稿已创建')}
    taskOpen.value=false;await loadTasks()
    if(taskForm.id&&detail.value?.id===taskForm.id)await openTask({id:taskForm.id})
  }finally{saving.value=false}
}
async function publishTask(row:any){
  await ElMessageBox.confirm(`发布“${row.title}”？发布后参与人名单固定，员工即可申报。`,'发布加减分任务',{type:'warning',confirmButtonText:'发布',cancelButtonText:'取消'})
  await api.post(`/evaluation/adjustment-tasks/${row.id}/publish`,{version:row.version})
  ElMessage.success('任务已发布');await loadTasks();if(detail.value?.id===row.id)await openTask(row)
}
async function closeTask(row:any){
  await ElMessageBox.confirm('结束后员工不能再申报，未评定记录仍可继续评定。确认结束申报吗？','结束申报',{confirmButtonText:'结束申报',cancelButtonText:'取消'})
  await api.post(`/evaluation/adjustment-tasks/${row.id}/close`,{version:row.version})
  ElMessage.success('已结束申报');await loadTasks();if(detail.value?.id===row.id)await openTask(row)
}
async function removeTask(row:any){
  await ElMessageBox.confirm(`删除任务草稿“${row.title}”？删除后不可恢复。`,'删除任务',{type:'warning',confirmButtonText:'删除',cancelButtonText:'取消'})
  await api.delete(`/evaluation/adjustment-tasks/${row.id}`,{params:{version:row.version}})
  ElMessage.success('任务已删除')
  if(detail.value?.id===row.id){detail.value=null;drawerOpen.value=false}
  await loadTasks()
}
function openReview(row:any){
  Object.assign(reviewForm,{id:row.id,employeeName:row.employee_name,categoryName:row.category_name,content:row.content,action:'APPROVE',awardedPoints:row.suggested_points||null,comment:''})
  const category=(detail.value?.categories||[]).find((x:any)=>x.id===row.category_id)
  if(category?.suggested_points)reviewForm.awardedPoints=category.suggested_points
  claimOpen.value=true
}
async function submitReview(){
  if(reviewForm.action==='APPROVE'&&reviewForm.awardedPoints==null)return ElMessage.warning('请填写通过分值')
  if(reviewForm.action==='REJECT'&&!reviewForm.comment.trim())return ElMessage.warning('驳回必须填写理由')
  saving.value=true
  try{
    await api.post(`/evaluation/adjustment-claims/${reviewForm.id}/review`,{action:reviewForm.action,awardedPoints:reviewForm.action==='APPROVE'?reviewForm.awardedPoints:null,comment:reviewForm.comment})
    ElMessage.success('评定已保存');claimOpen.value=false;await loadClaims();await loadTasks();if(detail.value)await openTask(detail.value)
  }finally{saving.value=false}
}
async function revoke(row:any){
  const reason=(await ElMessageBox.prompt('撤销后该分数将从周期中移除，请填写原因。','撤销已计分申报',{confirmButtonText:'确认撤销',cancelButtonText:'取消',inputPlaceholder:'填写撤销原因'})).value
  await api.post(`/evaluation/adjustment-claims/${row.id}/revoke`,{reason})
  ElMessage.success('已撤销');await loadClaims();await loadTasks();if(detail.value)await openTask(detail.value)
}
function resetEntry(){
  entryForm.categoryId=detail.value?.categories?.[0]?.id||null
  entryForm.employeeIds=[];entryForm.content='';entryForm.points=null
}
async function submitEntry(){
  if(!entryForm.categoryId)return ElMessage.warning('请选择类别')
  if(!entryForm.employeeIds.length)return ElMessage.warning('请选择员工')
  if(!entryForm.content.trim())return ElMessage.warning('请填写内容')
  if(entryForm.points==null||entryForm.points<=0)return ElMessage.warning('请填写分值')
  saving.value=true
  try{
    await api.post(`/evaluation/adjustment-tasks/${detail.value.id}/claims`,entryForm)
    ElMessage.success(detail.value.adjust_type==='DEDUCTION'?'扣分已生效':'加分已生效')
    resetEntry();await loadClaims();await loadTasks();await openTask(detail.value)
  }finally{saving.value=false}
}
async function onTaskBatchChange(){taskForm.scopeBatchIds=taskForm.batchId?[taskForm.batchId]:[];await loadCandidates();await refreshScopePreview()}
onMounted(async()=>{
  const [batch,units,classItems]=await Promise.all([api.get<any,Envelope<any[]>>('/batches'),loadEnabledBusinessUnits(),loadDictionaryValues('CLASS')])
  batches.value=batch.data;businessUnits.value=units;classes.value=classItems;filters.batchId=batch.data[0]?.id||null
  await Promise.all([loadCategories(),loadTasks()])
})
</script>

<template>
<div class="ev-page" v-loading="loading">
  <PageHeader eyebrow="综合评价 · 执行" title="加减分任务" description="加分走“发起任务 → 员工申报 → 管理员评定”，减分由管理员直接登记；评定通过后自动写入对应周期的评价。类别在“配置 → 加减分类别与规则”维护，明细在“结果 → 加减分明细”回看。">
    <template #actions>
      <el-select v-model="filters.batchId" clearable filterable placeholder="全部批次" style="width:150px" @change="loadTasks"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select>
      <el-select v-model="filters.periodType" clearable filterable placeholder="全部周期" style="width:120px" @change="loadTasks"><el-option label="月度" value="MONTH"/><el-option label="季度" value="QUARTER"/></el-select>
      <el-select v-model="filters.status" clearable filterable placeholder="全部状态" style="width:120px" @change="loadTasks"><el-option label="草稿" value="DRAFT"/><el-option label="已发布" value="PUBLISHED"/><el-option label="已结束" value="CLOSED"/></el-select>
      <el-button @click="openCreate('BONUS')">新建加分任务</el-button>
      <el-button type="primary" plain @click="openCreate('DEDUCTION')">新建减分任务</el-button>
    </template>
  </PageHeader>

  <SectionCard title="本期任务" description="发布时校验目标周期已有已发布评分方案，避免“评了分没处落”。">
    <el-table :data="tasks" empty-text="暂无加减分任务">
      <el-table-column label="任务" min-width="200"><template #default="s"><strong>{{s.row.title}}</strong><div class="evaluation-muted">{{s.row.note||''}}</div></template></el-table-column>
      <el-table-column label="类型" width="90"><template #default="s"><el-tag :type="s.row.adjust_type==='BONUS'?'success':'danger'" effect="plain">{{s.row.adjust_type==='BONUS'?'加分':'减分'}}</el-tag></template></el-table-column>
      <el-table-column label="周期" width="120"><template #default="s">{{s.row.period_type==='QUARTER'?'季度':'月度'}} {{s.row.period_key}}</template></el-table-column>
      <el-table-column prop="batch_name" label="批次" min-width="130"/>
      <el-table-column label="参与范围" width="130"><template #default="s">{{scopeModeText[s.row.scope_mode]||s.row.scope_mode||'手动挑选'}}</template></el-table-column>
      <el-table-column label="参与人数 / 申报人数 / 待评人数" width="210"><template #default="s">{{peopleText(s.row.participant_count)}} / {{peopleText(s.row.claim_employee_count)}} / {{peopleText(s.row.pending_employee_count)}}</template></el-table-column>
      <el-table-column label="状态" width="100"><template #default="s"><StatusTag :status="s.row.status"/></template></el-table-column>
      <el-table-column label="操作" min-width="300" fixed="right"><template #default="s"><el-button link type="primary" @click="openTask(s.row)">查看评定</el-button><el-button link type="primary" :disabled="!['PUBLISHED','CLOSED'].includes(s.row.status)" :title="['PUBLISHED','CLOSED'].includes(s.row.status)?'直接登记加减分':'发布任务后才能直接登记'" @click="openDirectEntry(s.row)">直接加减分登记</el-button><el-button v-if="s.row.status==='DRAFT'" link @click="openTask(s.row).then(openEdit)">编辑</el-button><el-button v-if="s.row.status==='DRAFT'" link type="primary" @click="publishTask(s.row)">发布</el-button><el-button v-if="s.row.status==='PUBLISHED'" link @click="closeTask(s.row)">结束</el-button><el-button v-if="s.row.status==='DRAFT'" link type="danger" @click="removeTask(s.row)">删除</el-button></template></el-table-column>
    </el-table>
  </SectionCard>

  <el-drawer v-model="drawerOpen" :title="drawerTitle" size="min(860px,96vw)" @closed="detail=null">
    <div v-if="detail" v-loading="detailLoading">
      <el-descriptions :column="4" size="small" border>
        <el-descriptions-item label="周期">{{detail.period_type==='QUARTER'?'季度':'月度'}} {{detail.period_key}}</el-descriptions-item>
        <el-descriptions-item label="参与范围">{{scopeModeText[detail.scope_mode]||detail.scope_mode}}</el-descriptions-item>
        <el-descriptions-item label="参与人数">{{participants.length}}</el-descriptions-item>
        <el-descriptions-item label="状态">{{detail.status==='PUBLISHED'?'已发布':detail.status==='CLOSED'?'已结束':'草稿'}}</el-descriptions-item>
      </el-descriptions>
      <el-alert class="drawer-hint" :title="detail.status==='DRAFT'?'任务尚未发布，员工看不到也不可申报。':`待评 ${pendingCount} 项，已评 ${claims.length-pendingCount} 项；员工行里的数字是项数，任务列表里的数字是人数。`" :type="detail.status==='DRAFT'?'warning':'info'" :closable="false" show-icon/>
      <el-tabs v-model="activeSection">
        <el-tab-pane :label="`待评（${pendingCount} 项）`" name="claims">
          <div class="evaluation-head-actions drawer-filters">
            <el-select v-model="claimFilters.status" clearable filterable placeholder="全部状态" style="width:130px" @change="loadClaims"><el-option v-for="(label,key) in claimStatusText" :key="key" :label="label" :value="key"/></el-select>
            <el-input v-model="claimFilters.keyword" clearable placeholder="姓名／工号" style="width:160px" @keyup.enter="loadClaims"/>
          </div>
          <el-table :data="claims" empty-text="暂无申报记录">
            <el-table-column prop="employee_no" label="工号" width="140"/>
            <el-table-column prop="employee_name" label="姓名" width="90"/>
            <el-table-column prop="category_name" label="类别" min-width="120"/>
            <el-table-column prop="content" label="内容" min-width="220" show-overflow-tooltip/>
            <el-table-column label="来源" width="100"><template #default="s">{{s.row.source==='ADMIN'?'管理员登记':'员工申报'}}</template></el-table-column>
            <el-table-column label="状态" width="100"><template #default="s"><StatusTag :status="s.row.status" :label="claimStatusText[s.row.status]||s.row.status"/></template></el-table-column>
            <el-table-column label="计分" width="80"><template #default="s">{{s.row.awarded_points??'—'}}</template></el-table-column>
            <el-table-column label="操作" width="130" fixed="right"><template #default="s"><el-button v-if="s.row.status==='SUBMITTED'" link type="primary" @click="openReview(s.row)">评定</el-button><el-button v-if="isAdmin&&s.row.status==='APPROVED'" link type="danger" @click="revoke(s.row)">撤销</el-button></template></el-table-column>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="直接登记" name="entry">
          <el-alert :title="detail.adjust_type==='DEDUCTION'?'登记扣分':'直接加分'" description="直接登记会立即写入所选周期评价，并计入该周期加扣分上限；无需员工申报。" type="info" :closable="false" show-icon/>
          <el-form label-position="top" class="entry-form">
            <el-form-item label="类别" required><el-select v-model="entryForm.categoryId" filterable style="width:100%"><el-option v-for="c in (detail.categories||[])" :key="c.id" :label="c.name" :value="c.id"/></el-select></el-form-item>
            <el-form-item label="员工" required><el-select v-model="entryForm.employeeIds" multiple filterable collapse-tags style="width:100%"><el-option v-for="p in participants" :key="p.employee_id" :label="`${p.employee_name_snapshot}（${p.employee_no_snapshot}）`" :value="p.employee_id"/></el-select></el-form-item>
            <el-form-item label="内容" required><el-input v-model="entryForm.content" type="textarea" :rows="3" maxlength="2000"/></el-form-item>
            <el-form-item label="分值" required><el-input-number v-model="entryForm.points" :min="0.01" :max="100" :precision="2" style="width:100%"/></el-form-item>
            <ActionBar><el-button @click="resetEntry">清空</el-button><el-button type="primary" :loading="saving" :disabled="!['PUBLISHED','CLOSED'].includes(detail.status)" @click="submitEntry">确认登记</el-button></ActionBar>
          </el-form>
        </el-tab-pane>
      </el-tabs>
    </div>
  </el-drawer>

  <el-dialog v-model="taskOpen" :title="taskForm.id?'编辑加减分任务':'新建'+(taskForm.adjustType==='BONUS'?'加分':'减分')+'任务'" width="min(720px,96vw)">
    <el-form label-position="top">
      <el-form-item label="任务名称" required><el-input v-model="taskForm.title" maxlength="128" placeholder="例如：季度突出贡献加分"/></el-form-item>
      <div style="display:flex;gap:12px;flex-wrap:wrap">
        <el-form-item label="类型"><el-radio-group v-model="taskForm.adjustType"><el-radio-button value="BONUS">加分</el-radio-button><el-radio-button value="DEDUCTION">减分</el-radio-button></el-radio-group></el-form-item>
        <el-form-item label="周期"><el-radio-group v-model="taskForm.periodType"><el-radio-button value="MONTH">月度</el-radio-button><el-radio-button value="QUARTER">季度</el-radio-button></el-radio-group></el-form-item>
      </div>
      <div style="display:flex;gap:12px;flex-wrap:wrap">
        <el-form-item v-if="taskForm.periodType==='MONTH'" label="归属月份" required><el-date-picker v-model="taskForm.month" type="month" value-format="YYYY-MM" style="width:180px"/></el-form-item>
        <template v-else><el-form-item label="年份" required><el-input-number v-model="taskForm.year" :min="2000" :max="2100" :controls="false" style="width:110px"/></el-form-item><el-form-item label="季度" required><el-select v-model="taskForm.quarter" filterable style="width:120px"><el-option v-for="n in 4" :key="n" :value="n" :label="`第${n}季度`"/></el-select></el-form-item></template>
        <el-form-item label="培养批次" required><el-select v-model="taskForm.batchId" filterable style="width:220px" @change="onTaskBatchChange"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select></el-form-item>
        <el-form-item label="申报截止"><el-date-picker v-model="taskForm.deadline" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" style="width:210px"/></el-form-item>
        <el-form-item label="每人最多申报类别数"><el-input-number v-model="taskForm.maxClaimsPerEmployee" :min="1" :max="9"/></el-form-item>
      </div>
      <el-form-item label="允许类别" required><el-select v-model="taskForm.categoryIds" multiple filterable style="width:100%"><el-option v-for="c in categories.filter(x=>x.adjust_type===taskForm.adjustType)" :key="c.id" :label="c.name" :value="c.id" :disabled="!c.enabled"/></el-select></el-form-item>
      <el-form-item label="参与范围方式" required>
        <div class="scope-block">
          <el-checkbox-group v-model="taskForm.scopeMethods"><el-checkbox value="ALL">全部员工（本批次）</el-checkbox><el-checkbox value="FILTER">按条件筛选</el-checkbox><el-checkbox value="MANUAL">手动挑选</el-checkbox></el-checkbox-group>
          <div v-if="taskForm.scopeMethods.includes('FILTER')" class="scope-filters">
            <el-select v-model="taskForm.scopeBatchIds" multiple filterable collapse-tags placeholder="按批次" style="width:180px"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select>
            <el-select v-model="taskForm.scopeBusinessUnitIds" multiple filterable collapse-tags placeholder="按板块（可多选）" style="width:200px"><el-option v-for="u in businessUnits" :key="u.id" :label="u.name" :value="u.id"/></el-select>
            <el-select v-model="taskForm.scopeClassIds" multiple filterable collapse-tags placeholder="按班级" style="width:180px"><el-option v-for="c in classes" :key="c.id" :label="c.label" :value="c.id"/></el-select>
          </div>
          <div v-if="taskForm.scopeMethods.includes('FILTER')" class="evaluation-muted scope-tip">板块、班级默认只在所选培养批次内筛选；勾选多个批次可跨批次。同一方式内多个取值取并集，不同方式之间（全部/筛选/手选）也取并集；批次、板块、班级同时选择时取交集。</div>
          <el-select v-if="taskForm.scopeMethods.includes('MANUAL')" v-model="taskForm.employeeIds" multiple filterable collapse-tags collapse-tags-tooltip style="width:100%;margin-top:8px" placeholder="按姓名或工号挑选员工"><el-option v-for="e in candidates" :key="e.id" :label="`${e.employee_name}（${e.employee_no}）${e.class_name?' · '+e.class_name:''}`" :value="e.id"/></el-select>
          <div class="scope-count">当前范围共 <b>{{previewCount}}</b> 人<span v-if="previewNames.length" class="evaluation-muted">（如：{{previewNames.join('、')}}）</span></div>
        </div>
      </el-form-item>
      <el-form-item label="说明"><el-input v-model="taskForm.note" type="textarea" :rows="2" maxlength="1000"/></el-form-item>
    </el-form>
    <template #footer><el-button @click="taskOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="saveTask">保存草稿</el-button></template>
  </el-dialog>

  <el-dialog v-model="claimOpen" title="评定申报" width="min(560px,94vw)">
    <el-form label-position="top">
      <el-form-item label="员工">{{reviewForm.employeeName}}</el-form-item>
      <el-form-item label="类别">{{reviewForm.categoryName}}</el-form-item>
      <el-form-item label="申报内容"><div class="evaluation-muted" style="line-height:1.7">{{reviewForm.content}}</div></el-form-item>
      <el-form-item label="评定结果"><el-radio-group v-model="reviewForm.action"><el-radio-button value="APPROVE">通过并给分</el-radio-button><el-radio-button value="REJECT">驳回</el-radio-button></el-radio-group></el-form-item>
      <el-form-item v-if="reviewForm.action==='APPROVE'" label="给分" required><el-input-number v-model="reviewForm.awardedPoints" :min="0.01" :max="100" :precision="2" :step="0.5" style="width:100%"/></el-form-item>
      <el-form-item :label="reviewForm.action==='APPROVE'?'评价意见':'驳回理由'" :required="reviewForm.action==='REJECT'"><el-input v-model="reviewForm.comment" type="textarea" :rows="3" maxlength="1000"/></el-form-item>
    </el-form>
    <template #footer><el-button @click="claimOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="submitReview">保存评定</el-button></template>
  </el-dialog>
</div>
</template>

<style scoped>
.scope-block{width:100%;display:flex;flex-direction:column;gap:8px}
.scope-filters{display:flex;gap:10px;flex-wrap:wrap}
.scope-tip{font-size:12px;line-height:1.6}
.scope-count{font-size:13px;color:var(--ev-text-strong)}
.scope-count b{color:#c0392b;font-size:15px;margin:0 2px}
.drawer-hint{margin:12px 0 4px}
.drawer-filters{margin-bottom:12px}
.entry-form{margin-top:14px}
</style>
