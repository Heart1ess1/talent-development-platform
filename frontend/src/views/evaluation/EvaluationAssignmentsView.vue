<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {useRouter} from 'vue-router'
import {Calendar,EditPen,Plus,Refresh,Setting,UserFilled} from '@element-plus/icons-vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import TimeWindowEditor from '@/components/TimeWindowEditor.vue'
import {windowPayload,localDateTime} from '@/utils/timeWindow'
import {api,type Envelope} from '@/api'
import {componentLabels,type ComponentCode} from '@/evaluation/model'
import {loadDictionaryValues,loadEnabledBusinessUnits,type DictionaryOption} from '@/utils/masterData'
import '@/styles/evaluation-center.css'

type ManualComponent='MENTOR'|'STATION'|'TRAINING'
type TargetType='ALL'|'BATCH'|'BUSINESS_UNIT'
interface Summary{component:ManualComponent;taskCount:number;employeeCount:number;unassignedCount:number;pendingCount:number;completedCount:number;coveredTaskCount:number;ruleCount:number;reviewerCount:number}
interface Reviewer{id:number;username:string;display_name:string;role:string}
interface ScopeRule{id:number;period_month:string;component_type:ManualComponent;target_type:TargetType;target_id:number;targetName:string;due_at?:string;note?:string;reviewers:Reviewer[];matchedEmployeeCount:number;matchedTaskCount:number}
interface RatingTask{id:number;employee_no:string;employee_name:string;class_id?:number;class_name?:string;class_position_id?:number;class_position_name?:string;batch_name?:string;business_unit_name?:string;scope_name?:string;component_type:ManualComponent;status:string;reviewerCount:number;submittedCount:number;reviewers:Array<{reviewerName:string}>}

const generationOpen=ref(false),generation=reactive<any>({scheduleMode:'IMMEDIATE',startsAt:'',endsAt:'',baseDate:localDateTime().slice(0,10),offsetDays:7})
const router=useRouter(),loading=ref(false),month=ref(new Date().toISOString().slice(0,7))
const summaries=ref<Summary[]>([]),batches=ref<any[]>([]),businessUnits=ref<any[]>([])
const drawerOpen=ref(false),drawerLoading=ref(false),saving=ref(false),activeComponent=ref<ManualComponent>('MENTOR')
const rules=ref<ScopeRule[]>([]),reviewerOptions=ref<Reviewer[]>([]),employeeTasks=ref<RatingTask[]>([])
const editingId=ref<number|null>(null),detailKeyword=ref('')
const detailClassId=ref<number|null>(null),classOptions=ref<DictionaryOption[]>([])
const detailClassPositionId=ref<number|null>(null),classPositionOptions=ref<DictionaryOption[]>([])
const form=reactive<{targetType:TargetType;targetId:number|null;reviewerIds:number[];dueAt:string;note:string}>({targetType:'ALL',targetId:null,reviewerIds:[],dueAt:'',note:''})
const componentMeta:Record<ManualComponent,{title:string;description:string;color:string}>={
  MENTOR:{title:'导师评价任务',description:'按全员、批次或板块统一配置导师评分人',color:'blue'},
  STATION:{title:'站点评价任务',description:'为对应人员范围统一配置站点评分人',color:'violet'},
  TRAINING:{title:'培训评价任务',description:'为培训评价统一配置一名或多名评分人',color:'green'}
}
const targetLabels:Record<TargetType,string>={ALL:'全员默认',BATCH:'指定批次',BUSINESS_UNIT:'指定板块'}
const statusLabels:Record<string,string>={UPCOMING:'未开始',UNASSIGNED:'未分配',PENDING:'待评分',IN_PROGRESS:'评分中',OVERDUE:'已逾期',COMPLETED:'已完成',CLOSED:'已锁定'}
const totals=computed(()=>({tasks:summaries.value.reduce((n,x)=>n+x.taskCount,0),employees:Math.max(0,...summaries.value.map(x=>x.employeeCount)),unassigned:summaries.value.reduce((n,x)=>n+x.unassignedCount,0),rules:summaries.value.reduce((n,x)=>n+x.ruleCount,0)}))
const filteredTasks=computed(()=>{const q=detailKeyword.value.trim().toLowerCase();return employeeTasks.value.filter(x=>(!detailClassId.value||x.class_id===detailClassId.value)&&(!detailClassPositionId.value||x.class_position_id===detailClassPositionId.value)&&(!q||[x.employee_name,x.employee_no,x.class_name,x.class_position_name,x.batch_name,x.business_unit_name,x.scope_name].some(v=>String(v||'').toLowerCase().includes(q))))})

async function loadOverview(){loading.value=true;try{summaries.value=(await api.get<any,Envelope<Summary[]>>('/evaluation/assignments/overview',{params:{month:month.value}})).data}finally{loading.value=false}}
async function loadMasters(){const [batchResult,unitOptions,classValues,classPositionValues]=await Promise.all([api.get<any,Envelope<any[]>>('/batches'),loadEnabledBusinessUnits(),loadDictionaryValues('CLASS'),loadDictionaryValues('CLASS_POSITION')]);batches.value=batchResult.data.filter(x=>x.enabled);businessUnits.value=unitOptions;classOptions.value=classValues;classPositionOptions.value=classPositionValues}
async function generate(){if(!generationOpen.value){generation.endsAt=month.value+'-'+String(new Date(Number(month.value.slice(0,4)),Number(month.value.slice(5,7)),0).getDate()).padStart(2,'0')+'T23:59:59';generationOpen.value=true;return}const window=windowPayload(generation);const count=(await api.post<any,Envelope<number>>('/evaluation/assignments/generate',{month:month.value,dueAt:window.endsAt,...window})).data;ElMessage.success(`已新增 ${count} 个员工评分任务`);generationOpen.value=false;await loadOverview()}
async function loadComponent(){drawerLoading.value=true;try{const code=activeComponent.value;const [ruleResult,reviewerResult,taskResult]=await Promise.all([
  api.get<any,Envelope<ScopeRule[]>>('/evaluation/assignments/scope-rules',{params:{month:month.value,component:code}}),
  api.get<any,Envelope<Reviewer[]>>('/evaluation/assignments/reviewers',{params:{component:code}}),
  api.get<any,Envelope<RatingTask[]>>('/evaluation/assignments',{params:{month:month.value,component:code}})
]);rules.value=ruleResult.data;reviewerOptions.value=reviewerResult.data;employeeTasks.value=taskResult.data}finally{drawerLoading.value=false}}
async function openComponent(row:Summary){activeComponent.value=row.component;resetForm();drawerOpen.value=true;await loadComponent()}
function resetForm(){editingId.value=null;form.targetType='ALL';form.targetId=null;form.reviewerIds=[];form.dueAt='';form.note=''}
function editRule(row:ScopeRule){editingId.value=row.id;form.targetType=row.target_type;form.targetId=row.target_type==='ALL'?null:row.target_id;form.reviewerIds=row.reviewers.map(x=>x.id);form.dueAt=row.due_at?String(row.due_at).replace(' ','T').slice(0,19):'';form.note=row.note||''}
async function saveRule(){if(form.targetType!=='ALL'&&!form.targetId)return ElMessage.warning('请选择具体批次或板块');if(!form.reviewerIds.length)return ElMessage.warning('请至少选择一名评分人');saving.value=true;try{await api.put('/evaluation/assignments/scope-rules',{month:month.value,component:activeComponent.value,targetType:form.targetType,targetId:form.targetType==='ALL'?null:form.targetId,reviewerIds:form.reviewerIds,dueAt:null,note:form.note||null});ElMessage.success(editingId.value?'范围配置已更新':'范围配置已添加');resetForm();await Promise.all([loadComponent(),loadOverview()])}finally{saving.value=false}}
async function removeRule(row:ScopeRule){await ElMessageBox.confirm(`删除“${targetLabels[row.target_type]} · ${row.targetName}”后，系统会重新计算本任务的评分人分配。`,'删除范围配置',{type:'warning'});await api.delete(`/evaluation/assignments/scope-rules/${row.id}`);ElMessage.success('范围配置已删除');if(editingId.value===row.id)resetForm();await Promise.all([loadComponent(),loadOverview()])}
function targetOptions(type:TargetType){return type==='BATCH'?batches.value:type==='BUSINESS_UNIT'?businessUnits.value:[]}
function targetLabel(type:unknown){return targetLabels[type as TargetType]||String(type||'-')}
function targetChanged(){form.targetId=null}
function reviewerNames(row:ScopeRule){return row.reviewers.map(x=>x.display_name).join('、')}
function taskReviewerNames(row:RatingTask){return row.reviewers?.length?row.reviewers.map(x=>x.reviewerName).join('、'):'未分配'}
function timeText(value?:string){return value?String(value).replace('T',' ').slice(0,16):'沿用任务截止时间'}

watch(month,loadOverview)
onMounted(async()=>{await Promise.all([loadOverview(),loadMasters()])})
</script>

<template>
  <div class="evaluation-module-page" v-loading="loading">
    <header class="evaluation-page-head">
      <div><h1>调整评分人</h1><p class="evaluation-muted">评分人由系统自动指派，这里只用于纠正例外分配。本页仅涉及月度导师 / 站点 / 培训人工评分项，季度评价按导师关系与站点负责人范围推导，不需要在这里分配。</p></div>
      <div class="evaluation-head-actions"><el-date-picker v-model="month" type="month" value-format="YYYY-MM" :clearable="false"/><el-button :icon="Refresh" @click="loadOverview">刷新</el-button><el-button type="primary" :icon="Plus" @click="generate">生成本月任务</el-button></div>
    </header>

    <el-alert v-if="totals.unassigned>0" type="error" :closable="false" show-icon style="margin-bottom:16px" :title="`有 ${totals.unassigned} 个评分任务还没有评分人`" description="这些任务下所有人提交评分都会被拒绝（403），评分人也看不到待办。请先在对应评分项里配置范围与评分人。"/>
    <el-alert v-else type="info" :closable="false" show-icon style="margin-bottom:16px" title="当前月份没有未分配任务" description="方案发布或每月初会自动生成任务并按导师、站点负责人、培训管理员预填评分人；只有自动推导不到评分人（如未配置导师）时才需要在此手工补配。"/>

    <section class="evaluation-summary-grid">
      <article class="evaluation-summary-card blue"><span class="summary-icon"><el-icon><Calendar/></el-icon></span><div><small>员工任务数</small><strong>{{totals.tasks}}</strong></div></article>
      <article class="evaluation-summary-card violet"><span class="summary-icon"><el-icon><UserFilled/></el-icon></span><div><small>覆盖员工</small><strong>{{totals.employees}}</strong></div></article>
      <article class="evaluation-summary-card amber"><span class="summary-icon"><el-icon><EditPen/></el-icon></span><div><small>未分配任务</small><strong>{{totals.unassigned}}</strong></div></article>
      <article class="evaluation-summary-card green"><span class="summary-icon"><el-icon><Setting/></el-icon></span><div><small>范围配置</small><strong>{{totals.rules}}</strong></div></article>
    </section>

    <section class="evaluation-workspace">
      <div class="evaluation-workspace-head"><div><h2>评价任务列表</h2></div></div>
      <div class="task-type-grid">
        <article v-for="row in summaries" :key="row.component" class="task-type-card" :class="componentMeta[row.component].color">
          <div class="task-type-head"><span><el-icon><UserFilled/></el-icon></span><div><h3>{{componentMeta[row.component].title}}</h3></div></div>
          <div class="task-type-metrics"><div><small>员工 / 任务</small><strong>{{row.employeeCount}} / {{row.taskCount}}</strong></div><div><small>范围配置</small><strong>{{row.ruleCount}}</strong></div><div><small>评分人数</small><strong>{{row.reviewerCount}}</strong></div><div><small>未分配</small><strong :class="{danger:row.unassignedCount}">{{row.unassignedCount}}</strong></div></div>
          <div class="coverage-line"><span>评分人覆盖</span><strong>{{row.coveredTaskCount}} / {{row.taskCount}}</strong><el-progress :percentage="row.taskCount?Math.round(row.coveredTaskCount*100/row.taskCount):0" :show-text="false"/></div>
          <el-button type="primary" plain :icon="Setting" @click="openComponent(row)">配置评分范围与评分人</el-button>
        </article>
      </div>
      <el-empty v-if="!summaries.length" description="暂无评价任务数据"/>
    </section>

    <el-drawer v-model="drawerOpen" size="min(920px,96vw)" :with-header="false" destroy-on-close>
      <div class="scope-drawer" v-loading="drawerLoading">
        <header class="scope-drawer-head"><div><span>评分任务配置</span><h2>{{componentMeta[activeComponent].title}}</h2><p>{{month}} · 范围越具体优先级越高；同一员工只采用优先级最高的配置。</p></div><el-button @click="drawerOpen=false">关闭</el-button></header>

        <el-alert title="推荐做法" description="人员基本一致时先设置“全员默认”；某个批次或板块需要不同评分人时，再增加对应范围作为覆盖规则。" type="info" :closable="false" show-icon/>

        <section class="scope-editor">
          <div class="section-heading"><div><h3>{{editingId?'编辑范围配置':'新增范围配置'}}</h3></div><el-button v-if="editingId" link @click="resetForm">取消编辑</el-button></div>
          <el-form label-position="top">
            <div class="scope-form-grid">
              <el-form-item label="适用范围"><el-select v-model="form.targetType" :disabled="editingId!==null" filterable style="width:100%" @change="targetChanged"><el-option label="全员默认" value="ALL"/><el-option label="指定批次" value="BATCH"/><el-option label="指定板块" value="BUSINESS_UNIT"/></el-select></el-form-item>
              <el-form-item v-if="form.targetType!=='ALL'" :label="form.targetType==='BATCH'?'选择批次':'选择板块'"><el-select v-model="form.targetId" :disabled="editingId!==null" filterable style="width:100%"><el-option v-for="item in targetOptions(form.targetType)" :key="item.id" :label="item.name" :value="item.id"/></el-select></el-form-item>
              <el-form-item :class="{'wide-field':form.targetType==='ALL'}" label="评分人"><el-select v-model="form.reviewerIds" multiple filterable collapse-tags collapse-tags-tooltip placeholder="可选择多名评分人" style="width:100%"><el-option v-for="item in reviewerOptions" :key="item.id" :label="`${item.display_name}（${item.username}）`" :value="item.id"/></el-select></el-form-item>
              <p class="evaluation-muted">办理时限在生成任务时设置；已生成任务可在任务详情中调整或开放个人补评分。</p>
              <el-form-item class="wide-field" label="任务说明"><el-input v-model="form.note" maxlength="500" show-word-limit placeholder="可填写本范围的评分重点或注意事项"/></el-form-item>
            </div>
            <el-button type="primary" :loading="saving" @click="saveRule">{{editingId?'保存修改':'添加范围配置'}}</el-button>
          </el-form>
        </section>

        <section class="scope-list">
          <div class="section-heading"><div><h3>当前范围配置</h3></div><strong>{{rules.length}} 条</strong></div>
          <el-table :data="rules" empty-text="尚未配置评分范围">
            <el-table-column label="人员范围" min-width="170"><template #default="s"><strong>{{targetLabel(s.row.target_type)}}</strong><small class="cell-subtitle">{{s.row.targetName}}</small></template></el-table-column>
            <el-table-column label="评分人" min-width="210"><template #default="s">{{reviewerNames(s.row)}}</template></el-table-column>
            <el-table-column label="覆盖" width="120"><template #default="s">{{s.row.matchedEmployeeCount}} 人 / {{s.row.matchedTaskCount}} 项</template></el-table-column>
            <el-table-column label="截止时间" width="150"><template #default="s">{{timeText(s.row.due_at)}}</template></el-table-column>
            <el-table-column label="操作" width="120" fixed="right"><template #default="s"><el-button link type="primary" @click="editRule(s.row)">编辑</el-button><el-button link type="danger" @click="removeRule(s.row)">删除</el-button></template></el-table-column>
          </el-table>
        </section>

        <el-collapse class="employee-task-detail">
          <el-collapse-item name="tasks"><template #title><strong>查看系统自动展开的员工任务（{{employeeTasks.length}}）</strong></template>
            <div style="display:flex;gap:10px;margin-bottom:12px"><el-input v-model="detailKeyword" clearable placeholder="搜索姓名、工号、班级、班级职务、批次或板块" style="max-width:360px"/><el-select v-model="detailClassId" clearable filterable placeholder="全部班级" style="width:180px"><el-option v-for="item in classOptions" :key="item.id" :label="item.label" :value="item.id"/></el-select><el-select v-model="detailClassPositionId" clearable filterable placeholder="全部班级职务" style="width:180px"><el-option v-for="item in classPositionOptions" :key="item.id" :label="item.label" :value="item.id"/></el-select></div>
            <el-table :data="filteredTasks" max-height="360" empty-text="尚未生成员工任务">
              <el-table-column label="员工" min-width="150"><template #default="s"><strong>{{s.row.employee_name}}</strong><small class="cell-subtitle">{{s.row.employee_no}}</small></template></el-table-column>
              <el-table-column prop="class_name" label="班级" min-width="100"/><el-table-column prop="class_position_name" label="班级职务" min-width="100"/><el-table-column prop="batch_name" label="批次" min-width="110"/><el-table-column prop="business_unit_name" label="板块" min-width="110"/>
              <el-table-column label="评分人" min-width="180"><template #default="s">{{taskReviewerNames(s.row)}}</template></el-table-column>
              <el-table-column label="进度" width="100"><template #default="s">{{s.row.submittedCount}} / {{s.row.reviewerCount}}</template></el-table-column>
              <el-table-column label="状态" width="90"><template #default="s">{{statusLabels[s.row.status]||s.row.status}}</template></el-table-column>
              <el-table-column label="操作" width="70"><template #default="s"><el-button link type="primary" @click="router.push(`/evaluation/assignments/${s.row.id}`)">查看</el-button></template></el-table-column>
            </el-table>
          </el-collapse-item>
        </el-collapse>
      </div>
    </el-drawer>
  </div>
  <el-dialog v-model="generationOpen" title="生成评分任务 · 设置时限" width="650px"><el-form label-position="top"><TimeWindowEditor :model-value="generation" @update:model-value="Object.assign(generation,$event)"/></el-form><template #footer><el-button type="primary" @click="generate">确认生成</el-button></template></el-dialog>
</template>

<style scoped>
.task-type-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}.task-type-card{padding:20px;border:1px solid #eaeaea;border-radius:14px;background:#fff}.task-type-card.blue{border-top:3px solid var(--app-primary)}.task-type-card.violet{border-top:3px solid var(--app-primary)}.task-type-card.green{border-top:3px solid #27a87d}.task-type-head{display:flex;gap:12px}.task-type-head>span{display:grid;flex:0 0 42px;height:42px;place-items:center;border-radius:11px;color:var(--app-primary);background:var(--app-primary-soft)}.task-type-head h3{margin:0;color:#333333}.task-type-head p{min-height:36px;margin:5px 0 0;color:#8f8f8f;font-size:14px}.task-type-metrics{display:grid;grid-template-columns:repeat(2,1fr);gap:8px;margin:18px 0}.task-type-metrics>div{padding:10px 12px;border-radius:9px;background:var(--app-primary-soft)}.task-type-metrics small,.task-type-metrics strong{display:block}.task-type-metrics small{color:#959595}.task-type-metrics strong{margin-top:4px;color:#414141}.task-type-metrics strong.danger{color:#e25555}.coverage-line{display:grid;grid-template-columns:1fr auto;gap:5px 12px;margin-bottom:16px;color:#8a8a8a;font-size:14px}.coverage-line strong{color:#585858}.coverage-line .el-progress{grid-column:1/-1}.task-type-card>.el-button{width:100%}.scope-drawer{padding:26px}.scope-drawer-head{display:flex;align-items:flex-start;justify-content:space-between;margin-bottom:18px}.scope-drawer-head span{color:var(--app-primary);font-size:14px;font-weight:700}.scope-drawer-head h2{margin:5px 0;color:#333333}.scope-drawer-head p{margin:0;color:#909090}.scope-editor,.scope-list,.employee-task-detail{margin-top:18px;padding:20px;border:1px solid #ebebeb;border-radius:12px}.section-heading{display:flex;align-items:flex-start;justify-content:space-between;margin-bottom:16px}.section-heading h3{margin:0;color:#383838}.section-heading p{margin:5px 0 0;color:#949494;font-size:14px}.scope-form-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:0 14px}.wide-field{grid-column:1/-1}.cell-subtitle{display:block;margin-top:4px;color:#959595;font-size:14px}.employee-task-detail :deep(.el-collapse-item__header){border:0}.employee-task-detail :deep(.el-collapse-item__wrap){border:0}@media(max-width:1050px){.task-type-grid{grid-template-columns:1fr}}@media(max-width:700px){.scope-form-grid{grid-template-columns:1fr}.wide-field{grid-column:auto}.scope-drawer{padding:18px}}
</style>
