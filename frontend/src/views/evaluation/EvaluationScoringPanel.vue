<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {CircleCheck,Document,EditPen,Refresh,Right,Search,User} from '@element-plus/icons-vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {useAuthStore} from '@/stores/auth'
import {loadDictionaryValues,type DictionaryOption} from '@/utils/masterData'
import {clearRoleTodos} from '@/utils/roleTodo'
import {absentLabel,componentLabels,componentStatusLabels,scoreText,type ComponentCode,type ScoreComponent} from '@/evaluation/model'
import {qualitativeBreakdownText,qualitativeDetailRequest,qualitativeDimensionDefinitions,qualitativeProgress} from '@/evaluation/qualitative'
import {adjustmentRequest,candidatesRequest,detailRequest,generateRequest,manualEntryKey,panelComponents,parseQuarterKey,periodKey,quarterFromDate,quarterKey,snapshotNotice,stationRowState,submitRequest,type QuarterInput} from '@/evaluation/panel'
import type {EvaluationPeriod} from '@/evaluation/navigation'
import MonthlyPerformancePanel from '@/components/MonthlyPerformancePanel.vue'
import EmptyState from '@/components/evaluation/EmptyState.vue'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import StatCard from '@/components/evaluation/StatCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import '@/styles/evaluation-center.css'

type CandidateStatus='MY_PENDING'|'IN_PROGRESS'|'READY'|'PUBLISHED'|'NO_SCHEME'
interface Candidate{id:number;employee_no:string;name:string;class_id?:number;class_name?:string;class_position_id?:number;class_position_name?:string;batch_name?:string;station_name?:string;status:CandidateStatus;completedCount:number;enabledCount:number;finalScore:number|null;missingItems:ComponentCode[]}
interface ManualInput{score:number;comment:string}

const auth=useAuthStore(),route=useRoute(),router=useRouter()
const props=defineProps<{period:EvaluationPeriod;embedded?:boolean}>()
const canManage=computed(()=>auth.can('evaluation:manage'))
const canSubmit=computed(()=>auth.can('evaluation:submit'))
const isAdmin=computed(()=>['ADMIN','SUPER_ADMIN'].includes(auth.user?.role||''))
const activeTab=ref(route.query.tab==='performance'?'performance':'scores')
const detailTab=ref('content')
const month=ref(typeof route.query.month==='string'&&/^\d{4}-\d{2}$/.test(route.query.month)?route.query.month:new Date().toISOString().slice(0,7))
const quarter=reactive<QuarterInput>(typeof route.query.quarter==='string'?parseQuarterKey(route.query.quarter):quarterFromDate())
const candidates=ref<Candidate[]>([]),selected=ref<number>(),detail=ref<any>()
const loading=ref(false),queueLoading=ref(false),loadError=ref(''),keyword=ref(''),statusFilter=ref('')
const classId=ref<number|null>(null),classOptions=ref<DictionaryOption[]>([])
const classPositionId=ref<number|null>(null),classPositionOptions=ref<DictionaryOption[]>([])
const manualInputs=reactive<Record<string,ManualInput>>({})
const adjustment=reactive({type:'BONUS',points:1,reason:''})
const stationWeightOpen=ref(false),stationWeights=ref<any[]>([]),stationEditing=ref<Record<number,boolean>>({})
const qualitativeDialog=reactive<{open:boolean;loading:boolean;row:any}>({open:false,loading:false,row:null})
const qualitativeDimensionLabels=Object.fromEntries(qualitativeDimensionDefinitions.map(x=>[x.code,x.label]))

const periodName=computed(()=>props.period==='quarter'?'季度':'月度')
const keyText=computed(()=>periodKey(props.period,month.value,quarter))
const components=computed<ScoreComponent[]>(()=>panelComponents(detail.value))
/** 已发布季度详情固定展示上次发布快照；重开期间额外提示「以下为上次发布口径」。 */
const publishedNotice=computed(()=>snapshotNotice(detail.value))

const completedCount=computed(()=>components.value.filter(x=>x.enabled&&x.status!=='PENDING').length)
const enabledCount=computed(()=>components.value.filter(x=>x.enabled).length)
const filteredCandidates=computed(()=>{const q=keyword.value.trim().toLowerCase();return candidates.value.filter(x=>(!classId.value||x.class_id===classId.value)&&(!classPositionId.value||x.class_position_id===classPositionId.value)&&(!statusFilter.value||x.status===statusFilter.value)&&(!q||`${x.name} ${x.employee_no} ${x.class_name||''} ${x.class_position_name||''} ${x.batch_name||''} ${x.station_name||''}`.toLowerCase().includes(q)))})
const queueCounts=computed(()=>Object.fromEntries(['MY_PENDING','IN_PROGRESS','READY','PUBLISHED','NO_SCHEME'].map(status=>[status,candidates.value.filter(x=>x.status===status).length])))
const selectedCandidate=computed(()=>candidates.value.find(x=>x.id===selected.value))
const stationComponent=computed<ScoreComponent|undefined>(()=>components.value.find(x=>x.code==='STATION'))
const stationWeightTotal=computed(()=>Number(stationWeights.value.reduce((sum,row)=>sum+Number(row.weight||0),0).toFixed(2)))
const stationModeLabels:Record<string,string>={AUTO_BY_DAYS:'按在站天数自动加权',PRIMARY_STATION:'仅采用在站最久站点',MANUAL:'管理员手动设置权重'}

const peopleComponents:ComponentCode[]=['SKILL_MENTOR','TECH_MANAGER','AREA_MANAGER','CLASS_TEACHER']
function isPeopleComponent(code:ComponentCode){return peopleComponents.includes(code)}
function manualKey(code:ComponentCode,scopeId?:number|null){return manualEntryKey(code,scopeId)}
function inputFor(code:ComponentCode,scopeId?:number|null){const key=manualKey(code,scopeId);return manualInputs[key]||(manualInputs[key]={score:0,comment:''})}
function entryCanEvaluate(component:ScoreComponent,entry?:Record<string,any>|null){
  return entry?.canEvaluate===true
}
function jump(component:ScoreComponent){
  if(component.code==='DEFENSE')return router.push({path:'/evaluation/run/defenses',query:{period:props.period==='quarter'?'quarter':'month'}})
  router.push(component.code==='EXAM'?'/exams/results':'/task-scoring?status=MY_PENDING')
}
function candidateProgress(row:Candidate){return row.enabledCount?Math.round(row.completedCount*100/row.enabledCount):0}
function chooseCandidate(id:number){selected.value=id}
function periodChanged(){
  selected.value=undefined
  router.replace({query:{...route.query,period:props.period==='quarter'?'quarter':'month',month:props.period==='quarter'?undefined:month.value,quarter:props.period==='quarter'?quarterKey(quarter):undefined}})
  loadCandidates()
}

async function loadCandidates(){
  queueLoading.value=true
  try{
    const request=candidatesRequest(props.period,month.value,quarter)
    candidates.value=(await api.get<any,Envelope<Candidate[]>>(request.url,{params:request.params})).data
    const requested=Number(route.query.employeeId)
    if(requested&&candidates.value.some(x=>x.id===requested))selected.value=requested
    else if(!selected.value||!candidates.value.some(x=>x.id===selected.value))selected.value=(candidates.value.find(x=>x.status==='MY_PENDING')||candidates.value.find(x=>x.status==='IN_PROGRESS')||candidates.value[0])?.id
  }finally{queueLoading.value=false}
}
function hydrateInputs(){
  for(const key of Object.keys(manualInputs))delete manualInputs[key]
  for(const component of components.value){
    if(isPeopleComponent(component.code)){for(const row of component.breakdown||[])if(Number(row.evaluatorId)===Number(auth.user?.id))Object.assign(inputFor(component.code),{score:Number(row.score||0),comment:row.comment||''})}
    else if(component.code==='STATION'){for(const row of component.breakdown||[]){const own=(row.evaluations||[]).find((x:any)=>Number(x.evaluatorId)===Number(auth.user?.id));if(row.canEvaluate)Object.assign(inputFor('STATION',row.stationId),{score:Number(own?.score||0),comment:own?.comment||''})}}
  }
}
async function loadDetail(){
  if(!selected.value){detail.value=undefined;return}
  loading.value=true;loadError.value='';detail.value=undefined
  try{const request=detailRequest(props.period,selected.value,month.value,quarter);detail.value=(await api.get<any,Envelope<any>>(request.url,{params:request.params})).data;hydrateInputs()}
  catch(error:any){loadError.value=error?.response?.data?.message||`当前${periodName.value}尚未配置可用评价方案`}
  finally{loading.value=false}
}
async function refreshAll(){await loadCandidates();await loadDetail()}
async function submit(component:ScoreComponent,scopeId?:number){
  const input=inputFor(component.code,scopeId)
  if(!String(input.comment||'').trim())return ElMessage.warning('请填写评价意见后再提交')
  const request=submitRequest(props.period,component.code,Number(selected.value),month.value,quarter,scopeId??null,Number(input.score||0),input.comment)
  await api.put(request.url,request.body)
  if(scopeId!==undefined)stationEditing.value[scopeId]=false
  ElMessage.success(`${componentLabels[component.code]}已提交`)
  clearRoleTodos(auth.user?.id)
  await refreshAll()
}
function stationState(row:Record<string,any>){return stationRowState(row,auth.user?.id)}
/** 定性维度明细只给管理端看各评分人四维；其他角色后端只会返回本人那一条。 */
async function openQualitativeDetail(){
  if(!selected.value)return
  qualitativeDialog.open=true;qualitativeDialog.loading=true;qualitativeDialog.row=null
  const request=qualitativeDetailRequest(props.period==='quarter'?'QUARTER':'MONTH',Number(selected.value),{month:month.value,quarter:quarterKey(quarter)})
  try{qualitativeDialog.row=(await api.get<any,Envelope<any>>(request.url,{params:request.params})).data}
  catch(error:any){ElMessage.warning(error?.response?.data?.message||'定性评价明细加载失败')}
  finally{qualitativeDialog.loading=false}
}
async function override(component:ScoreComponent){
  if(props.period==='quarter')return
  const max=Number(component.fullScore||100)
  const value=Number((await ElMessageBox.prompt(`请输入 0 至 ${max} 分；系统原始分为 ${scoreText(component.sourceScore)}`,'人工核定',{confirmButtonText:'下一步',cancelButtonText:'取消',inputPattern:new RegExp(`^(?:${max}(?:\\.0{1,2})?|(?:\\d|[1-9]\\d)(?:\\.\\d{1,2})?)$`),inputErrorMessage:`请输入不超过 ${max} 的分数`})).value)
  if(value>max)return ElMessage.warning(`评分不能超过 ${max}`)
  const reason=(await ElMessageBox.prompt('说明为什么需要人工核定','核定原因',{confirmButtonText:'确认核定',cancelButtonText:'取消',inputPlaceholder:'填写核定原因'})).value
  await api.put(`/evaluation/monthly/overrides/${component.code}`,{employeeId:selected.value,month:month.value,score:value,reason})
  ElMessage.success('人工核定已保存');await refreshAll()
}
async function removeOverride(component:ScoreComponent){
  await ElMessageBox.confirm('撤销后将恢复自动或原始人工评分，确认继续吗？','撤销人工核定',{type:'warning',confirmButtonText:'确认撤销',cancelButtonText:'取消'})
  await api.delete(`/evaluation/monthly/overrides/${component.code}`,{params:{employeeId:selected.value,month:month.value}})
  await refreshAll()
}
async function addAdjustment(){
  if(!adjustment.reason.trim())return ElMessage.warning('请填写加扣分原因')
  const request=adjustmentRequest(props.period,Number(selected.value),month.value,quarter,adjustment.type,adjustment.points,adjustment.reason)
  await api.post(request.url,request.body)
  ElMessage.success('加扣分已登记');adjustment.reason='';await refreshAll()
}
async function generate(){
  const request=generateRequest(props.period,month.value,quarter)
  const count=(await api.post<any,Envelope<number>>(request.url,null,{params:request.params})).data
  ElMessage.success(props.period==='quarter'?`已生成 ${count} 份季度草稿`:`已生成或刷新 ${count} 份月度汇总草稿`)
  await refreshAll()
}
function openStationWeights(){stationWeights.value=(stationComponent.value?.breakdown||[]).map((x:any)=>({stationId:x.stationId,stationName:x.stationName,days:x.days,weight:Number(x.weight)}));stationWeightOpen.value=true}
async function saveStationWeights(){if(stationWeightTotal.value!==100)return ElMessage.warning('站点权重合计必须为 100%');await api.put('/evaluation/monthly/station-weights',{employeeId:selected.value,month:month.value,stations:stationWeights.value.map(x=>({stationId:x.stationId,weight:x.weight}))});ElMessage.success('站点权重已按本员工本月单独保存');stationWeightOpen.value=false;await refreshAll()}
async function resetStationWeights(){await ElMessageBox.confirm('确认恢复模板设定的自动站点权重吗？','恢复自动权重',{confirmButtonText:'恢复自动',cancelButtonText:'取消'});await api.delete('/evaluation/monthly/station-weights',{params:{employeeId:selected.value,month:month.value}});stationWeightOpen.value=false;await refreshAll()}

watch(()=>props.period,()=>{selected.value=undefined;loadCandidates()})
watch(()=>route.query.tab,value=>{activeTab.value=value==='performance'?'performance':'scores'})
watch([month,()=>quarter.year,()=>quarter.quarter],()=>{selected.value=undefined;loadCandidates()})
watch(classId,()=>{selected.value=undefined;loadCandidates()})
watch(classPositionId,()=>{selected.value=undefined;loadCandidates()})
watch(selected,async value=>{if(value){if(Number(route.query.employeeId)!==value)await router.replace({query:{...route.query,employeeId:String(value)}});await loadDetail()}})
onMounted(async()=>{[classOptions.value,classPositionOptions.value]=await Promise.all([loadDictionaryValues('CLASS'),loadDictionaryValues('CLASS_POSITION')]);await loadCandidates()})
</script>

<template>
  <div class="ev-page">
    <PageHeader :eyebrow="props.embedded?`${periodName}评价`:'综合评价 · 执行'" :title="props.embedded?`${periodName}评价打分`:'评价打分'" :description="props.embedded?'':`${periodName}评价按${periodName}方案独立计分；评分人由系统自动指派，匹配不到的例外在“评分人例外”中补齐。`">
      <template #actions>
        <el-date-picker v-if="props.period==='month'" v-model="month" type="month" value-format="YYYY-MM" :clearable="false" @change="periodChanged"/>
        <template v-else>
          <el-input-number v-model="quarter.year" :min="2000" :max="2100" :controls="false" style="width:110px" @change="periodChanged"/>
          <el-select v-model="quarter.quarter" filterable style="width:120px" @change="periodChanged"><el-option v-for="n in 4" :key="n" :value="n" :label="`第${n}季度`"/></el-select>
        </template>
        <el-button v-if="activeTab==='scores'" :icon="Refresh" @click="refreshAll">刷新</el-button>
        <el-button v-if="canManage&&activeTab==='scores'" type="primary" @click="generate">生成{{periodName}}汇总</el-button>
      </template>
    </PageHeader>
    <el-tabs v-if="canManage" v-model="activeTab"><el-tab-pane :label="`${periodName}评分`" name="scores"/><el-tab-pane label="绩效划分" name="performance"/></el-tabs>
    <MonthlyPerformancePanel v-if="canManage&&activeTab==='performance'" :month="props.period==='month'?month:undefined" :quarter="props.period==='quarter'?quarterKey(quarter):undefined" :period="props.period"/>
    <div v-else class="monthly-review-layout">
      <aside class="employee-review-queue" v-loading="queueLoading">
        <div class="queue-title"><div><h2>员工队列</h2></div><el-tag effect="plain">{{filteredCandidates.length}} 人</el-tag></div>
        <el-input v-model="keyword" :prefix-icon="Search" clearable placeholder="搜索姓名、工号、班级、批次或站点"/>
        <el-select v-model="classId" clearable filterable placeholder="全部班级" style="width:100%;margin-top:10px"><el-option v-for="item in classOptions" :key="item.id" :label="item.label" :value="item.id"/></el-select>
        <el-select v-model="classPositionId" clearable filterable placeholder="全部班级职务" style="width:100%;margin-top:10px"><el-option v-for="item in classPositionOptions" :key="item.id" :label="item.label" :value="item.id"/></el-select>
        <div class="queue-filters">
          <button :class="{active:!statusFilter}" @click="statusFilter=''">全部 <b>{{candidates.length}}</b></button>
          <button :class="{active:statusFilter==='MY_PENDING'}" @click="statusFilter='MY_PENDING'">待我评价 <b>{{queueCounts.MY_PENDING}}</b></button>
          <button :class="{active:statusFilter==='IN_PROGRESS'}" @click="statusFilter='IN_PROGRESS'">进行中 <b>{{queueCounts.IN_PROGRESS}}</b></button>
          <button :class="{active:statusFilter==='READY'}" @click="statusFilter='READY'">已齐全 <b>{{queueCounts.READY}}</b></button>
        </div>
        <div class="queue-list">
          <button v-for="row in filteredCandidates" :key="row.id" class="queue-person" :class="{selected:row.id===selected}" @click="chooseCandidate(row.id)">
            <span class="person-avatar">{{row.name.slice(0,1)}}</span>
            <span class="person-main"><strong>{{row.name}} <small>{{row.employee_no}}</small></strong><em>{{row.class_name||'未分配班级'}} · {{row.batch_name||'未分配批次'}} · {{row.station_name||'未分配站点'}}</em><span class="person-progress"><i :style="{width:`${candidateProgress(row)}%`}"></i></span></span>
            <span class="person-state"><StatusTag :status="row.status" size="small"/><b>{{row.completedCount}}/{{row.enabledCount}}</b></span>
          </button>
          <EmptyState v-if="!filteredCandidates.length" inline title="当前筛选条件下没有员工" description="换一个班级、职务或状态筛选，或清空搜索关键词。"/>
        </div>
      </aside>

      <main class="monthly-review-detail" v-loading="loading">
        <div v-if="!selectedCandidate" class="detail-empty"><el-icon><User/></el-icon><h3>请选择一名员工</h3></div>
        <template v-else>
          <div class="detail-person-head"><div><h2>{{selectedCandidate.name}} <small>{{selectedCandidate.employee_no}}</small></h2><p>{{selectedCandidate.batch_name||'未分配批次'}} · {{selectedCandidate.station_name||'未分配站点'}} · {{keyText}}</p></div><StatusTag :status="selectedCandidate.status"/></div>
          <el-alert v-if="loadError" :title="loadError" :description="`请先在“模板与方案”中把${periodName}模板应用到该员工所属批次并发布方案。`" type="warning" :closable="false" show-icon/>
          <template v-else-if="detail">
            <el-alert v-if="detail.pendingRevision" title="本月存在关联修订，正式结果在成组审核发布前保持不变。" type="info" :closable="false"/>
            <el-alert v-if="publishedNotice" :title="publishedNotice" description="草稿改动在重新发布前不影响这里的正式成绩与定性口径。" type="info" :closable="false" show-icon/>
            <el-alert v-if="detail.locked" :title="`该${periodName}结果已经发布并锁定`" description="如确需修改，请由管理员在结果中心重开。" type="warning" :closable="false" show-icon/>
            <div class="ev-stat-grid detail-stats">
              <StatCard label="当前模板" :value="detail.templateName||`方案 V${detail.schemeVersion}`" tone="primary" :icon="Document"/>
              <StatCard label="已完成评分项" :value="`${completedCount} / ${enabledCount}`" tone="success" :icon="CircleCheck"/>
              <StatCard label="加分 / 扣分" :value="`${scoreText(detail.bonus)} / ${scoreText(detail.deduction)}`" tone="info" :icon="EditPen"/>
              <StatCard :label="`${periodName}综合分`" :value="scoreText(detail.finalScore)" tone="warning" :icon="Right"/>
            </div>

            <el-tabs v-model="detailTab">
              <el-tab-pane label="评分内容" name="content">
            <div class="evaluation-component-grid monthly-components">
              <article v-for="component in components" :key="component.code" class="evaluation-component-card" :class="{disabled:!component.enabled}">
                <div class="evaluation-component-head"><strong>{{componentLabels[component.code as ComponentCode]}}</strong><el-tag :type="component.status==='PENDING'?'warning':component.status==='DISABLED'?'info':'success'" effect="plain">{{componentStatusLabels[component.status]||component.status}}</el-tag></div>
                <div class="evaluation-score-line"><span>有效得分</span><b>{{scoreText(component.effectiveScore)}}<small> / {{scoreText(component.fullScore)}}</small></b></div>
                <div class="evaluation-score-meta"><span>综合权重 {{component.weight}}%</span><span>综合贡献 {{scoreText(component.weightedScore)}}</span></div>

                <template v-if="component.code==='DEFENSE'">
                  <div v-for="(row,index) in component.breakdown||[]" :key="row.sourceId||index" class="source-breakdown">
                    <p>{{row.taskName||row.name||'答辩成绩'}} · V{{row.version}} · 已发布</p><p>成绩 {{scoreText(row.score)}} / {{scoreText(row.fullScore)}}</p>
                  </div>
                  <p v-if="component.recordedButDisabled" class="evaluation-warning">已记录，当前方案未启用，不计入综合分</p>
                  <p v-else-if="component.enabled&&!component.breakdown?.length" class="evaluation-warning">{{component.missingReason||'答辩成绩尚未发布'}}</p>
                  <el-button v-if="canManage" link type="primary" @click="jump(component)">前往答辩场次</el-button>
                </template>
                <template v-else-if="component.enabled&&component.sourceType==='AUTO'">
                  <div v-if="component.breakdown?.length" class="source-breakdown">
                    <div v-for="row in component.breakdown" :key="row.sourceCode||row.sourceId" class="source-breakdown-row"><span><strong>{{row.name}}</strong><small>{{row.status==='ABSENT'?absentLabel(row):row.status==='PENDING'?'等待成绩':'内部权重 '+row.weight+'%'}}</small></span><b>{{scoreText(row.scorePercent)}}</b><em>{{row.contribution===null?'—':`贡献 ${scoreText(row.contribution)}`}}</em></div>
                  </div>
                  <p v-else class="evaluation-muted">本{{periodName}}暂无已分配的{{component.code==='EXAM'?'考试成绩':'任务'}}。</p>
                  <el-button link type="primary" @click="jump(component)">前往{{component.code==='EXAM'?'考试成绩':'任务审核'}} <el-icon><Right/></el-icon></el-button>
                </template>

                <template v-else-if="component.enabled&&component.code==='QUALITATIVE'">
                  <div class="manual-progress">{{qualitativeProgress(component)?.text||'尚未生成定性评价任务'}}</div>
                  <p class="evaluation-muted">{{qualitativeBreakdownText(component)}}</p>
                  <p v-if="!component.rawScore" class="evaluation-warning">{{component.missingReason||'定性评价尚无评分人提交，该维度按缺项处理'}}</p>
                  <el-button v-else-if="canManage" link type="primary" @click="openQualitativeDetail">查看各评分人四维明细</el-button>
                </template>

                <template v-else-if="component.enabled&&isPeopleComponent(component.code)">
                  <div class="manual-progress">{{componentLabels[component.code as ComponentCode]}}提交 {{component.submittedCount||0}} / {{component.requiredCount||0}}<span v-if="component.partialScore!==null&&component.partialScore!==undefined">当前平均 {{scoreText(component.partialScore)}}</span></div>
                  <div v-for="(row,index) in component.breakdown||[]" :key="row.evaluatorId||index" class="manual-review-row">
                    <div class="manual-review-head"><strong>{{row.evaluatorName}}</strong><el-tag size="small" :type="row.status==='SUBMITTED'?'success':'warning'" effect="plain">{{row.status==='SUBMITTED'?'已提交':'待提交'}}</el-tag></div>
                    <template v-if="entryCanEvaluate(component,row)&&!detail.locked"><el-input-number v-model="inputFor(component.code).score" :min="0" :max="Number(component.fullScore||100)" :precision="2" controls-position="right"/><el-input v-model="inputFor(component.code).comment" type="textarea" :rows="3" maxlength="1000" show-word-limit placeholder="填写评价事实、表现与改进建议"/><el-button type="primary" :disabled="!inputFor(component.code).comment.trim()" @click="submit(component)">提交我的{{componentLabels[component.code as ComponentCode]}}</el-button></template>
                    <template v-else><p class="evaluation-muted">评分：{{scoreText(row.score)}}<span v-if="row.comment"> · {{row.comment}}</span></p></template>
                  </div>
                  <el-alert v-if="!component.breakdown?.length" :title="`系统未匹配到${componentLabels[component.code as ComponentCode]}评分人，请在“评分人例外”中补充评分人`" type="warning" :closable="false"/>
                  <el-alert v-else-if="(component.requiredCount||0)>1&&(component.submittedCount||0)<(component.requiredCount||0)" title="全部评分人提交后才形成正式平均分" type="info" :closable="false"/>
                </template>

                <template v-else-if="component.enabled&&component.code==='STATION'">
                  <div class="manual-progress">{{stationModeLabels[component.aggregationMode||'AUTO_BY_DAYS']||component.aggregationMode}}<el-button v-if="props.period==='month'&&isAdmin&&!detail.locked&&!detail.pendingRevision&&component.breakdown?.length" link type="primary" @click="openStationWeights">调整权重</el-button></div>
                  <div v-for="row in component.breakdown||[]" :key="row.stationId" class="station-review-row">
                    <div class="manual-review-head"><strong>{{row.stationName}}</strong><span>{{row.days}} 天 · 权重 {{row.weight}}%</span></div>
                    <p v-if="row.reviewerCount" class="evaluation-muted">评分进度：{{row.submittedCount||0}} / {{row.reviewerCount}}<span v-if="row.evaluations?.some((x:any)=>x.score!==null)"> · 已评：{{row.evaluations.filter((x:any)=>x.score!==null).map((x:any)=>`${x.evaluatorName} ${scoreText(x.score)}分`).join('、')}}</span></p>
                    <template v-if="row.canEvaluate&&row.status!=='IGNORED'&&!detail.locked">
                      <div v-if="stationState(row).submitted&&!stationEditing[row.stationId]" class="station-submitted">
                        <el-tag type="success" effect="plain">我已提交 {{scoreText(stationState(row).mine?.score)}} 分</el-tag>
                        <span v-if="stationState(row).waiting" class="evaluation-muted">已提交，等待另一位站长提交（{{row.submittedCount}} / {{row.reviewerCount}}）后形成正式平均分</span>
                        <el-button link type="primary" @click="stationEditing[row.stationId]=true">修改我的评价</el-button>
                      </div>
                      <template v-else>
                        <el-input-number v-model="inputFor('STATION',row.stationId).score" :min="0" :max="Number(component.fullScore||100)" :precision="2" controls-position="right"/><el-input v-model="inputFor('STATION',row.stationId).comment" type="textarea" :rows="2" maxlength="1000" show-word-limit placeholder="填写该员工在本站期间的表现"/><div class="station-submit-actions"><el-button type="primary" :disabled="!inputFor('STATION',row.stationId).comment.trim()" @click="submit(component,row.stationId)">提交本站评价</el-button><el-button v-if="stationState(row).submitted" link @click="stationEditing[row.stationId]=false">取消修改</el-button></div>
                      </template>
                    </template>
                    <el-tag v-else size="small" :type="row.status==='SUBMITTED'?'success':'info'" effect="plain">{{row.status==='IGNORED'?'本周期不计分':row.status==='SUBMITTED'?`站点得分 ${scoreText(row.score)}`:'等待站点负责人评价'}}</el-tag>
                  </div>
                  <el-alert v-if="!component.breakdown?.length" title="系统未匹配到站点负责人，请在“评分人例外”中补充评分人" type="warning" :closable="false"/>
                </template>

                <p v-if="component.overrideScore!==null&&component.overrideScore!==undefined" class="evaluation-warning">已人工核定：{{component.overrideReason}}（{{component.overrideBy}}）</p>
                <div v-if="props.period==='month'&&isAdmin&&component.code!=='DEFENSE'&&component.enabled&&!detail.locked&&!detail.pendingRevision" class="evaluation-head-actions override-actions"><el-button size="small" @click="override(component)">{{component.overrideScore===null||component.overrideScore===undefined?'人工核定':'修改核定'}}</el-button><el-button v-if="component.overrideScore!==null&&component.overrideScore!==undefined" size="small" @click="removeOverride(component)">撤销</el-button></div>
              </article>
            </div>

            <div class="evaluation-total-card"><div><span>当前{{periodName}}综合分</span><strong>{{scoreText(detail.finalScore)}}</strong></div><div v-if="detail.missingItems.length" class="evaluation-missing">待补齐：{{detail.missingItems.map((x:ComponentCode)=>componentLabels[x]).join('、')}}</div><div v-else>所有启用项已齐全，可以生成并发布汇总。</div></div>
              </el-tab-pane>
              <el-tab-pane v-if="canManage" label="加减分登记" name="adjustment">
                <section class="adjustment-panel"><div><h3>加扣分登记</h3></div><div class="evaluation-filters"><el-select v-model="adjustment.type" filterable><el-option label="加分" value="BONUS"/><el-option label="扣分" value="DEDUCTION"/></el-select><el-input-number v-model="adjustment.points" :min="0.01" :precision="2" controls-position="right"/><el-input v-model="adjustment.reason" maxlength="1000" placeholder="填写事实依据和原因"/><el-button type="primary" :disabled="detail.locked||detail.pendingRevision||!adjustment.reason.trim()" @click="addAdjustment">登记</el-button></div></section>
              </el-tab-pane>
            </el-tabs>
          </template>
        </template>
      </main>
    </div>

    <el-dialog v-model="qualitativeDialog.open" title="定性评价 · 各评分人四维明细" width="min(760px, 94vw)">
      <div v-loading="qualitativeDialog.loading">
        <p v-if="qualitativeDialog.row" class="evaluation-muted">{{qualitativeBreakdownText({...qualitativeDialog.row,code:'QUALITATIVE',balancedScore:qualitativeDialog.row.finalScore})}}</p>
        <el-table :data="qualitativeDialog.row?.reviewers||[]" empty-text="尚无评分人提交">
          <el-table-column prop="reviewerName" label="评分人" min-width="120"/>
          <el-table-column label="四维得分" min-width="260"><template #default="s">{{(s.row.dimensions||[]).map((d:any)=>`${qualitativeDimensionLabels[d.dimensionCode]||d.dimensionCode} ${scoreText(d.score)}`).join(' · ')}}</template></el-table-column>
          <el-table-column label="加权总分" width="100"><template #default="s"><strong>{{scoreText(s.row.totalScore)}}</strong></template></el-table-column>
          <el-table-column prop="comment" label="评语" min-width="180"/>
        </el-table>
      </div>
    </el-dialog>

    <el-dialog v-model="stationWeightOpen" title="调整本员工本月站点权重" width="min(620px, 94vw)" :close-on-click-modal="false">
      <el-alert title="只影响当前员工当前月份" description="默认按实际在站天数计算。手动调整后会完整记录，恢复自动权重时将重新按模板计算。" type="info" :closable="false" show-icon/>
      <div class="station-weight-editor"><div v-for="row in stationWeights" :key="row.stationId"><span><strong>{{row.stationName}}</strong><small>实际在站 {{row.days}} 天</small></span><el-input-number v-model="row.weight" :min="0" :max="100" :precision="2" controls-position="right"/><b>%</b></div></div>
      <div class="template-total"><span>权重合计</span><strong :class="{bad:stationWeightTotal!==100}">{{stationWeightTotal.toFixed(2)}}%</strong></div>
      <template #footer><el-button v-if="stationComponent?.aggregationMode==='MANUAL'" @click="resetStationWeights">恢复自动权重</el-button><el-button @click="stationWeightOpen=false">取消</el-button><el-button type="primary" :disabled="stationWeightTotal!==100" @click="saveStationWeights">保存权重</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.monthly-review-layout{display:grid;grid-template-columns:330px minmax(0,1fr);gap:16px;align-items:start}.employee-review-queue,.monthly-review-detail{border:1px solid var(--ev-border);border-radius:12px;background:#fff;box-shadow:0 4px 16px rgba(0,0,0,.04)}.employee-review-queue{position:sticky;top:16px;overflow:hidden}.queue-title,.detail-person-head{display:flex;align-items:flex-start;justify-content:space-between;gap:12px;padding:19px 20px}.queue-title h2,.detail-person-head h2{margin:2px 0 0;color:#313131;font-size:20px}.queue-title .eyebrow,.detail-person-head .eyebrow{color:var(--app-primary);font-size:14px;font-weight:700}.employee-review-queue>.el-input{width:calc(100% - 40px);margin:0 20px 13px}.queue-filters{display:grid;grid-template-columns:repeat(2,1fr);gap:6px;padding:0 20px 14px;border-bottom:1px solid var(--ev-border)}.queue-filters button{display:flex;justify-content:space-between;padding:8px 9px;border:1px solid var(--ev-border);border-radius:7px;color:#747474;background:#fff;cursor:pointer}.queue-filters button.active{border-color:var(--app-primary);color:var(--app-primary);background:var(--app-page-bg)}.queue-list{max-height:calc(100vh - 300px);overflow:auto}.queue-person{display:grid;width:100%;grid-template-columns:38px minmax(0,1fr) auto;gap:10px;align-items:center;padding:14px 16px;border:0;border-bottom:1px solid var(--ev-border);text-align:left;background:#fff;cursor:pointer}.queue-person:hover,.queue-person.selected{background:var(--app-page-bg)}.queue-person.selected{box-shadow:inset 3px 0 var(--app-primary)}.person-avatar{display:flex;width:38px;height:38px;align-items:center;justify-content:center;border-radius:10px;color:var(--app-primary);background:var(--app-page-bg);font-weight:700}.person-main strong,.person-main em{display:block}.person-main strong{font-size:14px;color:#343434}.person-main strong small{font-weight:400;color:var(--ev-text-muted)}.person-main em{overflow:hidden;margin-top:4px;color:var(--ev-text-muted);font-size:14px;font-style:normal;text-overflow:ellipsis;white-space:nowrap}.person-progress{display:block;height:3px;margin-top:8px;border-radius:3px;background:var(--ev-border)}.person-progress i{display:block;height:100%;border-radius:3px;background:var(--app-primary)}.person-state{text-align:right}.person-state>b{display:block;margin-top:5px;color:var(--ev-text-muted);font-size:14px}.monthly-review-detail{min-height:530px;padding:0 20px 20px}.detail-person-head{margin:0 -20px 16px;border-bottom:1px solid var(--ev-border)}.detail-person-head h2 small{margin-left:6px;color:var(--ev-text-muted);font-size:14px;font-weight:400}.detail-person-head p{margin:5px 0 0;color:var(--ev-text-muted);font-size:14px}.detail-empty{padding:120px 20px;text-align:center;color:var(--ev-text-muted)}.detail-empty .el-icon{font-size:42px}.detail-empty h3{margin:12px 0 4px;color:#545454}.detail-empty p{margin:0}.detail-stats{margin-top:16px}.monthly-components{grid-template-columns:repeat(2,minmax(280px,1fr))}.source-breakdown{margin:10px 0;border-top:1px solid var(--ev-border)}.source-breakdown-row{display:grid;grid-template-columns:minmax(0,1fr) 52px 80px;gap:8px;align-items:center;padding:9px 0;border-bottom:1px solid var(--ev-border);font-size:14px}.source-breakdown-row strong,.source-breakdown-row small{display:block}.source-breakdown-row small{margin-top:2px;color:var(--ev-text-muted)}.source-breakdown-row>b{text-align:right}.source-breakdown-row>em{color:#7b7b7b;font-style:normal;text-align:right}.manual-progress{display:flex;align-items:center;justify-content:space-between;margin:10px 0;padding:9px 11px;border-radius:7px;color:#606060;background:var(--app-page-bg);font-size:14px}.manual-review-row,.station-review-row{margin-top:9px;padding:11px;border:1px solid var(--ev-border);border-radius:8px}.manual-review-head{display:flex;align-items:center;justify-content:space-between;gap:10px;margin-bottom:8px;font-size:14px}.manual-review-head>span{color:var(--ev-text-muted)}.manual-review-row .el-input-number,.manual-review-row .el-textarea,.station-review-row .el-input-number,.station-review-row .el-textarea{width:100%;margin-bottom:8px}.override-actions{margin-top:10px}.adjustment-panel{margin-top:16px;padding:16px;border:1px solid var(--ev-border);border-radius:9px;background:var(--app-page-bg)}.adjustment-panel h3{margin:0;font-size:16px}.adjustment-panel p{margin:5px 0 12px;color:var(--ev-text-muted);font-size:14px}.adjustment-panel .el-input{min-width:240px;flex:1}.station-submitted{display:flex;flex-wrap:wrap;align-items:center;gap:10px;margin-top:4px}.station-submitted .evaluation-muted{font-size:13px}.station-submit-actions{display:flex;align-items:center;gap:8px}.station-weight-editor{margin-top:15px}.station-weight-editor>div{display:grid;grid-template-columns:minmax(0,1fr) 160px 20px;gap:9px;align-items:center;padding:10px 0;border-bottom:1px solid var(--ev-border)}.station-weight-editor span strong,.station-weight-editor span small{display:block}.station-weight-editor span small{margin-top:3px;color:var(--ev-text-muted)}
@media(max-width:1180px){.monthly-review-layout{grid-template-columns:280px minmax(0,1fr)}.monthly-components{grid-template-columns:1fr}}
@media(max-width:760px){.monthly-review-layout{grid-template-columns:1fr}.employee-review-queue{position:static}.queue-list{max-height:420px}.monthly-review-detail{padding:0 14px 14px}.detail-person-head{margin:0 -14px 14px}.station-weight-editor>div{grid-template-columns:1fr 130px 18px}}
</style>
