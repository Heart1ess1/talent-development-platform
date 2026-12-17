<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {Calendar,EditPen,Refresh,UserFilled,Warning} from '@element-plus/icons-vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import TimeWindowEditor from '@/components/TimeWindowEditor.vue'
import {windowPayload,localDateTime} from '@/utils/timeWindow'
import {api,type Envelope} from '@/api'
import {componentLabels,type ComponentCode} from '@/evaluation/model'
import {assignRequest,assignmentGenerateRequest,exceptionDescriptions,exceptionLabels,exceptionsRequest,reviewerNames,reviewerOptionsUrl,scopeText,type AssignmentPeriod} from '@/evaluation/assignments'
import {parseQuarterKey,quarterFromDate,quarterKey} from '@/evaluation/panel'
import '@/styles/evaluation-center.css'

interface Reviewer{id:number;username:string;display_name:string;role:string}
interface ExceptionSummary{period:string;periodKey:string;totalCount:number;exceptionCount:number;unassignedCount:number;conflictCount:number}
interface ExceptionItem{id:number;employee_id:number;employee_no:string;employee_name:string;batch_name?:string;business_unit_name?:string;component_type:ComponentCode;scope_id:number;scope_name?:string;due_at?:string;status:string;reviewers:Array<{reviewerId:number;reviewerName:string;username:string;role:string;eligible:boolean}>;exceptionType:string;exceptionReason?:string;period:string;periodKey:string}

const period=ref<AssignmentPeriod>('MONTH')
const month=ref(new Date().toISOString().slice(0,7))
const quarter=reactive(parseQuarterKey(quarterKey(quarterFromDate())))
const includeAll=ref(false),loading=ref(false),items=ref<ExceptionItem[]>([])
const summary=ref<ExceptionSummary>({period:'MONTH',periodKey:'',totalCount:0,exceptionCount:0,unassignedCount:0,conflictCount:0})
const fixOpen=ref(false),fixing=ref<ExceptionItem|null>(null),reviewerIds=ref<number[]>([]),mode=ref<'REPLACE'|'ADD'>('REPLACE'),saving=ref(false),reviewerOptions=ref<Reviewer[]>([])
const generationOpen=ref(false),generation=reactive<any>({scheduleMode:'IMMEDIATE',startsAt:'',endsAt:'',baseDate:localDateTime().slice(0,10),offsetDays:7})
const quarterText=computed(()=>quarterKey(quarter))
const periodText=computed(()=>period.value==='QUARTER'?'季度':'月度')
const keyText=computed(()=>period.value==='QUARTER'?quarterText.value:month.value)
const statusLabels:Record<string,string>={UPCOMING:'未开始',UNASSIGNED:'未分配',PENDING:'待评分',IN_PROGRESS:'评分中',OVERDUE:'已逾期',COMPLETED:'已完成',CLOSED:'已锁定'}

async function load(){
  loading.value=true
  try{
    const request=exceptionsRequest(period.value,month.value,quarterText.value,includeAll.value)
    const data=(await api.get<any,Envelope<any>>(request.url,{params:request.params})).data
    summary.value=data;items.value=data.items||[]
  }finally{loading.value=false}
}
function switchPeriod(value:string|number|boolean|undefined){
  period.value=value==='QUARTER'?'QUARTER':'MONTH'
  load()
}
async function generate(){
  if(period.value==='QUARTER'){
    const request=assignmentGenerateRequest('QUARTER',month.value,quarterText.value)
    await ElMessageBox.confirm(`按已发布季度方案补齐 ${quarterText.value} 的评分任务，并按导师、站点负责人、培训管理员自动指派评分人？`,'补齐评分任务',{type:'warning'})
    const count=(await api.post<any,Envelope<number>>(request.url,request.body)).data
    ElMessage.success(`已补齐 ${count} 个评分任务`)
    await load()
    return
  }
  if(!generationOpen.value){
    generation.endsAt=month.value+'-'+String(new Date(Number(month.value.slice(0,4)),Number(month.value.slice(5,7)),0).getDate()).padStart(2,'0')+'T23:59:59'
    generationOpen.value=true
    return
  }
  const window=windowPayload(generation)
  const count=(await api.post<any,Envelope<number>>('/evaluation/assignments/generate',{month:month.value,dueAt:window.endsAt,...window})).data
  ElMessage.success(`已补齐 ${count} 个评分任务`)
  generationOpen.value=false
  await load()
}
async function openFix(row:ExceptionItem){
  fixing.value=row
  reviewerIds.value=row.reviewers.filter(x=>x.eligible!==false).map(x=>x.reviewerId)
  mode.value=row.reviewers.length?'REPLACE':'ADD'
  const request=reviewerOptionsUrl(row.component_type)
  reviewerOptions.value=(await api.get<any,Envelope<Reviewer[]>>(request.url,{params:request.params})).data
  fixOpen.value=true
}
async function saveFix(){
  if(!fixing.value)return
  if(!reviewerIds.value.length)return ElMessage.warning('请至少选择一名评分人')
  saving.value=true
  try{
    const request=assignRequest(period.value,[fixing.value.id],reviewerIds.value,mode.value)
    await api.put(request.url,request.body)
    ElMessage.success('评分人已更新')
    fixOpen.value=false
    await load()
  }finally{saving.value=false}
}
function reviewerText(row:ExceptionItem){return reviewerNames(row)}
function dueText(value?:string){return value?String(value).replace('T',' ').slice(0,16):'—'}

watch([month,()=>quarter.year,()=>quarter.quarter],load)
onMounted(load)
</script>

<template>
  <div class="evaluation-module-page" v-loading="loading">
    <header class="evaluation-page-head">
      <div>
        <span class="eyebrow">综合评价 · 执行</span>
        <h1>评分人例外</h1>
        <p class="evaluation-muted">仅在系统匹配不到评分人时使用。默认只列出未分配或评分人失效的任务；自动指派成功的任务不展示，可打开“查看全部任务”核对。<br/>默认关系：站长 → 站长评价；技能导师 → 技能导师评价；技管老师 → 技管老师评价；区域经理（按在站站点范围）→ 区域经理评价。班主任评价指派规则待定，暂不生成评分任务；考试成绩、任务成果、答辩成绩按现有规则自动汇总。</p>
      </div>
      <div class="evaluation-head-actions">
        <el-radio-group :model-value="period" @change="switchPeriod">
          <el-radio-button value="MONTH">月度</el-radio-button>
          <el-radio-button value="QUARTER">季度</el-radio-button>
        </el-radio-group>
        <el-date-picker v-if="period==='MONTH'" v-model="month" type="month" value-format="YYYY-MM" :clearable="false"/>
        <template v-else>
          <el-input-number v-model="quarter.year" :min="2000" :max="2100" :controls="false" style="width:110px"/>
          <el-select v-model="quarter.quarter" filterable style="width:120px"><el-option v-for="n in 4" :key="n" :value="n" :label="`第${n}季度`"/></el-select>
        </template>
        <el-switch v-model="includeAll" active-text="查看全部任务" inactive-text="仅看例外" @change="load"/>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
        <el-button type="primary" @click="generate">补齐{{periodText}}任务</el-button>
      </div>
    </header>

    <el-alert v-if="summary.exceptionCount>0" type="error" :closable="false" show-icon style="margin-bottom:16px" :title="`有 ${summary.exceptionCount} 个评分任务需要人工处理`" :description="`未分配 ${summary.unassignedCount} 个；评分人失效 ${summary.conflictCount} 个。补人或换人后即可正常评分。`"/>
    <el-alert v-else type="success" :closable="false" show-icon style="margin-bottom:16px" title="自动指派已覆盖全部评分任务" description="当前周期没有未分配或失效的评分人，无需人工调整。"/>

    <section class="evaluation-summary-grid">
      <article class="evaluation-summary-card blue"><span class="summary-icon"><el-icon><Calendar/></el-icon></span><div><small>任务总数</small><strong>{{summary.totalCount}}</strong></div></article>
      <article class="evaluation-summary-card violet"><span class="summary-icon"><el-icon><UserFilled/></el-icon></span><div><small>当前展示</small><strong>{{items.length}}</strong></div></article>
      <article class="evaluation-summary-card amber"><span class="summary-icon"><el-icon><Warning/></el-icon></span><div><small>未分配</small><strong>{{summary.unassignedCount}}</strong></div></article>
      <article class="evaluation-summary-card green"><span class="summary-icon"><el-icon><EditPen/></el-icon></span><div><small>评分人失效</small><strong>{{summary.conflictCount}}</strong></div></article>
    </section>

    <section class="evaluation-workspace">
      <div class="evaluation-workspace-head"><div><h2>{{includeAll?'全部评分任务':'例外清单'}}</h2><p>{{keyText}} · 补人时选择该评分项对应的账号角色。</p></div></div>
      <el-table :data="items" empty-text="自动指派已覆盖全部评分任务，无需人工调整">
        <el-table-column label="员工" min-width="160"><template #default="s"><strong>{{s.row.employee_name}}</strong><small class="cell-subtitle">{{s.row.employee_no}} · {{s.row.batch_name||'未分配批次'}}</small></template></el-table-column>
        <el-table-column label="评分项" width="120"><template #default="s">{{componentLabels[s.row.component_type as ComponentCode]||s.row.component_type}}</template></el-table-column>
        <el-table-column label="范围" min-width="130"><template #default="s">{{scopeText(s.row)}}</template></el-table-column>
        <el-table-column label="评分人" min-width="220"><template #default="s"><span :class="{expired:s.row.exceptionType==='CONFLICT'}">{{reviewerText(s.row)}}</span></template></el-table-column>
        <el-table-column label="任务状态" width="100"><template #default="s">{{statusLabels[s.row.status]||s.row.status}}</template></el-table-column>
        <el-table-column label="截止时间" width="150"><template #default="s">{{dueText(s.row.due_at)}}</template></el-table-column>
        <el-table-column label="例外原因" min-width="180"><template #default="s"><el-tag v-if="s.row.exceptionType!=='ASSIGNED'" type="warning" effect="plain">{{exceptionLabels[s.row.exceptionType]}}</el-tag><el-tag v-else type="success" effect="plain">自动指派</el-tag><small class="cell-subtitle">{{exceptionDescriptions[s.row.exceptionType]}}</small></template></el-table-column>
        <el-table-column label="操作" width="120" fixed="right"><template #default="s"><el-button link type="primary" @click="openFix(s.row)">{{s.row.reviewers.length?'换人':'补人'}}</el-button></template></el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="fixOpen" title="指定评分人" width="min(560px,94vw)">
      <template v-if="fixing">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item label="员工">{{fixing.employee_name}}（{{fixing.employee_no}}）</el-descriptions-item>
          <el-descriptions-item label="评分项">{{componentLabels[fixing.component_type as ComponentCode]||fixing.component_type}}</el-descriptions-item>
          <el-descriptions-item label="范围">{{scopeText(fixing)}}</el-descriptions-item>
          <el-descriptions-item label="周期">{{fixing.periodKey}}</el-descriptions-item>
        </el-descriptions>
        <el-form label-position="top" style="margin-top:16px">
          <el-form-item label="评分人" required><el-select v-model="reviewerIds" multiple filterable collapse-tags collapse-tags-tooltip placeholder="选择该评分项对应的评分人" style="width:100%"><el-option v-for="item in reviewerOptions" :key="item.id" :label="`${item.display_name}（${item.username}）`" :value="item.id"/></el-select></el-form-item>
          <el-form-item label="分配方式"><el-radio-group v-model="mode"><el-radio-button value="REPLACE">替换现有评分人</el-radio-button><el-radio-button value="ADD">追加评分人</el-radio-button></el-radio-group></el-form-item>
        </el-form>
      </template>
      <template #footer><el-button @click="fixOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="saveFix">保存</el-button></template>
    </el-dialog>

    <el-dialog v-model="generationOpen" title="补齐评分任务 · 设置时限" width="650px"><el-form label-position="top"><TimeWindowEditor :model-value="generation" @update:model-value="Object.assign(generation,$event)"/></el-form><template #footer><el-button @click="generationOpen=false">取消</el-button><el-button type="primary" @click="generate">确认生成</el-button></template></el-dialog>
  </div>
</template>

<style scoped>
.cell-subtitle{display:block;margin-top:4px;color:#959595;font-size:13px}.expired{color:#d15c5c}
</style>
