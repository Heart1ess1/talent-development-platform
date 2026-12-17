<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {useAuthStore} from '@/stores/auth'
import {loadDictionaryValues,loadEnabledBusinessUnits} from '@/utils/masterData'
import '@/styles/evaluation-center.css'

const auth=useAuthStore()
const isAdmin=computed(()=>['ADMIN','SUPER_ADMIN'].includes(auth.user?.role||''))
const categories=ref<any[]>([]),tasks=ref<any[]>([]),batches=ref<any[]>([]),claims=ref<any[]>([]),detail=ref<any>(null),candidates=ref<any[]>([])
const businessUnits=ref<any[]>([]),classes=ref<any[]>([])
const loading=ref(false),saving=ref(false),taskOpen=ref(false),claimOpen=ref(false),entryOpen=ref(false),categoryOpen=ref(false)
const previewCount=ref(0),previewNames=ref<string[]>([])
const filters=reactive<any>({periodType:'',status:'',batchId:null})
const claimFilters=reactive<any>({status:'',keyword:''})
const taskForm=reactive<any>({id:null,title:'',adjustType:'BONUS',periodType:'MONTH',month:new Date().toISOString().slice(0,7),year:new Date().getFullYear(),quarter:Math.floor(new Date().getMonth()/3)+1,batchId:null,deadline:null,maxClaimsPerEmployee:3,note:'',categoryIds:[],scopeMethods:['MANUAL'],scopeBatchIds:[],scopeBusinessUnitIds:[],scopeClassIds:[],employeeIds:[],version:0})
const reviewForm=reactive<any>({id:null,employeeName:'',categoryName:'',content:'',action:'APPROVE',awardedPoints:null,comment:''})
const entryForm=reactive<any>({categoryId:null,employeeIds:[],content:'',points:null})
const categoryForm=reactive<any>({id:null,adjustType:'BONUS',name:'',description:'',suggestedPoints:null,maxPoints:null,enabled:true,sortOrder:0})
const taskCategories=computed(()=>categories.value.filter(x=>x.adjust_type===(detail.value?.adjust_type||taskForm.adjustType)))
const participants=computed(()=>detail.value?.participants||[])
const scopeModeText:any={ALL:'全部员工',FILTER:'按条件筛选',MANUAL:'手动挑选','ALL+FILTER':'全部员工 + 条件筛选','ALL+MANUAL':'全部员工 + 手动挑选','FILTER+MANUAL':'条件筛选 + 手动挑选','ALL+FILTER+MANUAL':'全部员工 + 条件筛选 + 手动挑选',EMPTY:'未匹配到员工'}
const scopeModeLabel=computed(()=>scopeModeText[detail.value?.scope_mode]||detail.value?.scope_mode||'手动挑选')

async function loadCategories(){categories.value=(await api.get<any,Envelope<any[]>>('/evaluation/adjustment-categories')).data}
async function loadTasks(){loading.value=true;try{tasks.value=(await api.get<any,Envelope<any[]>>('/evaluation/adjustment-tasks',{params:{periodType:filters.periodType||undefined,status:filters.status||undefined,batchId:filters.batchId||undefined}})).data}finally{loading.value=false}}
async function selectTask(row:any){detail.value=(await api.get<any,Envelope<any>>(`/evaluation/adjustment-tasks/${row.id}`)).data;await loadClaims()}
async function loadClaims(){if(!detail.value)return;claims.value=(await api.get<any,Envelope<any[]>>(`/evaluation/adjustment-tasks/${detail.value.id}/claims`,{params:{status:claimFilters.status||undefined,keyword:claimFilters.keyword||undefined}})).data}
async function loadCandidates(){if(!taskForm.batchId){candidates.value=[];return}candidates.value=(await api.get<any,Envelope<any[]>>('/evaluation/adjustment-tasks/candidates',{params:{batchId:taskForm.batchId}})).data}
async function openCreate(type:'BONUS'|'DEDUCTION'){
  const batchId=batches.value[0]?.id||null
  Object.assign(taskForm,{id:null,title:'',adjustType:type,periodType:'MONTH',month:new Date().toISOString().slice(0,7),year:new Date().getFullYear(),quarter:Math.floor(new Date().getMonth()/3)+1,batchId,deadline:null,maxClaimsPerEmployee:3,note:'',categoryIds:[],version:0,scopeMethods:['ALL'],scopeBatchIds:batchId?[batchId]:[],scopeBusinessUnitIds:[],scopeClassIds:[],employeeIds:[]})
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
    if(taskForm.id)await selectTask({id:taskForm.id})
  }finally{saving.value=false}
}
async function publishTask(row:any){await ElMessageBox.confirm(`发布“${row.title}”？发布后参与人名单固定，员工即可申报。`,'发布加减分任务',{type:'warning'});await api.post(`/evaluation/adjustment-tasks/${row.id}/publish`,{version:row.version});ElMessage.success('任务已发布');await loadTasks();if(detail.value?.id===row.id)await selectTask(row)}
async function closeTask(row:any){await ElMessageBox.confirm('结束后员工不能再申报，未评定记录仍可继续评定。','结束申报');await api.post(`/evaluation/adjustment-tasks/${row.id}/close`,{version:row.version});ElMessage.success('已结束申报');await loadTasks();await selectTask(row)}
async function removeTask(row:any){await ElMessageBox.confirm('删除该任务草稿？','删除任务',{type:'warning'});await api.delete(`/evaluation/adjustment-tasks/${row.id}`,{params:{version:row.version}});ElMessage.success('已删除');if(detail.value?.id===row.id)detail.value=null;await loadTasks()}
function openReview(row:any){Object.assign(reviewForm,{id:row.id,employeeName:row.employee_name,categoryName:row.category_name,content:row.content,action:'APPROVE',awardedPoints:row.suggested_points||null,comment:''});const category=(detail.value?.categories||[]).find((x:any)=>x.id===row.category_id);if(category?.suggested_points)reviewForm.awardedPoints=category.suggested_points;claimOpen.value=true}
async function submitReview(){
  if(reviewForm.action==='APPROVE'&&reviewForm.awardedPoints==null)return ElMessage.warning('请填写通过分值')
  if(reviewForm.action==='REJECT'&&!reviewForm.comment.trim())return ElMessage.warning('驳回必须填写理由')
  saving.value=true
  try{await api.post(`/evaluation/adjustment-claims/${reviewForm.id}/review`,{action:reviewForm.action,awardedPoints:reviewForm.action==='APPROVE'?reviewForm.awardedPoints:null,comment:reviewForm.comment});ElMessage.success('评定已保存');claimOpen.value=false;await loadClaims();await loadTasks();if(detail.value)await selectTask(detail.value)}finally{saving.value=false}
}
async function revoke(row:any){const reason=(await ElMessageBox.prompt('撤销后该分数将从周期中移除，请填写原因','撤销已计分申报')).value;await api.post(`/evaluation/adjustment-claims/${row.id}/revoke`,{reason});ElMessage.success('已撤销');await loadClaims();if(detail.value)await selectTask(detail.value)}
function openEntry(){entryForm.categoryId=detail.value?.categories?.[0]?.id||null;entryForm.employeeIds=[];entryForm.content='';entryForm.points=null;entryOpen.value=true}
async function submitEntry(){
  if(!entryForm.categoryId)return ElMessage.warning('请选择类别')
  if(!entryForm.employeeIds.length)return ElMessage.warning('请选择员工')
  if(!entryForm.content.trim())return ElMessage.warning('请填写内容')
  if(entryForm.points==null||entryForm.points<=0)return ElMessage.warning('请填写分值')
  saving.value=true
  try{await api.post(`/evaluation/adjustment-tasks/${detail.value.id}/claims`,entryForm);ElMessage.success(detail.value.adjust_type==='DEDUCTION'?'扣分已生效':'加分已生效');entryOpen.value=false;await loadClaims();await loadTasks();await selectTask(detail.value)}finally{saving.value=false}
}
function openCategory(row?:any){Object.assign(categoryForm,row?{id:row.id,adjustType:row.adjust_type,name:row.name,description:row.description||'',suggestedPoints:row.suggested_points,maxPoints:row.max_points,enabled:!!row.enabled,sortOrder:row.sort_order}:{id:null,adjustType:'BONUS',name:'',description:'',suggestedPoints:null,maxPoints:null,enabled:true,sortOrder:0});categoryOpen.value=true}
async function saveCategory(){
  if(!categoryForm.name.trim())return ElMessage.warning('请填写类别名称')
  const body:any={adjustType:categoryForm.adjustType,name:categoryForm.name,description:categoryForm.description,suggestedPoints:categoryForm.suggestedPoints,maxPoints:categoryForm.maxPoints,enabled:categoryForm.enabled,sortOrder:categoryForm.sortOrder}
  if(categoryForm.id)await api.put(`/evaluation/adjustment-categories/${categoryForm.id}`,body);else await api.post('/evaluation/adjustment-categories',body)
  ElMessage.success('类别已保存');categoryOpen.value=false;await loadCategories()
}
async function removeCategory(row:any){await ElMessageBox.confirm('删除该类别？被任务或申报引用时只能停用。','删除类别',{type:'warning'});await api.delete(`/evaluation/adjustment-categories/${row.id}`);ElMessage.success('类别已删除');await loadCategories()}
async function onTaskBatchChange(){taskForm.scopeBatchIds=taskForm.batchId?[taskForm.batchId]:[];await loadCandidates();await refreshScopePreview()}
onMounted(async()=>{const [batch,units,classItems]=await Promise.all([api.get<any,Envelope<any[]>>('/batches'),loadEnabledBusinessUnits(),loadDictionaryValues('CLASS')]);batches.value=batch.data;businessUnits.value=units;classes.value=classItems;filters.batchId=batch.data[0]?.id||null;await Promise.all([loadCategories(),loadTasks()])})
</script>

<template>
<div class="evaluation-module-page" v-loading="loading">
  <header class="evaluation-page-head">
    <div><span class="eyebrow">综合评价 · 加分减分</span><h1>加减分任务</h1><p>加分走“任务发布 → 员工申报 → 管理员评定”，减分由管理员直接登记；评定通过后自动写入对应月度或季度评价。</p></div>
    <div class="evaluation-head-actions">
      <el-select v-model="filters.batchId" clearable filterable placeholder="全部批次" style="width:150px" @change="loadTasks"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select>
      <el-select v-model="filters.periodType" filterable clearable placeholder="全部周期" style="width:120px" @change="loadTasks"><el-option label="月度" value="MONTH"/><el-option label="季度" value="QUARTER"/></el-select>
      <el-select v-model="filters.status" filterable clearable placeholder="全部状态" style="width:120px" @change="loadTasks"><el-option label="草稿" value="DRAFT"/><el-option label="已发布" value="PUBLISHED"/><el-option label="已结束" value="CLOSED"/></el-select>
      <el-button @click="categoryOpen=true">类别维护</el-button>
      <el-button type="primary" @click="openCreate('BONUS')">新建加分任务</el-button>
      <el-button type="danger" plain @click="openCreate('DEDUCTION')">新建减分任务</el-button>
    </div>
  </header>

  <section class="evaluation-workspace">
    <div class="evaluation-workspace-head"><div><h2>任务列表</h2><p>发布时校验目标周期已有已发布评分方案，避免“评了分没处落”。</p></div></div>
    <el-table :data="tasks" empty-text="暂无加减分任务">
      <el-table-column label="任务" min-width="200"><template #default="s"><strong>{{s.row.title}}</strong><div class="evaluation-muted">{{s.row.note||''}}</div></template></el-table-column>
      <el-table-column label="类型" width="90"><template #default="s"><el-tag :type="s.row.adjust_type==='BONUS'?'success':'danger'" effect="plain">{{s.row.adjust_type==='BONUS'?'加分':'减分'}}</el-tag></template></el-table-column>
      <el-table-column label="周期" width="120"><template #default="s">{{s.row.period_type==='QUARTER'?'季度':'月度'}} {{s.row.period_key}}</template></el-table-column>
      <el-table-column prop="batch_name" label="批次" min-width="130"/>
      <el-table-column label="参与范围" width="130"><template #default="s">{{scopeModeText[s.row.scope_mode]||s.row.scope_mode||'手动挑选'}}</template></el-table-column>
      <el-table-column label="参与 / 申报 / 待评" width="150"><template #default="s">{{s.row.participant_count}} / {{s.row.claim_count}} / {{s.row.pending_count}}</template></el-table-column>
      <el-table-column label="状态" width="100"><template #default="s"><el-tag :type="s.row.status==='PUBLISHED'?'success':s.row.status==='CLOSED'?'info':'warning'" effect="plain">{{s.row.status==='PUBLISHED'?'已发布':s.row.status==='CLOSED'?'已结束':'草稿'}}</el-tag></template></el-table-column>
      <el-table-column label="操作" min-width="220" fixed="right"><template #default="s"><el-button link type="primary" @click="selectTask(s.row)">查看评定</el-button><el-button v-if="s.row.status==='DRAFT'" link @click="selectTask(s.row).then(openEdit)">编辑</el-button><el-button v-if="s.row.status==='DRAFT'" link type="primary" @click="publishTask(s.row)">发布</el-button><el-button v-if="s.row.status==='PUBLISHED'" link @click="closeTask(s.row)">结束</el-button><el-button v-if="s.row.status==='DRAFT'" link type="danger" @click="removeTask(s.row)">删除</el-button></template></el-table-column>
    </el-table>
  </section>

  <section v-if="detail" class="evaluation-workspace">
    <div class="evaluation-workspace-head"><div><h2>{{detail.title}} · 评定台</h2><p>周期 {{detail.period_key}}；范围方式 {{scopeModeLabel}}；参与 {{participants.length}} 人；已计分 {{detail.approvedCount}} 条。</p></div><div class="evaluation-head-actions"><el-select v-model="claimFilters.status" filterable clearable placeholder="全部状态" style="width:130px" @change="loadClaims"><el-option label="待评定" value="SUBMITTED"/><el-option label="已通过" value="APPROVED"/><el-option label="已驳回" value="REJECTED"/><el-option label="已撤回" value="WITHDRAWN"/></el-select><el-input v-model="claimFilters.keyword" placeholder="姓名／工号" clearable style="width:160px" @keyup.enter="loadClaims"/><el-button :disabled="!['PUBLISHED','CLOSED'].includes(detail.status)" type="primary" @click="openEntry">{{detail.adjust_type==='DEDUCTION'?'登记扣分':'直接加分'}}</el-button></div></div>
    <el-table :data="claims" empty-text="暂无申报记录">
      <el-table-column prop="employee_no" label="工号" width="150"/>
      <el-table-column prop="employee_name" label="姓名" width="100"/>
      <el-table-column prop="category_name" label="类别" min-width="130"/>
      <el-table-column prop="content" label="内容" min-width="260" show-overflow-tooltip/>
      <el-table-column label="来源" width="90"><template #default="s">{{s.row.source==='ADMIN'?'管理员登记':'员工申报'}}</template></el-table-column>
      <el-table-column label="状态" width="100"><template #default="s"><el-tag :type="s.row.status==='APPROVED'?'success':s.row.status==='SUBMITTED'?'warning':'info'" effect="plain">{{({SUBMITTED:'待评定',APPROVED:'已通过',REJECTED:'已驳回',WITHDRAWN:'已撤回',REVOKED:'已撤销'} as any)[s.row.status]}}</el-tag></template></el-table-column>
      <el-table-column label="计分" width="90"><template #default="s">{{s.row.awarded_points??'—'}}</template></el-table-column>
      <el-table-column prop="review_comment" label="评定意见" min-width="180" show-overflow-tooltip/>
      <el-table-column label="操作" width="150" fixed="right"><template #default="s"><el-button v-if="s.row.status==='SUBMITTED'" link type="primary" @click="openReview(s.row)">评定</el-button><el-button v-if="isAdmin&&s.row.status==='APPROVED'" link type="danger" @click="revoke(s.row)">撤销</el-button></template></el-table-column>
    </el-table>
  </section>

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

  <el-dialog v-model="entryOpen" :title="detail?.adjust_type==='DEDUCTION'?'登记扣分':'直接加分'" width="min(560px,94vw)">
    <el-alert title="直接登记会立即写入所选周期评价，并计入该周期加扣分上限。" type="info" :closable="false" show-icon/>
    <el-form label-position="top" style="margin-top:14px">
      <el-form-item label="类别" required><el-select v-model="entryForm.categoryId" filterable style="width:100%"><el-option v-for="c in (detail?.categories||[])" :key="c.id" :label="c.name" :value="c.id"/></el-select></el-form-item>
      <el-form-item label="员工" required><el-select v-model="entryForm.employeeIds" multiple filterable collapse-tags style="width:100%"><el-option v-for="p in participants" :key="p.employee_id" :label="`${p.employee_name_snapshot}（${p.employee_no_snapshot}）`" :value="p.employee_id"/></el-select></el-form-item>
      <el-form-item label="内容" required><el-input v-model="entryForm.content" type="textarea" :rows="3" maxlength="2000"/></el-form-item>
      <el-form-item label="分值" required><el-input-number v-model="entryForm.points" :min="0.01" :max="100" :precision="2" style="width:100%"/></el-form-item>
    </el-form>
    <template #footer><el-button @click="entryOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="submitEntry">确认登记</el-button></template>
  </el-dialog>

  <el-drawer v-model="categoryOpen" title="加减分类别维护" size="min(620px,96vw)">
    <div class="evaluation-workspace-head"><div><h3>类别清单</h3></div><el-button type="primary" size="small" @click="openCategory()">新增类别</el-button></div>
    <el-table :data="categories" empty-text="暂无类别">
      <el-table-column label="类型" width="85"><template #default="s"><el-tag :type="s.row.adjust_type==='BONUS'?'success':'danger'" effect="plain">{{s.row.adjust_type==='BONUS'?'加分':'减分'}}</el-tag></template></el-table-column>
      <el-table-column prop="name" label="名称" min-width="120"/>
      <el-table-column label="建议 / 上限" width="110"><template #default="s">{{s.row.suggested_points??'—'}} / {{s.row.max_points??'—'}}</template></el-table-column>
      <el-table-column label="状态" width="80"><template #default="s">{{s.row.enabled?'启用':'停用'}}</template></el-table-column>
      <el-table-column label="操作" width="130"><template #default="s"><el-button link @click="openCategory(s.row)">编辑</el-button><el-button link type="danger" @click="removeCategory(s.row)">删除</el-button></template></el-table-column>
    </el-table>
    <el-divider content-position="left">类别编辑</el-divider>
    <el-form label-position="top">
      <div style="display:flex;gap:12px"><el-form-item label="类型"><el-radio-group v-model="categoryForm.adjustType"><el-radio-button value="BONUS">加分</el-radio-button><el-radio-button value="DEDUCTION">减分</el-radio-button></el-radio-group></el-form-item><el-form-item label="排序"><el-input-number v-model="categoryForm.sortOrder" :min="0" :max="999"/></el-form-item></div>
      <el-form-item label="名称" required><el-input v-model="categoryForm.name" maxlength="64"/></el-form-item>
      <el-form-item label="说明"><el-input v-model="categoryForm.description" type="textarea" maxlength="500"/></el-form-item>
      <div style="display:flex;gap:12px"><el-form-item label="建议分值"><el-input-number v-model="categoryForm.suggestedPoints" :min="0" :max="100" :precision="2"/></el-form-item><el-form-item label="单项上限"><el-input-number v-model="categoryForm.maxPoints" :min="0" :max="100" :precision="2"/></el-form-item><el-form-item label="启用"><el-switch v-model="categoryForm.enabled"/></el-form-item></div>
      <el-button type="primary" @click="saveCategory">{{categoryForm.id?'保存修改':'新增类别'}}</el-button>
    </el-form>
  </el-drawer>
</div>
</template>

<style scoped>
.scope-block{width:100%;display:flex;flex-direction:column;gap:8px}
.scope-filters{display:flex;gap:10px;flex-wrap:wrap}
.scope-tip{font-size:12px;line-height:1.6}
.scope-count{font-size:13px;color:#223853}
.scope-count b{color:#c0392b;font-size:15px;margin:0 2px}
</style>
