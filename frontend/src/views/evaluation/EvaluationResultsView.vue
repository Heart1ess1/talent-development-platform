<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {Document,Histogram,Lock,RefreshLeft} from '@element-plus/icons-vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import EmptyState from '@/components/evaluation/EmptyState.vue'
import FilterBar from '@/components/evaluation/FilterBar.vue'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import ErrorState from '@/components/evaluation/ErrorState.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatCard from '@/components/evaluation/StatCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import {useAuthStore} from '@/stores/auth'
import {componentDefinitions,componentLabels,scoreText,type ComponentCode} from '@/evaluation/model'
import {performanceGradeText} from '@/evaluation/performance'
import {qualitativeBreakdownText} from '@/evaluation/qualitative'
import {parseQuarterKey,quarterFromDate,quarterKey,type QuarterInput} from '@/evaluation/panel'
import {evaluationPeriod,resultsTab,type EvaluationPeriod} from '@/evaluation/navigation'
import {loadDictionaryValues,loadEnabledBusinessUnits,type DictionaryOption} from '@/utils/masterData'
import HistoryImportWorkbench from '@/components/HistoryImportWorkbench.vue'
import {clearRoleTodos} from '@/utils/roleTodo'
import '@/styles/evaluation-center.css'

const auth=useAuthStore(),route=useRoute(),router=useRouter()
const isEmployee=computed(()=>auth.user?.role==='EMPLOYEE')
const view=ref<'roster'|'employee'>(isEmployee.value||route.query.view==='employee'?'employee':'roster')
const tab=ref<'list'|'import'>(resultsTab(route.query))
const periodFilter=ref<'ALL'|'MONTH'|'QUARTER'>(route.query.period==='month'?'MONTH':route.query.period==='all'?'ALL':'QUARTER')
function changePeriodFilter(value:string|number|boolean|undefined){
  periodFilter.value=value==='MONTH'?'MONTH':value==='ALL'?'ALL':'QUARTER'
  router.replace({query:{...route.query,period:periodFilter.value==='MONTH'?'month':periodFilter.value==='ALL'?'all':'quarter'}})
}
function switchView(value:string|number|boolean|undefined){
  router.replace({query:{...route.query,view:value==='employee'?'employee':'roster'}})
}
function switchTab(value:string|number|boolean|undefined){router.replace({query:{...route.query,tab:value==='import'?'import':'list'}})}
const canManage=computed(()=>auth.can('evaluation:manage')),isAdmin=computed(()=>['ADMIN','SUPER_ADMIN'].includes(auth.user?.role||''))
const employees=ref<any[]>([]),selected=ref<number|undefined>(route.query.employeeId?Number(route.query.employeeId):undefined),summaries=ref<any[]>([]),loading=ref(false)
const classId=ref<number|null>(null),classOptions=ref<DictionaryOption[]>([])
const classPositionId=ref<number|null>(null),classPositionOptions=ref<DictionaryOption[]>([])
const filteredEmployees=computed(()=>employees.value.filter(employee=>(!classId.value||employee.class_id===classId.value)&&(!classPositionId.value||employee.class_position_id===classPositionId.value)))
const monthRows=computed(()=>summaries.value.filter(x=>x.summary_type==='MONTH'))
const quarterRows=computed(()=>summaries.value.filter(x=>x.summary_type==='QUARTER'))
const latestPublished=computed(()=>monthRows.value.find(x=>x.status==='PUBLISHED'))
const latestQuarter=computed(()=>quarterRows.value.find(x=>x.status==='PUBLISHED'))
const metrics=computed(()=>({total:summaries.value.length,published:summaries.value.filter(x=>x.status==='PUBLISHED').length,drafts:summaries.value.filter(x=>x.status==='DRAFT').length,missing:summaries.value.filter(x=>x.missing_items).length}))
const quarterPanel=reactive({open:false,year:new Date().getFullYear(),quarter:Math.floor(new Date().getMonth()/3)+1})
function snapshot(row:any){return row.summary_type==='MONTH'?row.component_snapshot?.components?.map((c:any)=>({...c,code:c.code||c.componentCode,effectiveScore:c.effectiveScore??c.rawScore,fullScore:c.fullScore??c.maxScore})):row.quarter_snapshot?.components}
async function loadEmployees(){if(isEmployee.value){const profile=(await api.get<any,Envelope<any>>('/profile/employee')).data;employees.value=[profile]}else employees.value=(await api.get<any,Envelope<any>>('/employees',{params:{size:200}})).data.records;if(!selected.value&&employees.value.length)selected.value=employees.value[0].id}
const loadError=ref('')
async function load(){
  if(!selected.value)return
  loadError.value='';loading.value=true
  try{summaries.value=(await api.get<any,Envelope<any[]>>('/evaluation/summaries',{params:{employeeId:selected.value}})).data}
  catch(error:any){loadError.value=error?.response?.data?.message||'评价结果加载失败，请稍后重试'}
  finally{loading.value=false}
}
function openPerformance(row:any){router.push({path:'/evaluation/run/scoring',query:{period:'month',tab:'performance',month:row.period_key,batchId:String(row.performance_batch_id||''),employeeId:String(selected.value)}})}
async function publish(row:any){if(row.revision_group_id){router.push('/evaluation/results/revisions');return}if(row.missing_items){if(!canManage.value)return ElMessage.warning('存在缺失项，仅评价管理权限可以核定发布');const reason=(await ElMessageBox.prompt('说明为何允许缺项发布','缺项豁免原因',{inputType:'textarea',inputValidator:v=>!!v?.trim()&&v.length<=1000||'请填写不超过 1000 字的原因'})).value;const score=Number((await ElMessageBox.prompt('请输入最终核定综合分（0-100）','人工核定总分',{inputPattern:/^(100(?:\.0{1,2})?|\d{1,2}(?:\.\d{1,2})?)$/,inputErrorMessage:'请输入0至100'})).value);await api.put(`/evaluation/summaries/${row.id}/waiver`,{reason,score})}openPublishDialog('single',row)}
async function reopen(row:any){const quarter=row.summary_type==='QUARTER';const reason=(await ElMessageBox.prompt('请说明重开原因；系统将保留旧版本','重开'+(quarter?'季度':'月度')+'结果',{confirmButtonText:'确认重开',cancelButtonText:'取消',inputPlaceholder:'填写重开原因'})).value;await api.post(`/evaluation/summaries/${row.id}/reopen`,{reason});ElMessage.success('已创建新的'+(quarter?'季度':'月度')+'草稿版本');await load()}
async function generateQuarter(){await ElMessageBox.confirm(`将按已发布的季度方案为 ${quarterPanel.year}-Q${quarterPanel.quarter} 生成季度评价草稿（不影响已发布季度），确认生成？`,'生成季度评价',{type:'warning',confirmButtonText:'生成草稿',cancelButtonText:'取消'});const count=(await api.post<any,Envelope<number>>('/evaluation/summaries/generate-quarter',null,{params:{year:quarterPanel.year,quarter:quarterPanel.quarter}})).data;ElMessage.success(`已生成 ${count} 份季度草稿`);if(view.value==='roster')await loadRoster();else await load()}

const rosterPeriod=ref<EvaluationPeriod>(evaluationPeriod(route.query))
const rosterQuarter=reactive<QuarterInput>(typeof route.query.quarter==='string'?parseQuarterKey(route.query.quarter):quarterFromDate())
const rosterMonth=ref(typeof route.query.month==='string'&&/^\d{4}-\d{2}$/.test(route.query.month)?route.query.month:new Date().toISOString().slice(0,7))
const rosterBatchId=ref<number|null>(route.query.batchId?Number(route.query.batchId):null)
const rosterUnitId=ref<number|null>(null),rosterClass=ref<number|null>(null),rosterKeyword=ref('')
const rosterRows=ref<any[]>([]),rosterLoading=ref(false),rosterError=ref('')
const batches=ref<any[]>([]),units=ref<any[]>([]),classes=ref<DictionaryOption[]>([])
const rosterPeriodKey=computed(()=>rosterPeriod.value==='quarter'?quarterKey(rosterQuarter):rosterMonth.value)
const rosterYears=computed(()=>{const year=new Date().getFullYear();return [year-1,year,year+1]})
const rosterDims=computed(()=>componentDefinitions.filter(def=>rosterRows.value.some(row=>(row.components||[]).some((item:any)=>item.code===def.code))))
const rosterStatusLabels:Record<string,string>={NOT_STARTED:'未完成',DRAFT:'待发布',PUBLISHED:'已发布',SUPERSEDED:'历史版本'}
const statusOrder:Record<string,number>={NOT_STARTED:0,DRAFT:1,PUBLISHED:2,SUPERSEDED:3}
function rosterState(row:any){return rosterStatusLabels[row.status]?row.status:'NOT_STARTED'}
function rosterScore(row:any,code:string){const item=(row.components||[]).find((x:any)=>x.code===code);return item?item.effectiveScore:null}
function scoreSort(code:string){return (a:any,b:any)=>Number(rosterScore(a,code)??-1)-Number(rosterScore(b,code)??-1)}
function rosterQuery(){return {...route.query,view:'roster',period:rosterPeriod.value,batchId:rosterBatchId.value?String(rosterBatchId.value):undefined,quarter:rosterPeriod.value==='quarter'?quarterKey(rosterQuarter):undefined,month:rosterPeriod.value==='month'?rosterMonth.value:undefined}}
/** 按场次浏览 / 导出 / 一键发布共用同一批筛选条件，避免三处口径漂移。 */
function rosterParams(){
  const params:any={period:rosterPeriod.value==='quarter'?'QUARTER':'MONTH',batchId:rosterBatchId.value||undefined,businessUnitId:rosterUnitId.value||undefined,classId:rosterClass.value||undefined,keyword:rosterKeyword.value||undefined}
  if(rosterPeriod.value==='quarter')params.quarter=quarterKey(rosterQuarter);else params.month=rosterMonth.value
  return params
}
async function loadRoster(){
  rosterError.value='';rosterLoading.value=true
  try{
    rosterRows.value=(await api.get<any,Envelope<any[]>>('/evaluation/summaries/roster',{params:rosterParams()})).data
  }catch(error:any){rosterError.value=error?.response?.data?.message||'按场次浏览加载失败，请稍后重试'}
  finally{rosterLoading.value=false}
}
function switchRosterPeriod(value:string|number|boolean|undefined){
  rosterPeriod.value=value==='month'?'month':'quarter'
  router.replace({query:rosterQuery()});void loadRoster()
}
/**
 * 历史期间补算等级：只补当前期间的已发布成绩，按培养批次整批结算，
 * 任一人成绩未发布就整批不补算（后端返回「姓名（工号）：原因」清单），每个批次留一条审计。
 */
const missingGrades=computed(()=>rosterRows.value.filter(row=>row.status==='PUBLISHED'&&!row.grade).length)
async function backfillGrades(){
  await ElMessageBox.confirm(`将为 ${rosterPeriodKey.value} 的 ${missingGrades.value} 条已发布成绩补算 A/B/C 等级；按培养批次整批结算，任一人本期成绩未发布则整批不补算。板块/班级/姓名筛选不参与补算。`,'补算等级',{type:'warning',confirmButtonText:'开始补算'})
  try{
    const result=(await api.post<any,Envelope<any>>('/evaluation/summaries/backfill-grades',null,{params:{period:rosterPeriod.value==='quarter'?'QUARTER':'MONTH',month:rosterPeriod.value==='month'?rosterMonth.value:undefined,quarter:rosterPeriod.value==='quarter'?quarterKey(rosterQuarter):undefined,batchId:rosterBatchId.value||undefined}})).data
    ElMessage.success(`已补算 ${result.backfilled} 个批次`)
    showSettlements(result.gradeSettlements);await loadRoster()
  }catch(error:any){showBatchFailure(error?.response?.data?.message||'补算等级失败，请稍后重试')}
}
/** 结果导出：与按场次浏览同口径同筛选，Excel 里带九维得分/权重与定性 raw、板块均值、k、正反向标签。 */
async function exportRoster(){
  const blob=await api.get<any,Blob>('/evaluation/summaries/roster/export',{params:rosterParams(),responseType:'blob'})
  const url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download=`评价结果-${rosterPeriodKey}.xlsx`;a.click();URL.revokeObjectURL(url)
}
/**
 * 一键发布：把当前筛选下全部草稿整批发布。后端逐人复用单份发布校验，
 * 只要有一人不可发布就整批回滚，这里把「姓名（工号）：原因」清单原样展示出来。
 */
const batchPublishing=ref(false),batchFailure=reactive({open:false,summary:'',items:[] as string[]})
function showBatchFailure(message:string){const [summary,...items]=message.split('\n');Object.assign(batchFailure,{open:true,summary,items})}
/**
 * 发布确认：成绩与 A/B/C 等级一次性生效，等级由后端在同一事务里按配置比例结算。
 * 管理员可显式勾选「本次仅发布成绩」把等级留到全员齐全后补算，必须填写原因并留审计。
 */
const publishDialog=reactive<{open:boolean;mode:'batch'|'single';row:any;drafts:number;scoreOnly:boolean;reason:string}>({open:false,mode:'batch',row:null,drafts:0,scoreOnly:false,reason:''})
const settlements=reactive<{open:boolean;items:any[]}>({open:false,items:[]})
function openPublishDialog(mode:'batch'|'single',row?:any,drafts=1){Object.assign(publishDialog,{open:true,mode,row:row||null,drafts,scoreOnly:false,reason:''})}
function showSettlements(items:any[]){settlements.items=items||[];settlements.open=settlements.items.length>0}
async function publishRosterBatch(){
  const drafts=rosterRows.value.filter(row=>row.status==='DRAFT').length
  if(!drafts)return ElMessage.warning('当前筛选下没有待发布的草稿')
  openPublishDialog('batch',undefined,drafts)
}
async function confirmPublish(){
  const scoreOnlyReason=publishDialog.reason.trim()
  if(publishDialog.scoreOnly&&!scoreOnlyReason)return ElMessage.warning('勾选“本次仅发布成绩”时必须填写原因')
  batchPublishing.value=true
  try{
    if(publishDialog.mode==='batch'){
      const params={...rosterParams(),scoreOnly:publishDialog.scoreOnly?true:undefined,scoreOnlyReason:publishDialog.scoreOnly?scoreOnlyReason:undefined}
      const result=(await api.post<any,Envelope<any>>('/evaluation/summaries/publish-batch',null,{params})).data
      ElMessage.success(`已发布 ${result.published} 份，跳过 ${result.skipped} 份已发布`)
      showSettlements(result.gradeSettlements)
      clearRoleTodos(auth.user?.id);await loadRoster()
    }else{
      await api.post(`/evaluation/summaries/${publishDialog.row.id}/publish`,{scoreOnly:publishDialog.scoreOnly,scoreOnlyReason:publishDialog.scoreOnly?scoreOnlyReason:null})
      ElMessage.success('评价结果已发布并锁定');clearRoleTodos(auth.user?.id);await load()
    }
    publishDialog.open=false
  }catch(error:any){publishDialog.open=false;showBatchFailure(error?.response?.data?.message||'发布失败，请稍后重试')}
  finally{batchPublishing.value=false}
}
function rosterFilterChanged(){router.replace({query:rosterQuery()});void loadRoster()}
function resetRosterFilters(){rosterBatchId.value=null;rosterUnitId.value=null;rosterClass.value=null;rosterKeyword.value='';void rosterFilterChanged()}
function openEmployee(row:any){router.replace({query:{...route.query,view:'employee',employeeId:String(row.employeeId)}})}

watch(selected,load)
watch(()=>route.query.tab,()=>{tab.value=resultsTab(route.query)})
watch(()=>route.query.period,value=>{periodFilter.value=value==='month'?'MONTH':value==='all'?'ALL':'QUARTER'})
watch([()=>route.query.view,()=>route.query.employeeId],()=>{
  view.value=isEmployee.value||route.query.view==='employee'?'employee':'roster'
  if(route.query.employeeId)selected.value=Number(route.query.employeeId)
})
watch(view,value=>{if(value==='roster'&&!rosterRows.value.length&&!rosterLoading.value)void loadRoster()})
watch([classId,classPositionId],()=>{if(!filteredEmployees.value.some(employee=>employee.id===selected.value))selected.value=filteredEmployees.value[0]?.id})
onMounted(async()=>{
  if(!isEmployee.value){
    const [batchResponse,unitOptions,classValues,classPositionValues]=await Promise.all([api.get<any,Envelope<any[]>>('/batches'),loadEnabledBusinessUnits(),loadDictionaryValues('CLASS'),loadDictionaryValues('CLASS_POSITION')])
    batches.value=batchResponse.data;units.value=unitOptions;classOptions.value=classValues;classes.value=classValues;classPositionOptions.value=classPositionValues
  }
  await loadEmployees();await load()
  if(!isEmployee.value&&view.value==='roster')await loadRoster()
})
</script>

<template>
  <div class="ev-page" v-loading="loading">
    <PageHeader :eyebrow="isEmployee?'综合评价 · 我的':'综合评价 · 结果'" :title="isEmployee?'我的评价':'结果中心'" :description="isEmployee?undefined:'按场次浏览范围内全员结果，或按员工回看、导出与发布；重开属于危险动作，需要填写原因并保留旧版本。'">
      <template #actions>
        <el-radio-group v-if="!isEmployee" :model-value="view" @change="switchView">
          <el-radio-button value="roster">按场次浏览</el-radio-button>
          <el-radio-button value="employee">按员工查看</el-radio-button>
        </el-radio-group>
        <template v-if="view==='employee'">
          <el-radio-group :model-value="periodFilter" @change="changePeriodFilter"><el-radio-button value="ALL">全部</el-radio-button><el-radio-button value="MONTH">月度</el-radio-button><el-radio-button value="QUARTER">季度</el-radio-button></el-radio-group>
          <el-select v-if="!isEmployee" v-model="classId" clearable filterable placeholder="全部班级" style="width:160px"><el-option v-for="item in classOptions" :key="item.id" :label="item.label" :value="item.id"/></el-select>
          <el-select v-if="!isEmployee" v-model="classPositionId" clearable filterable placeholder="全部班级职务" style="width:160px"><el-option v-for="item in classPositionOptions" :key="item.id" :label="item.label" :value="item.id"/></el-select>
          <el-select v-if="!isEmployee" v-model="selected" filterable placeholder="选择员工" style="width:240px"><el-option v-for="employee in filteredEmployees" :key="employee.id" :value="employee.id" :label="`${employee.name}（${employee.employee_no}）`"/></el-select>
        </template>
        <el-button v-if="canManage&&!isEmployee&&view==='roster'" type="primary" :loading="batchPublishing" @click="publishRosterBatch">一键发布</el-button>
        <el-button v-if="canManage" @click="quarterPanel.open=true">生成季度评价</el-button>
      </template>
    </PageHeader>

    <el-tabs v-if="!isEmployee&&auth.can('history:import')" v-model="tab" @tab-change="switchTab"><el-tab-pane label="评价结果" name="list"/><el-tab-pane label="历史评价导入" name="import"/></el-tabs>

    <HistoryImportWorkbench v-if="!isEmployee&&auth.can('history:import')&&tab==='import'" type="EVALUATION" embedded/>

    <template v-else-if="view==='roster'">
      <FilterBar @search="rosterFilterChanged" @reset="resetRosterFilters">
        <el-radio-group :model-value="rosterPeriod" @change="switchRosterPeriod"><el-radio-button value="quarter">季度</el-radio-button><el-radio-button value="month">月度</el-radio-button></el-radio-group>
        <template v-if="rosterPeriod==='quarter'">
          <el-select v-model="rosterQuarter.year" aria-label="评价年份" filterable style="width:110px" @change="rosterFilterChanged"><el-option v-for="year in rosterYears" :key="year" :label="`${year}年`" :value="year"/></el-select>
          <el-select v-model="rosterQuarter.quarter" aria-label="评价季度" filterable style="width:120px" @change="rosterFilterChanged"><el-option v-for="no in 4" :key="no" :label="`第${no}季度`" :value="no"/></el-select>
        </template>
        <el-date-picker v-else v-model="rosterMonth" type="month" value-format="YYYY-MM" :clearable="false" aria-label="评价月份" style="width:150px" @change="rosterFilterChanged"/>
        <el-select v-model="rosterBatchId" clearable filterable placeholder="全部培养批次" aria-label="培养批次" @change="rosterFilterChanged"><el-option v-for="batch in batches" :key="batch.id" :label="batch.name" :value="batch.id"/></el-select>
        <el-select v-model="rosterUnitId" clearable filterable placeholder="全部板块" aria-label="板块"><el-option v-for="unit in units" :key="unit.id" :label="unit.name" :value="unit.id"/></el-select>
        <el-select v-model="rosterClass" clearable filterable placeholder="全部班级" aria-label="班级"><el-option v-for="item in classes" :key="item.id" :label="item.label" :value="item.id"/></el-select>
        <el-input v-model="rosterKeyword" placeholder="姓名／工号" aria-label="姓名或工号" clearable @keyup.enter="rosterFilterChanged"/>
      </FilterBar>
      <ErrorState v-if="rosterError" :message="rosterError" @retry="loadRoster"/>
      <SectionCard :title="`${rosterPeriod==='quarter'?'季度':'月度'}评价 · ${rosterPeriodKey}`" :description="rosterPeriod==='quarter'?'季度评价按季度方案独立计分：季度评分项 + 季度答辩 + 季度加减分。':'月度评价按当月方案独立计分，只读取当月数据。'">
        <template #actions><el-button v-if="canManage&&isAdmin&&missingGrades" @click="backfillGrades">补算等级（{{missingGrades}}）</el-button><el-button v-if="canManage" @click="exportRoster">导出结果</el-button></template>
        <el-table v-loading="rosterLoading" :data="rosterRows" row-key="employeeId" empty-text="该周期范围内暂无员工" @row-click="openEmployee">
          <el-table-column label="姓名" min-width="100" fixed><template #default="s"><el-button link type="primary" @click.stop="openEmployee(s.row)">{{s.row.employeeName}}</el-button></template></el-table-column>
          <el-table-column prop="employeeNo" label="工号" min-width="140"/>
          <el-table-column prop="businessUnitName" label="板块" min-width="110"/>
          <el-table-column prop="className" label="班级" min-width="110"/>
          <el-table-column v-for="definition in rosterDims" :key="definition.code" :label="definition.shortLabel" min-width="92" sortable :sort-method="scoreSort(definition.code)"><template #default="s">{{scoreText(rosterScore(s.row,definition.code))}}</template></el-table-column>
          <el-table-column label="综合分" width="100" sortable :sort-method="(a:any,b:any)=>Number(a.finalScore??-1)-Number(b.finalScore??-1)"><template #default="s"><strong>{{scoreText(s.row.finalScore)}}</strong></template></el-table-column>
          <el-table-column label="等级" width="120"><template #default="s"><el-tag v-if="s.row.grade" effect="plain">{{s.row.grade}}</el-tag><el-tag v-else-if="s.row.status==='PUBLISHED'" size="small" type="warning" effect="plain">无等级（历史）</el-tag><span v-else class="evaluation-muted">未划分</span></template></el-table-column>
          <el-table-column label="豁免" width="130"><template #default="s"><el-tooltip v-if="s.row.waived" :content="s.row.waiverReason||''"><el-tag size="small" type="success" effect="plain">豁免 {{scoreText(s.row.waiverScore)}}</el-tag></el-tooltip><span v-else class="evaluation-muted">—</span></template></el-table-column>
          <el-table-column label="状态" width="100" sortable :sort-method="(a:any,b:any)=>(statusOrder[rosterState(a)]??9)-(statusOrder[rosterState(b)]??9)"><template #default="s"><StatusTag :status="rosterState(s.row)" :label="rosterStatusLabels[rosterState(s.row)]"/></template></el-table-column>
        </el-table>
        <p class="ev-note">点击任意一行进入该员工的单人详情；未生成汇总的员工显示“未完成”，已发布数据不受影响。</p>
      </SectionCard>
    </template>

    <template v-else>
      <ErrorState v-if="loadError" :message="loadError" @retry="load"/>

      <div class="ev-stat-grid cols-5">
        <StatCard label="最新月度综合分" :value="scoreText(latestPublished?.final_score)" tone="primary" :icon="Histogram"/>
        <StatCard label="最新季度综合分" :value="scoreText(latestQuarter?.final_score)" tone="info" :icon="Histogram"/>
        <StatCard label="已发布结果" :value="metrics.published" tone="success" :icon="Lock"/>
        <StatCard label="汇总草稿" :value="metrics.drafts" tone="info" :icon="Document"/>
        <StatCard label="存在缺失项" :value="metrics.missing" tone="warning" :icon="RefreshLeft"/>
      </div>

      <SectionCard v-if="periodFilter!=='QUARTER'" title="月度评价">
        <el-table :data="monthRows" empty-text="暂无月度评价结果">
          <el-table-column type="expand"><template #default="s"><div v-if="snapshot(s.row)" class="evaluation-snapshot"><div v-for="item in snapshot(s.row)" :key="item.code"><b>{{componentLabels[item.code as ComponentCode]||item.code}}</b><span>得分 {{scoreText(item.effectiveScore)}} / {{scoreText(item.fullScore||100)}}</span><span>权重 {{item.weight}}%</span><span>贡献 {{scoreText(item.weightedScore)}}</span><span v-if="item.code==='QUALITATIVE'">{{qualitativeBreakdownText(item)}}</span></div></div><EmptyState v-else inline title="历史记录没有分项快照"/></template></el-table-column>
          <el-table-column prop="period_key" label="月份" width="135"><template #default="s"><span>{{s.row.period_key}}</span><el-tag v-if="s.row.source_type==='HISTORICAL'" size="small" type="warning" effect="plain" class="history-tag">历史导入</el-tag></template></el-table-column><el-table-column prop="version" label="版本" width="75"><template #default="s">V{{s.row.version}}</template></el-table-column><el-table-column label="综合分" width="100"><template #default="s"><strong>{{scoreText(s.row.final_score)}}</strong></template></el-table-column><el-table-column label="绩效等级" width="130"><template #default="s"><el-tag v-if="s.row.performance_grade" effect="plain">{{performanceGradeText(s.row)}}</el-tag><el-tag v-else-if="s.row.status==='PUBLISHED'" size="small" type="warning" effect="plain">无等级（历史）</el-tag><span v-else>未划分</span><el-tag v-if="s.row.performance_pending" size="small" type="warning">绩效待修订</el-tag></template></el-table-column><el-table-column label="状态" width="100"><template #default="s"><StatusTag :status="s.row.status"/><el-tag v-if="s.row.pending_revision" size="small" type="warning">待修订</el-tag></template></el-table-column><el-table-column prop="missing_items" label="缺失项"><template #default="s"><span v-if="s.row.missing_items" class="evaluation-warning">{{String(s.row.missing_items).split(',').map((x:string)=>componentLabels[x as ComponentCode]||x).join('、')}}</span><span v-else class="evaluation-good">无</span><el-tooltip v-if="s.row.waiver_score!=null" :content="s.row.waiver_reason||''"><el-tag size="small" type="success" effect="plain" style="margin-left:6px">豁免核定 {{scoreText(s.row.waiver_score)}}</el-tag></el-tooltip></template></el-table-column><el-table-column v-if="canManage" label="操作" width="130"><template #default="s"><el-button v-if="s.row.performance_managed" link type="primary" @click="openPerformance(s.row)">绩效结果</el-button><el-button v-else-if="s.row.status==='DRAFT'" link type="primary" @click="publish(s.row)">发布</el-button><el-button v-if="isAdmin&&!s.row.performance_managed&&s.row.status==='PUBLISHED'&&s.row.source_type!=='HISTORICAL'" link @click="reopen(s.row)">重开</el-button></template></el-table-column>
        </el-table>
      </SectionCard>

      <SectionCard v-if="periodFilter!=='MONTH'" title="季度评价" description="季度评价按季度方案独立计分：季度评分项 + 季度答辩 + 季度加减分，不读取也不合成三个月度结果。">
        <template #actions>
          <el-button v-if="canManage" @click="router.push({path:'/evaluation/run/scoring',query:{period:'quarter'}})">季度评分</el-button>
        </template>
        <el-table :data="quarterRows" empty-text="暂无季度评价结果">
          <el-table-column type="expand"><template #default="s"><div class="evaluation-snapshot"><div v-for="item in snapshot(s.row)" :key="item.code"><b>{{componentLabels[item.code as ComponentCode]||item.code}}</b><span>得分 {{scoreText(item.sourceScore)}} / {{scoreText(item.fullScore||100)}}</span><span>权重 {{item.weight}}%</span><span>贡献 {{scoreText(item.weightedScore)}}</span><span v-if="item.code==='QUALITATIVE'">{{qualitativeBreakdownText(item)}}</span></div><div v-if="s.row.quarter_snapshot"><b>季度加分 / 扣分</b><span>+{{scoreText(s.row.quarter_snapshot.bonus)}} / -{{scoreText(s.row.quarter_snapshot.deduction)}}</span><span v-for="a in (s.row.quarter_snapshot.adjustments||[])" :key="a.id">{{a.adjustment_type==='BONUS'?'加分':'扣分'}} {{scoreText(a.points)}} · {{a.reason}}</span></div><EmptyState v-if="!snapshot(s.row)" inline title="该季度没有分项快照"/></div></template></el-table-column>
          <el-table-column prop="period_key" label="季度" width="110"/>
          <el-table-column prop="version" label="版本" width="75"><template #default="s">V{{s.row.version}}</template></el-table-column>
          <el-table-column label="季度综合分" width="110"><template #default="s"><strong>{{scoreText(s.row.final_score)}}</strong></template></el-table-column>
          <el-table-column label="加 / 扣分" width="130"><template #default="s">+{{scoreText(s.row.bonus)}} / -{{scoreText(s.row.deduction)}}</template></el-table-column>
          <el-table-column label="状态" width="105"><template #default="s"><StatusTag :status="s.row.status"/><el-tag v-if="s.row.pending_revision" size="small" type="warning">待修订</el-tag></template></el-table-column>
          <el-table-column prop="missing_items" label="缺失项"><template #default="s"><span v-if="s.row.missing_items" class="evaluation-warning">{{String(s.row.missing_items).split(',').map((x:string)=>componentLabels[x as ComponentCode]||x).join('、')}}</span><span v-else class="evaluation-good">无</span><el-tooltip v-if="s.row.waiver_score!=null" :content="s.row.waiver_reason||''"><el-tag size="small" type="success" effect="plain" style="margin-left:6px">豁免核定 {{scoreText(s.row.waiver_score)}}</el-tag></el-tooltip></template></el-table-column>
          <el-table-column v-if="canManage" label="操作" width="130"><template #default="s"><el-button v-if="s.row.status==='DRAFT'" link type="primary" @click="publish(s.row)">发布</el-button><el-button v-if="isAdmin&&s.row.status==='PUBLISHED'&&s.row.source_type!=='HISTORICAL'" link @click="reopen(s.row)">重开</el-button></template></el-table-column>
        </el-table>
      </SectionCard>
    </template>

    <el-dialog v-model="batchFailure.open" title="整批未发布" width="min(560px,94vw)">
      <el-alert :title="batchFailure.summary" type="warning" :closable="false" show-icon/>
      <ol class="batch-failure-list"><li v-for="item in batchFailure.items" :key="item">{{item}}</li></ol>
      <template #footer><el-button type="primary" @click="batchFailure.open=false">知道了</el-button></template>
    </el-dialog>

    <el-dialog v-model="publishDialog.open" :title="publishDialog.mode==='batch'?'一键发布':'发布评价结果'" width="min(560px,94vw)">
      <p class="publish-summary">{{publishDialog.mode==='batch'?`将发布当前筛选下的 ${publishDialog.drafts} 份草稿；已发布结果自动跳过，任一不可发布则整批都不发布。`:'发布后该员工本期成绩与 A/B/C 等级同时生效；同批次同期间还有人的成绩未发布时，整批都不发布。'}}</p>
      <el-alert title="等级按「配置 → 绩效等级比例」的当前比例结算：并列同分会进入较高档，实际人数可能多于目标人数。" type="info" :closable="false" show-icon/>
      <el-checkbox v-if="isAdmin" v-model="publishDialog.scoreOnly" style="margin-top:12px">本次仅发布成绩（等级待全员齐全后补算，需填写原因）</el-checkbox>
      <el-input v-if="isAdmin&&publishDialog.scoreOnly" v-model="publishDialog.reason" type="textarea" :rows="3" maxlength="1000" show-word-limit placeholder="填写本次只发布成绩、不结算等级的原因" style="margin-top:8px"/>
      <template #footer><el-button @click="publishDialog.open=false">取消</el-button><el-button type="primary" :loading="batchPublishing" @click="confirmPublish">确认发布</el-button></template>
    </el-dialog>

    <el-dialog v-model="settlements.open" title="等级结算结果" width="min(640px,94vw)">
      <el-alert title="成绩与等级已一起生效；目标人数按配置比例取整，并列同分会进入较高档，所以实际人数可能多于目标。" type="success" :closable="false" show-icon/>
      <el-table :data="settlements.items" size="small" style="margin-top:12px">
        <el-table-column label="期间" width="130"><template #default="s">{{s.row.period}}</template></el-table-column>
        <el-table-column label="类型" width="90"><template #default="s">{{s.row.periodType==='QUARTER'?'季度':'月度'}}</template></el-table-column>
        <el-table-column prop="participantCount" label="参评人数" width="100" align="center"/>
        <el-table-column label="目标 A/B/C" width="120" align="center"><template #default="s">{{(s.row.targets||[]).join(' / ')}}</template></el-table-column>
        <el-table-column label="实际 A/B/C" width="120" align="center"><template #default="s">{{(s.row.actual||[]).join(' / ')}}</template></el-table-column>
        <el-table-column label="并列扩档" width="100" align="center"><template #default="s"><el-tag v-if="s.row.tieExpanded" size="small" type="warning">已扩档</el-tag><span v-else class="evaluation-muted">无</span></template></el-table-column>
      </el-table>
      <template #footer><el-button type="primary" @click="settlements.open=false">知道了</el-button></template>
    </el-dialog>

    <el-dialog v-model="quarterPanel.open" title="生成季度评价" width="min(480px,94vw)">
      <el-alert title="只对已有已发布季度方案的批次生成；已发布季度不会被覆盖，需要变更请先重开。" type="info" :closable="false" show-icon/>
      <el-form label-position="top" style="margin-top:16px"><div style="display:flex;gap:10px;align-items:center"><el-input-number v-model="quarterPanel.year" :min="2000" :max="2100" :controls="false" style="width:130px"/><el-select v-model="quarterPanel.quarter" filterable style="width:140px"><el-option v-for="n in 4" :key="n" :value="n" :label="`第${n}季度`"/></el-select><span class="evaluation-muted">即 {{quarterPanel.year}}-Q{{quarterPanel.quarter}}</span></div></el-form>
      <template #footer><el-button @click="quarterPanel.open=false">取消</el-button><el-button type="primary" @click="quarterPanel.open=false;generateQuarter()">生成草稿</el-button></template>
    </el-dialog>
  </div>
</template>
<style scoped>.batch-failure-list{margin:12px 0 0;padding-left:20px;max-height:320px;overflow:auto;line-height:1.8;color:var(--ev-text-strong)}.publish-summary{margin:0 0 12px;line-height:1.7;color:var(--ev-text-strong)}</style>
