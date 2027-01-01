<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {CopyDocument,Delete,Plus,Setting,SwitchButton} from '@element-plus/icons-vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {useAuthStore} from '@/stores/auth'
import {componentDefinitions,emptyTemplate,monthText,quarterStartMonth,schemeStatus} from '@/evaluation/model'
import {detailComponents,schemeDetailRows,templateDetailRows} from '@/evaluation/detail'
import {defaultDueAt,dueAtText,normalizeDueAt,periodOfRow,schemesOfPeriod,templatePayload,visibleTemplateFields} from '@/evaluation/template'
import {componentBlockedByRole,qualitativeConflicts,qualitativeDimensionDefinitions,qualitativeDimensionTotal,qualitativePushRoles,qualitativeRoleSelected,qualitativeValidationError,roleBlockedByComponent} from '@/evaluation/qualitative'
import {EXAM_MONTH_BUCKETS,examMonthBucketLabel,examOptionLabel,examSourceCode,examSourceKind,filterExamOptions} from '@/evaluation/examSource'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import ErrorState from '@/components/evaluation/ErrorState.vue'
import StatCard from '@/components/evaluation/StatCard.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import EmptyState from '@/components/evaluation/EmptyState.vue'
import '@/styles/evaluation-center.css'

const auth=useAuthStore()
const canManage=computed(()=>auth.can('evaluation:manage'))
const templates=ref<any[]>([]),schemes=ref<any[]>([]),batches=ref<any[]>([]),loading=ref(false),saving=ref(false)
const detailOpen=ref(false),detailKind=ref<'TEMPLATE'|'SCHEME'>('TEMPLATE'),detailRecord=ref<any>(null),detailRows=ref<any[]>([]),detailComponentRows=ref<any[]>([])
const detailTaskWeights=computed(()=>detailRecord.value?.taskSourceWeights||[])
const detailExamWeights=computed(()=>detailRecord.value?.examSourceWeights||[])
const sourceOptions=reactive<{tasks:any[];exams:any[];examMonthBuckets:string[]}>({tasks:[],exams:[],examMonthBuckets:[...EXAM_MONTH_BUCKETS]})
const examMonthFilter=ref<string[]>([])
const examMonthBuckets=computed(()=>sourceOptions.examMonthBuckets.length?sourceOptions.examMonthBuckets:[...EXAM_MONTH_BUCKETS])
// 月份分段过滤只缩小可选列表；已选考试即使被过滤掉也继续显示，避免误清空已保存配置。
const examChoices=computed(()=>{
  const filtered=filterExamOptions(sourceOptions.exams,examMonthFilter.value)
  const selected=new Set(editor.examSourceWeights.map((row:any)=>examSourceCode(row)))
  const kept=sourceOptions.exams.filter((option:any)=>selected.has(option.sourceCode)&&!filtered.includes(option))
  return [...filtered,...kept]
})
const templatePeriod=ref<'MONTH'|'QUARTER'>('QUARTER')
const activeTab=ref<string>('TEMPLATE')
const editorOpen=ref(false),editingId=ref<number>(),editor=reactive<any>(emptyTemplate())
const applyOpen=ref(false),application=reactive<any>({templateId:null,batchId:null,businessUnitId:null,effectiveMonth:new Date().toISOString().slice(0,7),quarterYear:Number(new Date().toISOString().slice(0,4)),quarterNo:Math.floor(new Date().getMonth()/3)+1,dueAt:'' as string})
/** 应用模板时的板块下拉：只列该批次下实际有在职员工的板块（模板本身不绑定板块）。 */
const applyUnits=ref<any[]>([])
const deadlineOpen=ref(false),deadlineSaving=ref(false),deadlineRow=ref<any>(null),deadlineAt=ref<string>('')
const activeDefinitions=componentDefinitions
const weightTotal=computed(()=>Number(activeDefinitions.reduce((sum,item)=>sum+(editor[item.enabled]?Number(editor[item.weight]||0):0),0).toFixed(2)))
const activeTemplates=computed(()=>templates.value.filter(x=>x.status==='ACTIVE'&&periodOf(x)===templatePeriod.value))
const visibleTemplates=computed(()=>templates.value.filter(x=>periodOf(x)===templatePeriod.value))
const draftSchemes=computed(()=>schemesOfPeriod(schemes.value.filter(x=>x.status==='DRAFT'),templatePeriod.value))
const publishedSchemes=computed(()=>schemesOfPeriod(schemes.value.filter(x=>x.status!=='DRAFT'),templatePeriod.value))
const visibleFields=computed(()=>visibleTemplateFields(editor.periodType==='QUARTER'?'QUARTER':'MONTH'))
const applyTemplateRow=computed(()=>templates.value.find(x=>x.id===application.templateId))
const applyPeriod=computed(()=>periodOf(applyTemplateRow.value))
/** 应用模板时的默认截止时刻：本周期最后一天 23:59:59，直接确认即可。 */
const applyDueDefault=computed(()=>{
  if(applyPeriod.value==='QUARTER')return defaultDueAt(Number(application.quarterYear),Number(application.quarterNo||1)*3-2,'QUARTER')
  const month=String(application.effectiveMonth||'').match(/^(\d{4})-(\d{2})$/)
  return month?defaultDueAt(Number(month[1]),Number(month[2]),'MONTH'):''
})
const examWeightTotal=computed(()=>sourceWeightTotal('examSourceWeights'))
const taskWeightTotal=computed(()=>sourceWeightTotal('taskSourceWeights'))
const qualitativeTotal=computed(()=>qualitativeDimensionTotal(editor.qualitativeDimensions))
const qualitativeConflictText=computed(()=>{
  const conflicts=qualitativeConflicts(editor)
  return conflicts.length?`同一批评分人不能既走既有维度又走定性评价，否则会重复打分。当前冲突：${conflicts.map(x=>`${x.roleLabel} → ${x.componentLabel}`).join('；')}。请二选一解决后再保存。`:''
})

function periodOf(row:any){return periodOfRow(row)}

function truthy(value:any){return value===true||value===1||value==='1'}
function resetEditor(value:any=emptyTemplate()){Object.keys(editor).forEach(key=>delete editor[key]);Object.assign(editor,value)}
function openCreate(){editingId.value=undefined;resetEditor();editor.periodType=templatePeriod.value;editorOpen.value=true}
function fromRow(row:any){const value:any={periodType:periodOf(row),name:row.name,description:row.description||'',stationAggregationMode:row.station_aggregation_mode||'AUTO_BY_DAYS',bonusCap:Number(row.bonus_cap),deductionCap:Number(row.deduction_cap),quarterBonusCap:Number(row.quarter_bonus_cap??10),quarterDeductionCap:Number(row.quarter_deduction_cap??10),examSourceWeights:(row.examSourceWeights||[]).map((x:any)=>({sourceCode:examSourceCode(x),weight:Number(x.weight)})),taskSourceWeights:(row.taskSourceWeights||[]).map((x:any)=>({sourceId:Number(x.sourceId),weight:Number(x.weight)}))};for(const item of componentDefinitions){const prefix=item.code.toLowerCase();value[item.enabled]=truthy(row[`${prefix}_enabled`]);value[item.weight]=Number(row[`${prefix}_weight`]||0);value[item.maxScore]=Number(row[`${prefix}_max_score`]||100)}value.qualitativeAdjustK=row.qualitative_adjust_k===null||row.qualitative_adjust_k===undefined?1:Number(row.qualitative_adjust_k);value.qualitativeDimensions=(row.qualitativeDimensions||[]).map((x:any)=>({dimensionCode:x.dimensionCode,label:x.label||'',weight:Number(x.weight)}));value.qualitativeRoles=(row.qualitativeRoles||[]).map((x:any)=>({roleCode:x.roleCode,tagEnabled:truthy(x.tagEnabled)}));return value}
function openEdit(row:any){editingId.value=row.id;resetEditor({...emptyTemplate(),...fromRow(row)});editorOpen.value=true}
function toggle(item:any){if(!editor[item.enabled])editor[item.weight]=0;else if(Number(editor[item.weight])<=0)editor[item.weight]=10;if(item.code==='QUALITATIVE')syncQualitativeDimensions()}
/** 四维子权重没有默认值：勾上定性评价只补齐四个空行，必须由用户填写到合计 100%。 */
function syncQualitativeDimensions(){
  if(!editor.qualitativeEnabled){editor.qualitativeDimensions=[];editor.qualitativeRoles=[];return}
  const existing=new Map<string,any>((editor.qualitativeDimensions||[]).map((x:any)=>[x.dimensionCode,x]))
  editor.qualitativeDimensions=qualitativeDimensionDefinitions.map(item=>({dimensionCode:item.code,label:item.label,weight:existing.get(item.code)?.weight}))
  editor.qualitativeRoles=editor.qualitativeRoles||[]
}
function qualitativeWeightOf(code:string){const row=(editor.qualitativeDimensions||[]).find((x:any)=>x.dimensionCode===code);return row?row.weight:undefined}
function setQualitativeWeight(code:string,value:number|undefined){const row=(editor.qualitativeDimensions||[]).find((x:any)=>x.dimensionCode===code);if(row)row.weight=value}
function roleRow(roleCode:string){return (editor.qualitativeRoles||[]).find((x:any)=>x.roleCode===roleCode)}
function toggleQualitativeRole(roleCode:string,checked:any){const roles:any[]=editor.qualitativeRoles||[];if(checked){if(!roles.some(x=>x.roleCode===roleCode))editor.qualitativeRoles=[...roles,{roleCode,tagEnabled:false}]}else editor.qualitativeRoles=roles.filter(x=>x.roleCode!==roleCode)}
function setQualitativeRoleTag(roleCode:string,value:any){editor.qualitativeRoles=(editor.qualitativeRoles||[]).map((x:any)=>x.roleCode===roleCode?{...x,tagEnabled:Boolean(value)}:x)}
const loadError=ref('')
async function load(){
  loadError.value='';loading.value=true
  try{
    const requests:any[]=[api.get<any,Envelope<any[]>>('/evaluation/templates'),api.get<any,Envelope<any[]>>('/evaluation/schemes'),api.get<any,Envelope<any[]>>('/batches')]
    if(canManage.value)requests.push(api.get<any,Envelope<any>>('/evaluation/source-options'))
    const [templateResponse,schemeResponse,batchResponse,sourceResponse]=await Promise.all(requests)
    templates.value=templateResponse.data;schemes.value=schemeResponse.data;batches.value=batchResponse.data.filter((x:any)=>truthy(x.enabled))
    if(sourceResponse){sourceOptions.tasks=sourceResponse.data.tasks;sourceOptions.exams=sourceResponse.data.exams;if(sourceResponse.data.examMonthBuckets?.length)sourceOptions.examMonthBuckets=sourceResponse.data.examMonthBuckets}
  }catch(error:any){loadError.value=error?.response?.data?.message||'模板与方案加载失败，请稍后重试'}
  finally{loading.value=false}
}
async function openDetail(kind:'TEMPLATE'|'SCHEME',row:any){detailKind.value=kind;const data=(await api.get<any,Envelope<any>>(kind==='TEMPLATE'?`/evaluation/templates/${row.id}`:`/evaluation/schemes/${row.id}`)).data;detailRecord.value=data;detailRows.value=kind==='TEMPLATE'?templateDetailRows(data):schemeDetailRows(data);detailComponentRows.value=detailComponents(data);detailOpen.value=true}
function sourceWeightTotal(key:'examSourceWeights'|'taskSourceWeights'){return Number((editor[key]||[]).reduce((sum:number,x:any)=>sum+Number(x.weight||0),0).toFixed(2))}
function addSourceWeight(key:'examSourceWeights'|'taskSourceWeights'){editor[key].push(key==='examSourceWeights'?{sourceCode:null,weight:10}:{sourceId:null,weight:10})}
function removeSourceWeight(key:'examSourceWeights'|'taskSourceWeights',index:number){editor[key].splice(index,1)}
async function save(){if(!editor.name.trim())return ElMessage.warning('请输入模板名称');if(weightTotal.value!==100)return ElMessage.warning('启用项权重合计必须为100%');const qualitativeError=qualitativeValidationError(editor);if(qualitativeError)return ElMessage.warning(qualitativeError);if(examWeightTotal.value>100||taskWeightTotal.value>100)return ElMessage.warning('任务或考试已指定权重不能超过100%');if(editor.taskSourceWeights.some((x:any)=>!x.sourceId)||editor.examSourceWeights.some((x:any)=>!x.sourceCode))return ElMessage.warning('请完整选择需要单独赋权的任务或考试');if(new Set(editor.taskSourceWeights.map((x:any)=>x.sourceId)).size!==editor.taskSourceWeights.length)return ElMessage.warning('同一个任务不能重复配置权重');const examCodes=editor.examSourceWeights.map((x:any)=>examSourceCode(x));if(new Set(examCodes).size!==examCodes.length)return ElMessage.warning('同一场考试不能重复配置权重');const payload=templatePayload(editor.periodType==='QUARTER'?'QUARTER':'MONTH',editor);saving.value=true;try{if(editingId.value)await api.put(`/evaluation/templates/${editingId.value}`,payload);else await api.post('/evaluation/templates',payload);ElMessage.success(editingId.value?'模板已更新，既有月份方案不受影响':'评价模板已创建');editorOpen.value=false;await load()}finally{saving.value=false}}
async function copy(row:any){const id=(await api.post<any,Envelope<number>>(`/evaluation/templates/${row.id}/copy`)).data;await load();const created=templates.value.find(x=>x.id===id);if(created)openEdit(created);ElMessage.success('已复制为独立模板，请修改名称和规则')}
async function removeTemplate(row:any){await ElMessageBox.confirm(`删除“${row.name}”后不能再用于新月份，已应用方案和历史结果不会改变。`,'删除评价模板',{type:'warning',confirmButtonText:'删除',cancelButtonText:'取消'});await api.delete(`/evaluation/templates/${row.id}`);ElMessage.success('模板已删除');await load()}
function openApply(row?:any){templatePeriod.value=row?periodOf(row):templatePeriod.value;const candidates=templates.value.filter(x=>x.status==='ACTIVE'&&periodOf(x)===templatePeriod.value);application.templateId=row?.id||candidates[0]?.id||null;application.batchId=null;application.businessUnitId=null;applyUnits.value=[];application.effectiveMonth=new Date().toISOString().slice(0,7);application.quarterYear=Number(new Date().toISOString().slice(0,4));application.quarterNo=Math.floor(new Date().getMonth()/3)+1;application.dueAt=applyDueDefault.value;applyOpen.value=true}
/** 选批次后加载该批次实际有人的板块，并默认选人数最多的那个；清空表示不限板块。 */
async function loadApplyUnits(){
  application.businessUnitId=null;applyUnits.value=[]
  if(!application.batchId)return
  const response=await api.get<any,Envelope<any[]>>('/evaluation/templates/apply-units',{params:{batchId:application.batchId}})
  applyUnits.value=response.data||[]
  if(applyUnits.value.length)application.businessUnitId=applyUnits.value[0].id
}
watch(()=>application.batchId,loadApplyUnits)
async function applyTemplate(){const period=applyPeriod.value;if(!application.templateId||!application.batchId)return ElMessage.warning('请选择模板和批次');let body:any;if(period==='QUARTER'){const quarter=application.quarterYear+'-Q'+application.quarterNo;body={templateId:application.templateId,batchId:application.batchId,businessUnitId:application.businessUnitId??null,effectiveMonth:quarterStartMonth(quarter),effectiveQuarter:quarter,dueAt:application.dueAt||null}}else{if(!application.effectiveMonth)return ElMessage.warning('请选择生效月份');body={templateId:application.templateId,batchId:application.batchId,businessUnitId:application.businessUnitId??null,effectiveMonth:application.effectiveMonth,dueAt:application.dueAt||null}}const unitLabel=applyUnits.value.find(x=>x.id===application.businessUnitId)?.name||'不限板块';await ElMessageBox.confirm(`应用后将立即发布${period==='QUARTER'?'季度':'月度'}方案（板块：${unitLabel}），并自动为 ${period==='QUARTER'?application.quarterYear+'-Q'+application.quarterNo:application.effectiveMonth} 生成评价草稿与评分任务（截止时间 ${dueAtText(application.dueAt)}）；评分人马上就能看到待办。确认继续吗？`,'应用并发布方案',{type:'warning'});await api.post('/evaluation/templates/apply',{...body,publish:true});ElMessage.success('方案已发布，评价草稿与评分任务已自动生成');applyOpen.value=false;await load()}
function openDeadline(row:any){deadlineRow.value=row;deadlineAt.value=normalizeDueAt(row.due_at);deadlineOpen.value=true}
async function saveDeadline(){if(!deadlineRow.value)return;deadlineSaving.value=true;try{await api.put(`/evaluation/schemes/${deadlineRow.value.id}/deadline`,{dueAt:deadlineAt.value?deadlineAt.value:null});ElMessage.success('整场截止时间已更新，只影响之后新生成的评分任务');deadlineOpen.value=false;await load()}finally{deadlineSaving.value=false}}
async function publishScheme(row:any){const quarter=row.period_type==='QUARTER'?`季度 ${row.effective_quarter||''} `:monthText(row.effective_month);await ElMessageBox.confirm(`发布后，“${row.batch_name}”从 ${quarter}起采用此${row.period_type==='QUARTER'?'季度':'月度'}规则；只替换同周期的生效方案。确认发布吗？`,'发布评分方案',{type:'warning'});await api.post(`/evaluation/schemes/${row.id}/publish`);ElMessage.success('方案已发布并开始按周期匹配');await load()}
async function deleteScheme(row:any){await ElMessageBox.confirm('确认删除该方案？历史汇总快照不会被删除。','删除方案',{type:'warning',confirmButtonText:'删除',cancelButtonText:'取消'});await api.delete(`/evaluation/schemes/${row.id}`);ElMessage.success('方案已删除');await load()}
onMounted(load)
</script>

<template>
  <div class="ev-page" v-loading="loading">
    <PageHeader eyebrow="综合评价 · 配置" title="评价模板与方案" description="月度模板按月独立计分；季度模板按季度独立计分（季度评分项 + 季度答辩 + 季度加减分），两者互不覆盖。模板是可复用的定义，方案是某批次某期的一次应用。">
      <template #actions>
        <el-radio-group v-model="templatePeriod"><el-radio-button value="MONTH">月度模板</el-radio-button><el-radio-button value="QUARTER">季度模板</el-radio-button></el-radio-group>
        <template v-if="canManage"><el-button :icon="SwitchButton" :disabled="!activeTemplates.length" @click="openApply()">应用到{{templatePeriod==='QUARTER'?'季度':'月份'}}</el-button><el-button type="primary" :icon="Plus" @click="openCreate">新建{{templatePeriod==='QUARTER'?'季度':'月度'}}模板</el-button></template>
      </template>
    </PageHeader>

    <ErrorState v-if="loadError" :message="loadError" @retry="load"/>

    <div class="ev-stat-grid">
      <StatCard label="可用模板" :value="activeTemplates.length" tone="primary" :icon="Setting"/>
      <StatCard label="待发布方案" :value="draftSchemes.length" tone="warning" :icon="CopyDocument"/>
      <StatCard label="已发布方案" :value="publishedSchemes.filter(x=>x.status==='PUBLISHED').length" tone="success" :icon="SwitchButton"/>
      <StatCard label="历史方案" :value="publishedSchemes.filter(x=>x.status==='RETIRED').length" tone="info" :icon="Setting"/>
    </div>

    <el-tabs v-model="activeTab">
      <el-tab-pane label="模板" name="TEMPLATE">
        <SectionCard :title="templatePeriod==='QUARTER'?'季度模板库':'月度模板库'" description="模板定义评分项、权重与加减分上限；应用到批次和周期后生成方案。">
          <div v-if="visibleTemplates.length" class="template-list">
            <article v-for="row in visibleTemplates" :key="row.id" class="template-card">
              <div class="template-card-head">
                <div><h3>{{row.name}}</h3><p>{{row.description||'暂无模板说明'}}</p></div>
                <div class="template-tags"><StatusTag :status="row.status" :label="row.status==='ACTIVE'?'可用':'停用'"/><el-tag :type="periodOf(row)==='QUARTER'?'warning':'info'" effect="plain">{{periodOf(row)==='QUARTER'?'季度':'月度'}}</el-tag><el-tag type="primary" effect="plain">八维</el-tag></div>
              </div>
              <div class="template-metrics"><span>{{periodOf(row)==='QUARTER'?'季度':'月度'}}评分项<b>{{componentDefinitions.filter(x=>truthy(row[`${x.code.toLowerCase()}_enabled`])).length}} 项</b></span><span>任务 / 考试重点<b>{{row.taskSourceWeights?.length||0}} / {{row.examSourceWeights?.length||0}} 项</b></span><span>{{periodOf(row)==='QUARTER'?'季度答辩':'月度答辩'}}<b>{{truthy(row.defense_enabled)?`${row.defense_weight}%`:'关闭'}}</b></span><span>加 / 扣分上限<b>{{periodOf(row)==='QUARTER'?`${row.quarter_bonus_cap} / ${row.quarter_deduction_cap}`:`${row.bonus_cap} / ${row.deduction_cap}`}}</b></span><span>已应用<b>{{row.applied_count||0}} 次</b></span><span>更新人<b>{{row.updater_name}}</b></span></div>
              <div class="template-actions"><el-button link type="primary" @click="openDetail('TEMPLATE',row)">查看详情</el-button><template v-if="canManage"><el-button link @click="openApply(row)">应用</el-button><el-button link @click="openEdit(row)">编辑</el-button><el-button link @click="copy(row)">复制</el-button><el-button link type="danger" @click="removeTemplate(row)">删除</el-button></template></div>
            </article>
          </div>
          <EmptyState v-else :title="`还没有${templatePeriod==='QUARTER'?'季度':'月度'}评价模板`" :description="`先创建一个模板，再应用到具体批次和${templatePeriod==='QUARTER'?'季度':'月份'}。`"/>
        </SectionCard>
      </el-tab-pane>

      <el-tab-pane label="方案" name="SCHEME">
        <SectionCard title="待发布方案" description="草稿方案确认无误后发布；发布后按生效周期为该批次匹配评分任务。">
          <el-table :data="draftSchemes" empty-text="暂无待发布方案">
            <el-table-column prop="batch_name" label="培养批次" min-width="140"/><el-table-column label="板块" min-width="110"><template #default="s">{{s.row.business_unit_name||'不限板块'}}</template></el-table-column><el-table-column prop="template_name" label="来源模板" min-width="150"><template #default="s">{{s.row.template_name||'历史手工方案'}}</template></el-table-column><el-table-column label="周期" width="90"><template #default="s"><el-tag :type="s.row.period_type==='QUARTER'?'warning':'info'" effect="plain">{{s.row.period_type==='QUARTER'?'季度':'月度'}}</el-tag></template></el-table-column><el-table-column label="生效周期" width="120"><template #default="s">{{s.row.period_type==='QUARTER'?(s.row.effective_quarter||'—'):monthText(s.row.effective_month)}}</template></el-table-column><el-table-column label="整场截止时间" width="180"><template #default="s">{{dueAtText(s.row.due_at)}}</template></el-table-column><el-table-column prop="version" label="版本" width="75"><template #default="s">V{{s.row.version}}</template></el-table-column><el-table-column label="操作" width="260"><template #default="s"><el-button link type="primary" @click="openDetail('SCHEME',s.row)">查看详情</el-button><template v-if="canManage"><el-button link @click="openDeadline(s.row)">改截止日</el-button><el-button link @click="publishScheme(s.row)">发布</el-button><el-button link type="danger" @click="deleteScheme(s.row)">删除</el-button></template></template></el-table-column>
          </el-table>
        </SectionCard>

        <SectionCard title="已发布与历史方案" description="已发布方案为只读快照；被新版本替代的方案保留为历史方案。">
          <el-table :data="publishedSchemes" empty-text="暂无已发布方案">
            <el-table-column prop="batch_name" label="培养批次" min-width="140"/><el-table-column label="板块" min-width="110"><template #default="s">{{s.row.business_unit_name||'不限板块'}}</template></el-table-column><el-table-column prop="template_name" label="来源模板" min-width="150"><template #default="s">{{s.row.template_name||'历史手工方案'}}</template></el-table-column><el-table-column label="周期" width="90"><template #default="s"><el-tag :type="s.row.period_type==='QUARTER'?'warning':'info'" effect="plain">{{s.row.period_type==='QUARTER'?'季度':'月度'}}</el-tag></template></el-table-column><el-table-column label="生效周期" width="120"><template #default="s">{{s.row.period_type==='QUARTER'?(s.row.effective_quarter||'—'):monthText(s.row.effective_month)}}</template></el-table-column><el-table-column prop="version" label="版本" width="75"><template #default="s">V{{s.row.version}}</template></el-table-column><el-table-column label="状态" width="100"><template #default="s"><StatusTag :status="s.row.status" :label="schemeStatus(s.row.status)"/></template></el-table-column><el-table-column label="操作" width="170"><template #default="s"><el-button link type="primary" @click="openDetail('SCHEME',s.row)">查看详情</el-button><el-button v-if="canManage" link type="danger" @click="deleteScheme(s.row)">删除</el-button></template></el-table-column>
          </el-table>
        </SectionCard>
      </el-tab-pane>
    </el-tabs>

    <el-drawer v-model="editorOpen" size="min(760px, 94vw)" :close-on-click-modal="false">
      <template #header><div><h3 style="margin:0">{{editingId?'编辑评价模板':'新建评价模板'}}</h3></div></template>
      <el-form label-position="top">
        <el-form-item label="周期类型" required><el-radio-group v-model="editor.periodType"><el-radio-button value="MONTH">月度模板</el-radio-button><el-radio-button value="QUARTER">季度模板</el-radio-button></el-radio-group><div class="evaluation-muted" style="margin-top:8px">季度模板独立覆盖一个季度（如 2026-Q1 覆盖 1—3 月），不读取也不合成三个月度评价。</div></el-form-item>
        <el-form-item label="评分维度"><div class="evaluation-muted">八维：考试成绩、任务成果、站长评价、技能导师评价、技管老师评价、区域经理评价、班主任评价、答辩成绩。启用项权重必须合计 100%。</div></el-form-item>
        <el-form-item label="模板名称" required><el-input v-model="editor.name" maxlength="128" show-word-limit placeholder="例如：生产一线新员工月度评价"/></el-form-item>
        <el-form-item label="适用说明"><el-input v-model="editor.description" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="说明适用人群、评价目标和使用注意事项"/></el-form-item>
        <el-divider content-position="left">{{editor.periodType==='QUARTER'?'季度评分项':'月度评分项'}}</el-divider>
        <div class="template-component-row" style="font-size:12px;color:#8a96a8"><span>启用</span><span>评分项</span><span>本项满分</span><span>综合权重</span></div>
        <div v-for="item in activeDefinitions" :key="item.code" class="template-component-row" :class="{blocked:componentBlockedByRole(editor,item.code)}"><el-tooltip :disabled="!componentBlockedByRole(editor,item.code)" content="定性评价已勾选同一批评分人的角色，两者不能同时启用" placement="top"><span><el-switch v-model="editor[item.enabled]" :disabled="componentBlockedByRole(editor,item.code)" @change="toggle(item)"/></span></el-tooltip><div><strong>{{item.label}}</strong><small class="evaluation-muted">{{item.description}}</small></div><el-input-number v-model="editor[item.maxScore]" :min="1" :max="999.99" :precision="2" controls-position="right"/><el-input-number :key="`${item.code}-${editor[item.enabled]}`" v-model="editor[item.weight]" :disabled="!editor[item.enabled]" :min="0" :max="100" :precision="2" controls-position="right"/></div>
        <el-alert v-if="weightTotal!==100" :title="'请手动调整权重，距离100%差额：'+(100-weightTotal).toFixed(2)+'%'" type="warning" :closable="false"/><div class="template-total"><span>启用项权重合计</span><strong :class="{bad:weightTotal!==100}">{{weightTotal.toFixed(2)}}%</strong></div>

        <el-divider content-position="left">定性评价（第九维）</el-divider>
        <div v-if="!editor.qualitativeEnabled" class="evaluation-muted">未启用：不参与综合权重，也不生成评分任务。打开上方“定性评价”开关后配置四维子权重、推送角色与板块平衡系数。</div>
        <template v-else>
          <div class="evaluation-muted">口径说明：四个维度打分都是<b>百分制（0~100 分）</b>，这里填的百分比是<b>该维度内部</b>的权重——四项相加必须等于 100%，作用是把四项打分合成一个定性得分。注意区分两层权重：「维度权重」是定性评价整体在综合分里的占比（上方“定性评价”那一行的权重，九个维度合计 100%）；「四维权重」只在定性评价这一维内部生效，不改变定性评价在综合分中的占比。推送角色不能与同一批评分人的既有维度同时启用，否则保存会被拦截。</div>
          <div class="qualitative-grid">
            <div v-for="item in qualitativeDimensionDefinitions" :key="item.code" class="qualitative-cell"><small>{{item.label}}</small><el-input-number :model-value="qualitativeWeightOf(item.code)" :min="0.01" :max="100" :precision="2" controls-position="right" placeholder="必填" @update:model-value="setQualitativeWeight(item.code,$event)"/></div>
          </div>
          <div class="template-total"><span>四维子权重合计</span><strong :class="{bad:qualitativeTotal!==100}">{{qualitativeTotal.toFixed(2)}}%</strong></div>
          <el-alert v-if="qualitativeTotal!==100" :title="'四维子权重合计必须等于 100%（打分是百分制，这里的百分比只是本维内部占比），当前 '+qualitativeTotal.toFixed(2)+'%'" type="warning" :closable="false"/>
          <div class="qualitative-roles">
            <div class="qualitative-roles-head"><span>推送角色</span><span class="qualitative-tag-column">含画像标签</span></div>
            <div v-for="role in qualitativePushRoles" :key="role.code" class="qualitative-role-row" :class="{inactive:!qualitativeRoleSelected(editor,role.code)}">
              <el-tooltip :disabled="!roleBlockedByComponent(editor,role.code)" content="该角色对应的既有维度已启用，同一批评分人会重复打分" placement="top"><span><el-checkbox :model-value="qualitativeRoleSelected(editor,role.code)" :disabled="roleBlockedByComponent(editor,role.code)" @change="toggleQualitativeRole(role.code,$event)">{{role.label}}</el-checkbox></span></el-tooltip>
              <div class="qualitative-role-tags"><el-checkbox :model-value="roleRow(role.code)?.tagEnabled" :disabled="!qualitativeRoleSelected(editor,role.code)" @change="setQualitativeRoleTag(role.code,$event)">兼打画像标签</el-checkbox></div>
            </div>
            <div class="evaluation-muted qualitative-roles-note">「含画像标签」是所选角色的附加能力：勾选他不只做四维打分，还能打正/反向画像标签；标签只进画像展示，不计分、不影响综合分与绩效分档。未勾选的角色，其标签开关置灰。</div>
          </div>
          <el-alert v-if="qualitativeConflictText" :title="qualitativeConflictText" type="error" :closable="false" show-icon/>
          <div class="evaluation-filters" style="margin-top:12px">
            <el-form-item label="板块平衡系数 k"><el-input-number v-model="editor.qualitativeAdjustK" :min="0" :max="1" :step="0.05" :precision="2" controls-position="right"/></el-form-item>
          </div>
          <div class="evaluation-muted">k=1 不修正；k 越小个人分越向所属板块均值收缩，属于保序变换，不改变排名与 ABC 分档。整场截止时间不在这里配置：模板不保存默认截止日，应用模板时统一填写，同一方案本期所有评分任务（含定性评价）共用一个截止时间。</div>
        </template>
        <el-form-item v-if="editor.stationEnabled&&visibleFields.includes('stationAggregationMode')" label="跨站月份的站点评价汇总方式" style="margin-top:18px">
          <el-radio-group v-model="editor.stationAggregationMode"><el-radio-button value="AUTO_BY_DAYS">按实际在站天数加权</el-radio-button><el-radio-button value="PRIMARY_STATION">仅采用在站最久站点</el-radio-button></el-radio-group>
          <div class="evaluation-muted" style="margin-top:8px">月度评分时管理员仍可针对个别员工手动调整站点占比，不会修改模板。</div>
        </el-form-item>
        <el-divider content-position="left">任务与考试内部权重</el-divider>
        <el-alert title="只配置重点项目即可" description="已指定项目按设置权重计算；当月其他项目自动平分剩余权重。若当月只命中已指定项目，系统会按比例归一化到 100%。" type="info" :closable="false" show-icon/>
        <section class="source-weight-section">
          <div class="source-weight-head"><div><strong>任务成果权重</strong><small>例如重点任务 40%，其他任务自动平分剩余 60%</small></div><el-button :icon="Plus" @click="addSourceWeight('taskSourceWeights')">添加重点任务</el-button></div>
          <div v-for="(row,index) in editor.taskSourceWeights" :key="`task-${index}`" class="source-weight-row"><el-select v-model="row.sourceId" filterable placeholder="选择任务"><el-option v-for="option in sourceOptions.tasks" :key="option.id" :value="option.id" :label="option.name"/></el-select><el-input-number v-model="row.weight" :min="0.01" :max="100" :precision="2" controls-position="right"/><span>%</span><el-button circle text type="danger" :icon="Delete" @click="removeSourceWeight('taskSourceWeights',index)"/></div>
          <div class="template-total"><span>已指定任务权重</span><strong :class="{bad:taskWeightTotal>100}">{{taskWeightTotal.toFixed(2)}}%</strong></div>
        </section>
        <section class="source-weight-section">
          <div class="source-weight-head"><div><strong>考试权重</strong><small>适合区分安全考试、技能考试等不同重点</small></div><el-button :icon="Plus" @click="addSourceWeight('examSourceWeights')">添加重点考试</el-button></div>
          <div class="evaluation-filters" style="margin-bottom:10px">
            <span class="evaluation-muted">按考试月份筛选</span>
            <el-checkbox-group v-model="examMonthFilter" size="small"><el-checkbox-button v-for="bucket in examMonthBuckets" :key="bucket" :value="bucket">{{examMonthBucketLabel(bucket)}}</el-checkbox-button></el-checkbox-group>
            <span class="evaluation-muted">可选 {{examChoices.length}} 场</span>
            <el-button v-if="examMonthFilter.length" link size="small" @click="examMonthFilter=[]">清除筛选</el-button>
          </div>
          <div v-for="(row,index) in editor.examSourceWeights" :key="`exam-${index}`" class="source-weight-row"><el-select v-model="row.sourceCode" filterable placeholder="选择考试"><el-option v-for="option in examChoices" :key="option.sourceCode" :value="option.sourceCode" :label="examOptionLabel(option)"/></el-select><el-input-number v-model="row.weight" :min="0.01" :max="100" :precision="2" controls-position="right"/><span>%</span><el-button circle text type="danger" :icon="Delete" @click="removeSourceWeight('examSourceWeights',index)"/></div>
          <div class="template-total"><span>已指定考试权重</span><strong :class="{bad:examWeightTotal>100}">{{examWeightTotal.toFixed(2)}}%</strong></div>
        </section>
        <el-alert v-if="editor.defenseEnabled" :title="editor.periodType==='QUARTER'?'答辩计入季度综合评价':'答辩计入月度综合评价'" :description="editor.periodType==='QUARTER'?'季度方案启用答辩后，该季度必须有已发布的季度答辩成绩才能发布；月度答辩场次不受影响。':'启用答辩项的月份必须有已发布成绩才能发布月评；无答辩月份请另行发布关闭答辩项的方案。'" type="info" :closable="false"/>
        <div v-if="visibleFields.includes('quarterCaps')" class="evaluation-filters" style="margin-top:15px"><el-form-item label="季度加分上限"><el-input-number v-model="editor.quarterBonusCap" :min="0" :max="100" :precision="2"/></el-form-item><el-form-item label="季度扣分上限"><el-input-number v-model="editor.quarterDeductionCap" :min="0" :max="100" :precision="2"/></el-form-item></div>
        <div v-else-if="visibleFields.includes('monthCaps')" class="evaluation-filters" style="margin-top:15px"><el-form-item label="加分上限"><el-input-number v-model="editor.bonusCap" :min="0" :max="100" :precision="2"/></el-form-item><el-form-item label="扣分上限"><el-input-number v-model="editor.deductionCap" :min="0" :max="100" :precision="2"/></el-form-item></div>
      </el-form>
      <template #footer><el-button @click="editorOpen=false">取消</el-button><el-button type="primary" :loading="saving" :disabled="weightTotal!==100||!editor.name.trim()" @click="save">保存模板</el-button></template>
    </el-drawer>

    <el-dialog v-model="applyOpen" :title="`应用${applyPeriod==='QUARTER'?'季度':'月度'}模板`" width="min(560px, 94vw)" :close-on-click-modal="false">
      <el-alert title="应用后立即发布方案，并自动生成当期评价草稿与评分任务；原“待发布方案”里的发布按钮仅用于历史草稿兜底。" type="info" :closable="false" show-icon/>
      <el-form label-position="top" style="margin-top:18px"><el-form-item label="评价模板" required><el-select v-model="application.templateId" filterable style="width:100%"><el-option v-for="row in activeTemplates" :key="row.id" :value="row.id" :label="row.name"/></el-select></el-form-item><el-form-item label="培养批次" required><el-select v-model="application.batchId" filterable style="width:100%"><el-option v-for="row in batches" :key="row.id" :value="row.id" :label="row.name"/></el-select></el-form-item><el-form-item label="所属板块"><el-select v-model="application.businessUnitId" clearable filterable placeholder="不限板块（沿用历史行为）" style="width:100%"><el-option v-for="row in applyUnits" :key="row.id" :value="row.id" :label="`${row.name}（${row.employees} 人）`"/></el-select><div class="evaluation-muted" style="margin-top:6px">模板只是规则、不绑定板块；同一批次同一期间每个板块各应用一次，互不影响。留空表示不限板块。</div></el-form-item><el-form-item v-if="applyPeriod==='QUARTER'" label="生效季度" required><div style="display:flex;gap:8px;align-items:center"><el-input-number v-model="application.quarterYear" :min="2000" :max="2100" :controls="false" style="width:130px"/><el-select v-model="application.quarterNo" filterable style="width:140px"><el-option v-for="n in 4" :key="n" :value="n" :label="`第${n}季度`"/></el-select><span class="evaluation-muted">覆盖 {{application.quarterYear}}-Q{{application.quarterNo}} 整季</span></div></el-form-item><el-form-item v-else label="生效月份" required><el-date-picker v-model="application.effectiveMonth" type="month" value-format="YYYY-MM" style="width:100%"/></el-form-item><el-form-item label="整场截止时间"><el-date-picker v-model="application.dueAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" format="YYYY-MM-DD HH:mm:ss" placeholder="留空则按本周期最后一天 23:59:59" style="width:100%"/><div class="evaluation-muted" style="margin-top:6px">当前：{{dueAtText(application.dueAt)}}。已预填本周期最后一天 23:59:59，可直接确认；同一方案本期所有评分任务（含定性评价）统一用这个截止时刻，发布后改方案不追溯已生成任务。</div></el-form-item></el-form>
      <template #footer><el-button @click="applyOpen=false">取消</el-button><el-button type="primary" @click="applyTemplate">应用并发布</el-button></template>
    </el-dialog>

    <el-dialog v-model="deadlineOpen" title="修改整场截止时间" width="min(480px, 94vw)" :close-on-click-modal="false">
      <el-alert title="只对草稿方案生效：修改后仅影响之后新生成的评分任务，已生成的待办与已发布结果不追溯。" type="warning" :closable="false" show-icon/>
      <el-form label-position="top" style="margin-top:16px">
        <el-form-item label="截止时间（具体年月日时分）">
          <el-date-picker v-model="deadlineAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" format="YYYY-MM-DD HH:mm:ss" placeholder="留空则按本周期最后一天 23:59:59" style="width:100%"/>
          <div class="evaluation-muted" style="margin-top:6px">当前：{{deadlineRow?.batch_name||''}} · {{dueAtText(deadlineAt)}}；清空则未设置，按本周期最后一天 23:59:59 兜底。</div>
        </el-form-item>
      </el-form>
      <template #footer><el-button @click="deadlineOpen=false">取消</el-button><el-button type="primary" :loading="deadlineSaving" @click="saveDeadline">保存</el-button></template>
    </el-dialog>

    <el-dialog v-model="detailOpen" :title="detailKind==='TEMPLATE'?'评价模板详情':'评分方案详情'" width="min(760px, 95vw)">
      <div class="detail-grid"><div v-for="item in detailRows" :key="item.label" class="detail-item"><small>{{item.label}}</small><strong>{{item.value}}</strong></div></div>
      <el-divider content-position="left">评分项与权重</el-divider>
      <el-table :data="detailComponentRows" size="small" empty-text="没有启用的评分项">
        <el-table-column prop="label" label="评分项" min-width="120"/>
        <el-table-column label="综合权重" width="100"><template #default="s">{{s.row.weight}}%</template></el-table-column>
        <el-table-column prop="maxScore" label="本项满分" width="100"/>
        <el-table-column label="汇总方式" min-width="140"><template #default="s">{{s.row.aggregation||'—'}}</template></el-table-column>
      </el-table>
      <el-divider content-position="left">任务与考试重点</el-divider>
      <div class="evaluation-muted" style="line-height:1.9">任务：{{detailTaskWeights.map((x:any)=>`${x.sourceName||('#'+x.sourceId)} ${x.weight}%`).join('；')||'未单独指定'}}<br/>考试：{{detailExamWeights.map((x:any)=>`${x.sourceName||('#'+x.sourceId)}${examSourceKind(x.sourceCode)==='LEGACY'?'（历史导入）':''} ${x.weight}%`).join('；')||'未单独指定'}}</div>
      <el-alert v-if="detailKind==='SCHEME'" title="已发布方案为只读快照，不开放编辑；需要调整请复制模板并应用到新周期。" type="info" :closable="false" show-icon style="margin-top:16px"/>
      <template #footer><el-button type="primary" @click="detailOpen=false">关闭</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.template-list{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:var(--ev-space-4)}
.template-card{display:flex;flex-direction:column;padding:var(--ev-space-5);border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface);box-shadow:var(--ev-shadow-card)}
.template-card-head{display:flex;flex-direction:column;gap:var(--ev-space-2)}
.template-card h3{margin:0;color:var(--ev-text-strong);font-size:var(--ev-font-h3);font-weight:600;line-height:22px}
.template-card p{min-height:38px;margin:var(--ev-space-1) 0 0;color:var(--ev-text-secondary);font-size:var(--ev-font-note);line-height:20px}
.template-tags{display:flex;flex-wrap:wrap;gap:var(--ev-space-1)}
.template-metrics{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:var(--ev-space-3);margin-top:var(--ev-space-3);padding:var(--ev-space-3) 0;border-top:1px solid var(--ev-border);border-bottom:1px solid var(--ev-border)}
.template-metrics span{color:var(--ev-text-muted);font-size:var(--ev-font-hint);line-height:18px}
.template-metrics b{display:block;margin-top:2px;color:var(--ev-text-strong);font-size:var(--ev-font-body);font-weight:600}
.template-actions{display:flex;flex-wrap:wrap;justify-content:flex-end;gap:var(--ev-space-1);margin-top:auto;padding-top:var(--ev-space-3)}
@media(max-width:1100px){.template-list{grid-template-columns:repeat(2,minmax(0,1fr))}}
@media(max-width:760px){.template-list{grid-template-columns:1fr}}
.detail-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(160px,1fr));gap:12px;padding:14px 16px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface-muted)}
.detail-item{display:flex;flex-direction:column;gap:4px}
.detail-item small{color:#8a96a8;font-size:12px}
.detail-item strong{color:var(--ev-text-strong);font-size:14px;font-weight:600;word-break:break-all}
.source-weight-section{margin-top:16px;padding:16px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--app-primary-soft)}.source-weight-head{display:flex;justify-content:space-between;gap:16px;align-items:center;margin-bottom:12px}.source-weight-head div{display:flex;flex-direction:column;gap:4px}.source-weight-head small{color:var(--ev-text-muted)}.source-weight-row{display:grid;grid-template-columns:minmax(220px,1fr) 150px 18px 36px;gap:8px;align-items:center;margin:8px 0}.source-weight-row .el-select{width:100%}
.template-component-row.blocked{opacity:.55}
.qualitative-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:12px;margin-top:12px}
.qualitative-cell{display:flex;flex-direction:column;gap:6px;padding:10px 12px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface-muted)}
.qualitative-cell small{color:var(--ev-text-secondary);font-size:var(--ev-font-note)}
.qualitative-roles{display:flex;flex-direction:column;gap:4px;margin-top:12px;padding:12px 14px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface-muted)}
.qualitative-roles-head,.qualitative-role-row{display:grid;grid-template-columns:minmax(0,1fr) minmax(180px,220px);align-items:center;gap:12px}
.qualitative-roles-head{padding-bottom:6px;border-bottom:1px solid var(--ev-border);color:var(--ev-text-secondary);font-size:var(--ev-font-note)}
.qualitative-role-row{padding:2px 0}
.qualitative-role-row.inactive{opacity:.7}
.qualitative-tag-column,.qualitative-role-tags{padding-left:14px;border-left:1px dashed var(--ev-border)}
.qualitative-role-tags{display:flex;align-items:center;min-height:30px}
.qualitative-role-tags :deep(.el-checkbox__label){font-size:var(--ev-font-note);color:var(--ev-text-secondary);font-weight:400}
.qualitative-roles-note{margin-top:6px}
@media(max-width:760px){.qualitative-roles-head,.qualitative-role-row{grid-template-columns:minmax(0,1fr) minmax(150px,190px)}}
@media(max-width:760px){.qualitative-grid{grid-template-columns:1fr}}
</style>
