<script setup lang="ts">
import {computed,onMounted,reactive,ref} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {scoreText} from '@/evaluation/model'
import {loadEnabledBusinessUnits,loadDictionaryValues} from '@/utils/masterData'
import EmptyState from '@/components/evaluation/EmptyState.vue'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatCard from '@/components/evaluation/StatCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import '@/styles/evaluation-center.css'

const route=useRoute(),router=useRouter()
const props=defineProps<{embedded?:boolean}>()
const tasks=ref<any[]>([]),batches=ref<any[]>([]),units=ref<any[]>([]),classes=ref<any[]>([]),stations=ref<any[]>([]),candidates=ref<any[]>([]),grades=ref<any[]>([]),selected=ref<any>()
const loading=ref(false),saving=ref(false),editorOpen=ref(false),gradeOpen=ref(false),fileInput=ref<HTMLInputElement>(),importRevision=ref(false),importReason=ref('')
const importDetail=ref<any>(),importBatches=ref<any[]>([]),importOpen=ref(false),editImportOpen=ref(false),importRow=reactive<any>({}),historyOpen=ref(false),historyRows=ref<any[]>([])
const filters=reactive<any>({month:String(route.query.month||new Date().toISOString().slice(0,7)),batchId:null})
const gradeFilters=reactive<any>({keyword:'',businessUnitId:null,classId:null,status:''})
const peopleFilters=reactive<any>({keyword:'',businessUnitId:null,classId:null,stationId:null})
const selectableCandidates=computed(()=>candidates.value.filter(x=>!x.conflict))
const importable=computed(()=>!!selected.value&&['ACTIVE','ENDED'].includes(selected.value.status))
const form=reactive<any>({id:null,name:'',batchId:null,month:filters.month,fullScore:100,defenseDate:null,note:'',employeeIds:[],version:0})
const grade=reactive<any>({employeeId:null,score:null,comment:'',revisionOf:null,revisionReason:'',employeeName:'',draftId:null})
const taskStates:any={DRAFT:'草稿',ACTIVE:'已启用',ENDED:'已结束',CANCELLED:'已取消'}
const gradeStates:any={NOT_ENTERED:'未录入',DRAFT:'草稿',VALID:'待发布',ERROR:'校验错误',PUBLISHED:'已发布',SUPERSEDED:'历史版本'}
const importStates:any={DRAFT:'待校验',VALID:'校验通过',ERROR:'校验错误',PUBLISHED:'已发布'}
const metricLabels:any={total:'本场人数',published:'已发布',drafts:'待发布草稿',pending:'未录入'}
const filteredGrades=computed(()=>{
  const q=gradeFilters.keyword.trim().toLowerCase()
  return grades.value.filter(row=>(!gradeFilters.businessUnitId||row.business_unit_id===gradeFilters.businessUnitId)&&(!gradeFilters.classId||row.class_id===gradeFilters.classId)&&(!q||`${row.employee_name} ${row.employee_no}`.toLowerCase().includes(q))&&(!gradeFilters.status||(row.status||'NOT_ENTERED')===gradeFilters.status))
})
const metrics=computed(()=>({total:grades.value.length,published:grades.value.filter(x=>x.status==='PUBLISHED').length,drafts:grades.value.filter(x=>['DRAFT','VALID'].includes(x.status)).length,pending:grades.value.filter(x=>!x.id||x.status==='NOT_ENTERED').length}))

function gradeState(row:any){return row.status||'NOT_ENTERED'}
function clearGradeFilters(){Object.assign(gradeFilters,{keyword:'',businessUnitId:null,classId:null,status:''})}
async function load(){
  loading.value=true
  try{
    tasks.value=(await api.get<any,Envelope<any[]>>('/evaluation/defenses/tasks',{params:{month:filters.month||undefined,batchId:filters.batchId||undefined}})).data
    if(selected.value)await openTask(tasks.value.find(x=>x.id===selected.value.id)||null)
    else if(route.query.taskId)await openTask(tasks.value.find(x=>x.id===Number(route.query.taskId))||null)
  }finally{loading.value=false}
}
async function candidatesLoad(){
  if(!form.batchId||!form.month){candidates.value=[];return}
  candidates.value=(await api.get<any,Envelope<any[]>>('/evaluation/defenses/tasks/employees',{params:{batchId:form.batchId,month:form.month,taskId:form.id||undefined,...Object.fromEntries(Object.entries(peopleFilters).filter(([,v])=>v!=null&&v!==''))}})).data
}
function create(){
  Object.assign(form,{id:null,name:'',batchId:filters.batchId||batches.value[0]?.id,month:filters.month,fullScore:100,defenseDate:null,note:'',employeeIds:[],version:0})
  Object.assign(peopleFilters,{keyword:'',businessUnitId:null,classId:null,stationId:null});editorOpen.value=true;void candidatesLoad()
}
async function editTask(row:any){
  Object.assign(form,{id:row.id,name:row.name,batchId:row.talent_batch_id,month:String(row.period_month).slice(0,7),fullScore:Number(row.full_score),defenseDate:row.defense_date,note:row.note||'',version:row.version})
  form.employeeIds=(await api.get<any,Envelope<any[]>>('/evaluation/defenses/tasks/'+row.id+'/participants')).data.filter(x=>x.active_flag).map(x=>x.id)
  Object.assign(peopleFilters,{keyword:'',businessUnitId:null,classId:null,stationId:null});editorOpen.value=true;await candidatesLoad()
}
function togglePerson(row:any,value:boolean){form.employeeIds=value?[...new Set([...form.employeeIds,row.id])]:form.employeeIds.filter((id:number)=>id!==row.id)}
function selectAll(){form.employeeIds=[...new Set([...form.employeeIds,...selectableCandidates.value.map(x=>x.id)])]}
async function saveTask(){
  if(!form.name.trim()||!form.batchId||!form.month||!form.employeeIds.length)return ElMessage.warning('请填写场次名称、批次、月份并选择参与人员')
  saving.value=true
  try{if(form.id)await api.put('/evaluation/defenses/tasks/'+form.id,{...form,employeeIds:[...form.employeeIds]});else await api.post('/evaluation/defenses/tasks',{...form,employeeIds:[...form.employeeIds]});ElMessage.success('场次草稿已保存');editorOpen.value=false;await load()}finally{saving.value=false}
}
async function action(row:any,action:string){
  const labels:any={activate:'启用',end:'结束',cancel:'取消',delete:'删除'}
  await ElMessageBox.confirm('确认'+labels[action]+'“'+row.name+'”？'+(['delete','cancel'].includes(action)?'该操作不可撤销。':''),'答辩场次',{type:['delete','cancel'].includes(action)?'warning':'info',confirmButtonText:'确认'+labels[action],cancelButtonText:'取消'})
  if(action==='delete')await api.delete('/evaluation/defenses/tasks/'+row.id,{params:{version:row.version}})
  else await api.post('/evaluation/defenses/tasks/'+row.id+'/'+action,{version:row.version})
  ElMessage.success('操作完成');await load()
}
async function openTask(row:any){
  selected.value=row;importDetail.value=undefined;clearGradeFilters()
  if(!row){grades.value=[];importBatches.value=[];return}
  const [g,b]=await Promise.all([api.get<any,Envelope<any[]>>('/evaluation/defenses/tasks/'+row.id+'/grades'),api.get<any,Envelope<any[]>>('/evaluation/defenses/tasks/'+row.id+'/imports')])
  grades.value=g.data;importBatches.value=b.data
}
function editGrade(row:any){
  Object.assign(grade,{employeeId:row.employee_id,employeeName:row.employee_name,score:row.score??null,comment:row.comment||'',revisionOf:row.status==='PUBLISHED'?row.id:row.revision_of||null,revisionReason:row.revision_reason||'',draftId:row.id,imported:row.import_batch_id!=null})
  gradeOpen.value=true
}
async function saveGrade(publish:boolean){
  if(grade.score==null)return ElMessage.warning('请填写答辩成绩')
  if(grade.revisionOf&&!grade.revisionReason.trim())return ElMessage.warning('请填写修订原因')
  saving.value=true
  try{
    const result=await api.post<any,Envelope<number>>('/evaluation/defenses/tasks/'+selected.value.id+'/grades',grade)
    if(publish)await api.post('/evaluation/defenses/tasks/grades/'+result.data+'/publish')
    ElMessage.success(publish?'答辩成绩已发布':'成绩草稿已保存');gradeOpen.value=false;await load()
  }finally{saving.value=false}
}
async function publishDraft(row:any){await ElMessageBox.confirm('确认校验并发布本人成绩？发布后进入对应月度评价。','发布成绩',{confirmButtonText:'校验并发布',cancelButtonText:'取消'});await api.post('/evaluation/defenses/tasks/grades/'+row.id+'/publish');ElMessage.success('已发布');await load()}
async function upload(event:Event){
  const input=event.target as HTMLInputElement,file=input.files?.[0];if(!file||!selected.value)return
  if(importRevision.value&&!importReason.value.trim()){input.value='';return ElMessage.warning('请填写导入修订原因')}
  const body=new FormData();body.append('file',file);saving.value=true
  try{
    importDetail.value=(await api.post<any,Envelope<any>>('/evaluation/defenses/tasks/'+selected.value.id+'/imports',body,{params:{revision:importRevision.value,revisionReason:importReason.value||undefined}})).data
    importBatches.value=(await api.get<any,Envelope<any[]>>('/evaluation/defenses/tasks/'+selected.value.id+'/imports')).data
    importOpen.value=true;ElMessage.success('已解析，请核对导入预览')
  }finally{input.value='';saving.value=false}
}
async function openImport(id:number){importDetail.value=(await api.get<any,Envelope<any>>('/evaluation/defenses/tasks/'+selected.value.id+'/imports/'+id)).data;importOpen.value=true}
function editRow(row:any){Object.assign(importRow,{...row});editImportOpen.value=true}
async function saveRow(){importDetail.value=(await api.put<any,Envelope<any>>('/evaluation/defenses/tasks/'+selected.value.id+'/imports/'+importDetail.value.id+'/rows/'+importRow.id,importRow)).data;editImportOpen.value=false}
async function validateImport(){importDetail.value=(await api.post<any,Envelope<any>>('/evaluation/defenses/tasks/'+selected.value.id+'/imports/'+importDetail.value.id+'/validate')).data}
async function publishImport(){
  await ElMessageBox.confirm('确认当前场次整批成绩无误并发布？','发布导入',{confirmButtonText:'整批发布',cancelButtonText:'取消'});saving.value=true
  try{await api.post('/evaluation/defenses/tasks/'+selected.value.id+'/imports/'+importDetail.value.id+'/publish');ElMessage.success('整批成绩已发布');importOpen.value=false;await load()}finally{saving.value=false}
}
async function history(row:any){historyRows.value=(await api.get<any,Envelope<any[]>>('/evaluation/defenses/tasks/'+selected.value.id+'/history',{params:{employeeId:row.employee_id}})).data;historyOpen.value=true}
async function download(path:string,name:string){const blob=await api.get<any,Blob>(path,{responseType:'blob'}),url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download=name;a.click();URL.revokeObjectURL(url)}
onMounted(async()=>{
  const [b,u,c,s]=await Promise.all([api.get<any,Envelope<any[]>>('/batches'),loadEnabledBusinessUnits(),loadDictionaryValues('CLASS'),api.get<any,Envelope<any[]>>('/stations')])
  batches.value=b.data;units.value=u;classes.value=c;stations.value=s.data;await load()
})
</script>
<template>
<div class="ev-page" v-loading="loading">
  <PageHeader :eyebrow="props.embedded?undefined:'综合评价 · 执行'" :title="props.embedded?'月度答辩场次':'答辩'" :description="props.embedded?undefined:'按月创建答辩场次，由管理员录入或导入最终成绩；发布后进入对应月度评价。'">
    <template #actions>
      <el-button v-if="!props.embedded" @click="router.push({path:'/evaluation/run/defenses',query:{period:'quarter'}})">季度答辩场次</el-button>
      <el-date-picker v-model="filters.month" type="month" value-format="YYYY-MM" :clearable="false" @change="load"/>
      <el-button @click="download('/evaluation/defenses/tasks/template','答辩成绩导入模板.xlsx')">下载模板</el-button>
      <el-checkbox v-model="importRevision">修订已有成绩</el-checkbox>
      <el-input v-if="importRevision" v-model="importReason" placeholder="导入修订原因" maxlength="1000" style="width:160px"/>
      <el-button type="primary" :disabled="!importable" @click="fileInput?.click()">导入答辩成绩</el-button>
      <el-button :disabled="!selected" @click="download('/evaluation/defenses/tasks/'+selected.id+'/export','答辩成绩.xlsx')">导出</el-button>
      <el-button type="primary" @click="create">新建答辩场次</el-button>
      <input ref="fileInput" type="file" accept=".xlsx,.xls" hidden @change="upload"/>
    </template>
  </PageHeader>
  <SectionCard title="答辩场次与成绩">
    <div class="defense-filters">
      <el-select v-model="filters.batchId" clearable filterable placeholder="全部培养批次" aria-label="培养批次" @change="load"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select>
      <el-select v-model="gradeFilters.businessUnitId" clearable filterable placeholder="全部板块" aria-label="板块"><el-option v-for="u in units" :key="u.id" :label="u.name" :value="u.id"/></el-select>
      <el-select v-model="gradeFilters.classId" clearable filterable placeholder="全部班级" aria-label="班级"><el-option v-for="c in classes" :key="c.id" :label="c.label" :value="c.id"/></el-select>
      <el-input v-model="gradeFilters.keyword" placeholder="姓名／工号" aria-label="姓名或工号" clearable/>
      <el-select v-model="gradeFilters.status" clearable filterable placeholder="全部状态" aria-label="成绩状态"><el-option v-for="code in ['NOT_ENTERED','DRAFT','VALID','PUBLISHED']" :key="code" :label="gradeStates[code]" :value="code"/></el-select>
      <el-button type="primary" @click="load">查询</el-button>
    </div>
    <div v-if="tasks.length" class="defense-stages">
      <article v-for="task in tasks" :key="task.id" class="defense-stage" :class="{active:selected?.id===task.id}" @click="openTask(task)">
        <div><strong>{{task.name}}</strong><StatusTag :status="task.status" :label="taskStates[task.status]"/></div>
        <p>{{task.batch_name}} · {{String(task.period_month).slice(0,7)}} · 参与 {{task.participant_count}} 人</p>
        <el-button v-if="task.status==='DRAFT'" link type="primary" @click.stop="editTask(task)">编辑</el-button>
        <el-button v-if="task.status==='DRAFT'" link type="primary" @click.stop="action(task,'activate')">启用</el-button>
        <el-button v-if="task.status==='DRAFT'" link type="danger" @click.stop="action(task,'delete')">删除</el-button>
        <el-button v-if="task.status==='ACTIVE'" link @click.stop="action(task,'end')">结束</el-button>
        <el-button v-if="['DRAFT','ACTIVE'].includes(task.status)" link type="danger" @click.stop="action(task,'cancel')">取消</el-button>
      </article>
    </div>
    <EmptyState v-else title="当前月份还没有答辩场次" description="先创建场次并选择参与人员，启用后即可录入或导入成绩。">
      <template #action><el-button type="primary" @click="create">新建答辩场次</el-button></template>
    </EmptyState>
    <el-alert v-if="!selected" title="请在上方选择一个答辩场次" description="同一员工同月只能参加一个场次；成绩发布后进入对应月度评价。" type="info" :closable="false"/>
    <template v-else>
      <p class="ev-note">{{selected.name}} · {{selected.batch_name}} · {{String(selected.period_month).slice(0,7)}} · 满分 {{scoreText(selected.full_score)}} · {{selected.note||'无场次说明'}}</p>
      <div class="ev-stat-grid defense-summary"><StatCard v-for="(value,key) in metrics" :key="key" :label="metricLabels[key]" :value="value" tone="primary"/></div>
      <el-table :data="filteredGrades" empty-text="暂无人员">
        <el-table-column prop="employee_no" label="工号" min-width="150"/>
        <el-table-column prop="employee_name" label="姓名" min-width="100"/>
        <el-table-column prop="business_unit_name" label="板块" min-width="120"/>
        <el-table-column prop="class_name" label="班级" min-width="120"/>
        <el-table-column prop="employee_name" label="答辩场次" min-width="150"><template #default>{{selected.name}}</template></el-table-column>
        <el-table-column label="对应月评" width="110"><template #default>{{String(selected.period_month).slice(0,7)}}</template></el-table-column>
        <el-table-column label="成绩／满分" min-width="130"><template #default="s">{{scoreText(s.row.score)}} / {{scoreText(selected.full_score)}}</template></el-table-column>
        <el-table-column label="状态" width="110"><template #default="s"><StatusTag :status="gradeState(s.row)" :label="gradeStates[gradeState(s.row)]"/></template></el-table-column>
        <el-table-column label="来源" width="110"><template #default="s">{{s.row.id?(s.row.import_batch_id?'Excel导入':'人工录入'):'—'}}</template></el-table-column>
        <el-table-column prop="updated_at" label="更新时间" min-width="160"/>
        <el-table-column label="操作" min-width="190" fixed="right"><template #default="s"><el-button v-if="importable" link @click="editGrade(s.row)">{{s.row.status==='PUBLISHED'?'修订':'录入／编辑'}}</el-button><el-button v-if="['DRAFT','VALID'].includes(s.row.status)&&!s.row.import_batch_id&&importable" link type="primary" @click="publishDraft(s.row)">校验发布</el-button><el-button v-if="s.row.id" link @click="history(s.row)">历史</el-button></template></el-table-column>
      </el-table>
      <div v-if="importBatches.length" class="defense-filters import-history"><span>导入批次</span><el-button v-for="b in importBatches" :key="b.id" @click="openImport(b.id)">#{{b.id}} {{b.original_filename}} · {{importStates[b.status]||b.status}}</el-button></div>
    </template>
  </SectionCard>
  <el-dialog v-model="editorOpen" :title="form.id?'编辑答辩场次':'新建答辩场次'" width="min(960px,95vw)" :close-on-click-modal="false">
    <el-form label-position="top"><div class="defense-filters"><el-form-item label="场次名称" required><el-input v-model="form.name" maxlength="128"/></el-form-item><el-form-item label="培养批次" required><el-select v-model="form.batchId" filterable @change="form.employeeIds=[];candidatesLoad()"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select></el-form-item><el-form-item label="计分月份" required><el-date-picker v-model="form.month" type="month" value-format="YYYY-MM" :clearable="false" @change="form.employeeIds=[];candidatesLoad()"/></el-form-item><el-form-item label="答辩满分" required><el-input-number v-model="form.fullScore" :min="0.01" :max="999.99" :precision="2"/></el-form-item><el-form-item label="答辩日期"><el-date-picker v-model="form.defenseDate" type="date" value-format="YYYY-MM-DD"/></el-form-item></div><el-form-item label="场次说明"><el-input v-model="form.note" type="textarea" maxlength="1000"/></el-form-item>
      <div class="defense-filters people-filters"><el-select v-model="form.batchId" aria-label="人员培养批次" filterable placeholder="培养批次" @change="form.employeeIds=[];candidatesLoad()"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select><el-select v-model="peopleFilters.businessUnitId" filterable clearable placeholder="全部板块" @change="candidatesLoad"><el-option v-for="u in units" :key="u.id" :label="u.name" :value="u.id"/></el-select><el-select v-model="peopleFilters.classId" filterable clearable placeholder="全部班级" @change="candidatesLoad"><el-option v-for="c in classes" :key="c.id" :label="c.label" :value="c.id"/></el-select><el-select v-model="peopleFilters.stationId" filterable clearable placeholder="全部站点" @change="candidatesLoad"><el-option v-for="s in stations" :key="s.id" :label="s.name" :value="s.id"/></el-select><el-input v-model="peopleFilters.keyword" clearable placeholder="姓名或工号" @keyup.enter="candidatesLoad" @clear="candidatesLoad"/><el-button @click="candidatesLoad">查询人员</el-button></div>
      <div class="defense-filters"><span>共 {{candidates.length}} 人，可选 {{selectableCandidates.length}} 人；已选 {{form.employeeIds.length}} 人（同批次内切换筛选保留）</span><el-button :disabled="!selectableCandidates.length" @click="selectAll">全选</el-button><el-button @click="form.employeeIds=[]">清空已选</el-button></div>
      <el-table :data="candidates" row-key="id" max-height="300"><el-table-column label="选择" width="70"><template #default="s"><el-checkbox :model-value="form.employeeIds.includes(s.row.id)" :disabled="!!s.row.conflict" @change="(v:any)=>togglePerson(s.row,!!v)"/></template></el-table-column><el-table-column prop="employee_no" label="工号"/><el-table-column prop="employee_name" label="姓名"/><el-table-column prop="business_unit_name" label="板块"/><el-table-column prop="class_name" label="班级"/><el-table-column prop="station_name" label="站点"/><el-table-column prop="conflict_task_name" label="同月冲突场次"/></el-table>
      <el-alert title="切换培养批次或计分月份会清空已选人员；启用后计分月份、满分和人员锁定，后续新增员工不会自动加入。" type="info" :closable="false"/>
    </el-form><template #footer><el-button @click="editorOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="saveTask">保存场次草稿</el-button></template>
  </el-dialog>
  <el-drawer v-model="gradeOpen" title="录入答辩最终成绩" size="min(520px,95vw)"><el-form label-position="top"><el-form-item label="员工">{{grade.employeeName}}</el-form-item><el-form-item label="答辩场次">{{selected?.name}} · 对应月评 {{String(selected?.period_month||'').slice(0,7)}}</el-form-item><el-form-item :label="`答辩成绩（满分 ${scoreText(selected?.full_score)}）`"><el-input-number v-model="grade.score" :min="0" :max="Number(selected?.full_score||0)" :precision="2" :step="0.01"/></el-form-item><el-form-item label="评价意见"><el-input v-model="grade.comment" type="textarea" :rows="5" maxlength="1000"/></el-form-item><el-form-item v-if="grade.revisionOf" label="成绩修订原因" required><el-input v-model="grade.revisionReason" type="textarea" maxlength="1000"/></el-form-item><el-alert v-if="grade.revisionOf" title="原正式月评在关联修订审核通过前保持有效。" :closable="false"/><div class="defense-filters"><el-button @click="saveGrade(false)" :loading="saving">保存草稿</el-button><el-button type="primary" @click="saveGrade(true)" :loading="saving">校验并发布</el-button></div></el-form></el-drawer>
  <el-dialog v-model="importOpen" title="答辩成绩导入校验" width="min(1000px,96vw)"><el-alert :title="`#${importDetail?.id} ${importDetail?.original_filename||''}；工号精确匹配，空成绩不计作零分。`" :closable="false"/><el-table :data="importDetail?.rows" max-height="460"><el-table-column prop="row_no" label="行号" width="65"/><el-table-column prop="employee_no" label="工号"/><el-table-column prop="employee_name" label="姓名"/><el-table-column prop="raw_score" label="原始成绩"/><el-table-column prop="error_message" label="错误原因" min-width="250"/><el-table-column label="操作"><template #default="s"><el-button v-if="importDetail?.status==='DRAFT'&&importable" link @click="editRow(s.row)">修正</el-button></template></el-table-column></el-table><template #footer><el-button v-if="importDetail?.status==='DRAFT'" @click="validateImport">重新校验</el-button><el-button v-if="importDetail?.status==='DRAFT'" type="primary" :disabled="!importable||importDetail.rows.some((r:any)=>r.status!=='VALID')" :loading="saving" @click="publishImport">审核发布</el-button></template></el-dialog>
  <el-dialog v-model="editImportOpen" title="修正导入行" width="min(520px,95vw)"><el-form label-position="top"><el-form-item label="工号"><el-input v-model="importRow.employee_no"/></el-form-item><el-form-item label="姓名"><el-input v-model="importRow.employee_name"/></el-form-item><el-form-item label="原始成绩（空值与0分不同）"><el-input v-model="importRow.raw_score"/></el-form-item><el-form-item label="评价意见"><el-input v-model="importRow.comment"/></el-form-item></el-form><template #footer><el-button @click="editImportOpen=false">取消</el-button><el-button type="primary" @click="saveRow">保存并重新校验</el-button></template></el-dialog>
  <el-dialog v-model="historyOpen" title="答辩成绩修订历史" width="min(800px,95vw)"><el-table :data="historyRows"><el-table-column prop="version" label="版本"/><el-table-column label="成绩"><template #default="s">{{scoreText(s.row.score)}}</template></el-table-column><el-table-column label="状态"><template #default="s">{{gradeStates[s.row.status]||s.row.status}}</template></el-table-column><el-table-column prop="revision_reason" label="修订原因"/><el-table-column prop="creator_name" label="录入人"/><el-table-column prop="published_at" label="发布时间" min-width="170"/></el-table></el-dialog>
</div>
</template>
<style scoped>.defense-filters{display:flex;align-items:center;flex-wrap:nowrap;gap:10px;overflow-x:auto;padding-bottom:6px;margin-bottom:18px}.defense-filters>*{flex:0 0 140px;min-width:140px;width:140px}.defense-filters>.el-date-editor{flex-basis:150px;width:150px}.defense-filters>.el-input{flex-basis:180px;width:180px}.defense-filters>.el-button{flex:0 0 auto;min-width:0;width:auto}.defense-stages{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px;margin:6px 0 18px}.defense-stage{padding:16px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface-muted);cursor:pointer}.defense-stage.active{border-color:var(--app-primary);background:var(--app-primary-soft);box-shadow:0 0 0 1px var(--app-primary-border) inset}.defense-stage>div{display:flex;justify-content:space-between;align-items:center;gap:8px}.defense-stage strong{font-size:var(--ev-font-body);color:var(--ev-text-strong)}.defense-stage p{font-size:var(--ev-font-hint);color:var(--ev-text-muted);margin:9px 0}.defense-summary{margin:18px 0}@media(max-width:850px){.defense-stages{grid-template-columns:repeat(2,minmax(0,1fr))}}</style>
