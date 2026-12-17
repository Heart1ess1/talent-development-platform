<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {Calendar,Document,Histogram,Lock,RefreshLeft} from '@element-plus/icons-vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {useAuthStore} from '@/stores/auth'
import {componentLabels,scoreText,type ComponentCode} from '@/evaluation/model'
import {performanceGradeText} from '@/evaluation/performance'
import {loadDictionaryValues,type DictionaryOption} from '@/utils/masterData'
import {resultsTab} from '@/evaluation/navigation'
import HistoryImportWorkbench from '@/components/HistoryImportWorkbench.vue'
import {clearRoleTodos} from '@/utils/roleTodo'
import '@/styles/evaluation-center.css'

const auth=useAuthStore(),route=useRoute(),router=useRouter()
const tab=ref<'list'|'import'>(resultsTab(route.query)),periodFilter=ref<'ALL'|'MONTH'|'QUARTER'>('ALL')
function switchTab(value:string|number|boolean|undefined){router.replace({query:{...route.query,tab:value==='import'?'import':'list'}})}
const canManage=computed(()=>auth.can('evaluation:manage')),isAdmin=computed(()=>['ADMIN','SUPER_ADMIN'].includes(auth.user?.role||'')),isEmployee=computed(()=>auth.user?.role==='EMPLOYEE')
const employees=ref<any[]>([]),selected=ref<number>(),summaries=ref<any[]>([]),loading=ref(false)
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
async function load(){if(!selected.value)return;loading.value=true;try{summaries.value=(await api.get<any,Envelope<any[]>>('/evaluation/summaries',{params:{employeeId:selected.value}})).data}finally{loading.value=false}}
function openPerformance(row:any){router.push({path:'/evaluation/run/scoring',query:{period:'month',tab:'performance',month:row.period_key,batchId:String(row.performance_batch_id||''),employeeId:String(selected.value)}})}
async function publish(row:any){let waiverReason:string|undefined,overrideScore:number|undefined;if(row.revision_group_id){router.push('/evaluation/results/revisions');return}if(row.missing_items){if(!isAdmin.value)return ElMessage.warning('存在缺失项，仅管理员可以核定发布');waiverReason=(await ElMessageBox.prompt('说明为何允许缺项发布','缺项豁免原因')).value;overrideScore=Number((await ElMessageBox.prompt('请输入最终核定综合分（0-100）','人工核定总分',{inputPattern:/^(100(?:\.0{1,2})?|\d{1,2}(?:\.\d{1,2})?)$/,inputErrorMessage:'请输入0至100'})).value)}await api.post(`/evaluation/summaries/${row.id}/publish`,{waiverReason,overrideScore});ElMessage.success('评价结果已发布并锁定');clearRoleTodos(auth.user?.id);await load()}
async function reopen(row:any){const quarter=row.summary_type==='QUARTER';const reason=(await ElMessageBox.prompt('请说明重开原因；系统将保留旧版本','重开'+(quarter?'季度':'月度')+'结果')).value;await api.post(`/evaluation/summaries/${row.id}/reopen`,{reason});ElMessage.success('已创建新的'+(quarter?'季度':'月度')+'草稿版本');await load()}
async function generateQuarter(){await ElMessageBox.confirm(`将按已发布的季度方案为 ${quarterPanel.year}-Q${quarterPanel.quarter} 生成季度评价草稿（不影响已发布季度），确认生成？`,'生成季度评价',{type:'warning'});const count=(await api.post<any,Envelope<number>>('/evaluation/summaries/generate-quarter',null,{params:{year:quarterPanel.year,quarter:quarterPanel.quarter}})).data;ElMessage.success(`已生成 ${count} 份季度草稿`);await load()}
watch(selected,load);watch(()=>route.query.tab,()=>{tab.value=resultsTab(route.query)});watch([classId,classPositionId],()=>{if(!filteredEmployees.value.some(employee=>employee.id===selected.value))selected.value=filteredEmployees.value[0]?.id});onMounted(async()=>{if(!isEmployee.value)[classOptions.value,classPositionOptions.value]=await Promise.all([loadDictionaryValues('CLASS'),loadDictionaryValues('CLASS_POSITION')]);await loadEmployees();await load()})
</script>

<template>
  <div class="evaluation-module-page" v-loading="loading">
    <header class="evaluation-page-head">
      <div><span class="eyebrow">综合评价 · 结果</span><h1>{{isEmployee?'我的评价':'结果中心'}}</h1><p v-if="!isEmployee" class="evaluation-muted">回看、导出与发布本期结果；重开属于危险动作，需要填写原因并保留旧版本。</p></div>
      <div class="evaluation-head-actions"><el-radio-group v-model="periodFilter"><el-radio-button value="ALL">全部</el-radio-button><el-radio-button value="MONTH">月度</el-radio-button><el-radio-button value="QUARTER">季度</el-radio-button></el-radio-group><el-select v-if="!isEmployee" v-model="classId" clearable filterable placeholder="全部班级" style="width:160px"><el-option v-for="item in classOptions" :key="item.id" :label="item.label" :value="item.id"/></el-select><el-select v-if="!isEmployee" v-model="classPositionId" clearable filterable placeholder="全部班级职务" style="width:160px"><el-option v-for="item in classPositionOptions" :key="item.id" :label="item.label" :value="item.id"/></el-select><el-select v-if="!isEmployee" v-model="selected" filterable placeholder="选择员工" style="width:240px"><el-option v-for="employee in filteredEmployees" :key="employee.id" :value="employee.id" :label="`${employee.name}（${employee.employee_no}）`"/></el-select><el-button v-if="canManage" @click="quarterPanel.open=true">生成季度评价</el-button></div>
    </header>

    <el-tabs v-if="!isEmployee&&auth.can('history:import')" v-model="tab" @tab-change="switchTab"><el-tab-pane label="评价结果" name="list"/><el-tab-pane label="历史评价导入" name="import"/></el-tabs>

    <HistoryImportWorkbench v-if="!isEmployee&&auth.can('history:import')&&tab==='import'" type="EVALUATION" embedded/>
    <template v-else>

    <section class="evaluation-summary-grid">
      <article class="evaluation-summary-card blue"><span class="summary-icon"><el-icon><Histogram/></el-icon></span><div><small>最新月度综合分</small><strong>{{scoreText(latestPublished?.final_score)}}</strong></div></article>
      <article class="evaluation-summary-card violet"><span class="summary-icon"><el-icon><Histogram/></el-icon></span><div><small>最新季度综合分</small><strong>{{scoreText(latestQuarter?.final_score)}}</strong></div></article>
      <article class="evaluation-summary-card green"><span class="summary-icon"><el-icon><Lock/></el-icon></span><div><small>已发布结果</small><strong>{{metrics.published}}</strong></div></article>
      <article class="evaluation-summary-card violet"><span class="summary-icon"><el-icon><Document/></el-icon></span><div><small>汇总草稿</small><strong>{{metrics.drafts}}</strong></div></article>
      <article class="evaluation-summary-card amber"><span class="summary-icon"><el-icon><RefreshLeft/></el-icon></span><div><small>存在缺失项</small><strong>{{metrics.missing}}</strong></div></article>
    </section>

    <section v-if="periodFilter!=='QUARTER'" class="evaluation-workspace">
      <div class="evaluation-workspace-head"><div><h2>月度评价</h2></div></div>
      <el-table :data="monthRows" empty-text="暂无月度评价结果">
        <el-table-column type="expand"><template #default="s"><div v-if="snapshot(s.row)" class="evaluation-snapshot"><div v-for="item in snapshot(s.row)" :key="item.code"><b>{{componentLabels[item.code as ComponentCode]||item.code}}</b><span>得分 {{scoreText(item.effectiveScore)}} / {{scoreText(item.fullScore||100)}}</span><span>权重 {{item.weight}}%</span><span>贡献 {{scoreText(item.weightedScore)}}</span></div></div><div v-else class="evaluation-empty">历史记录没有分项快照</div></template></el-table-column>
        <el-table-column prop="period_key" label="月份" width="135"><template #default="s"><span>{{s.row.period_key}}</span><el-tag v-if="s.row.source_type==='HISTORICAL'" size="small" type="warning" effect="plain" class="history-tag">历史导入</el-tag></template></el-table-column><el-table-column prop="version" label="版本" width="75"><template #default="s">V{{s.row.version}}</template></el-table-column><el-table-column label="综合分" width="100"><template #default="s"><strong>{{scoreText(s.row.final_score)}}</strong></template></el-table-column><el-table-column label="绩效等级" width="120"><template #default="s"><el-tag v-if="s.row.performance_grade" effect="plain">{{performanceGradeText(s.row)}}</el-tag><span v-else>未划分</span><el-tag v-if="s.row.performance_pending" size="small" type="warning">绩效待修订</el-tag></template></el-table-column><el-table-column label="状态" width="100"><template #default="s"><el-tag :type="s.row.status==='PUBLISHED'?'success':'warning'" effect="plain">{{s.row.status==='PUBLISHED'?'已发布':s.row.status==='SUPERSEDED'?'历史版本':'草稿'}}</el-tag><el-tag v-if="s.row.pending_revision" size="small" type="warning">待修订</el-tag></template></el-table-column><el-table-column prop="missing_items" label="缺失项"><template #default="s"><span v-if="s.row.missing_items" class="evaluation-warning">{{String(s.row.missing_items).split(',').map((x:string)=>componentLabels[x as ComponentCode]||x).join('、')}}</span><span v-else class="evaluation-good">无</span></template></el-table-column><el-table-column v-if="canManage" label="操作" width="130"><template #default="s"><el-button v-if="s.row.performance_managed" link type="primary" @click="openPerformance(s.row)">绩效划分</el-button><el-button v-else-if="s.row.status==='DRAFT'" link type="primary" @click="publish(s.row)">发布</el-button><el-button v-if="isAdmin&&!s.row.performance_managed&&s.row.status==='PUBLISHED'&&s.row.source_type!=='HISTORICAL'" link @click="reopen(s.row)">重开</el-button></template></el-table-column>
      </el-table>
    </section>

    <section v-if="periodFilter!=='MONTH'" class="evaluation-workspace">
      <div class="evaluation-workspace-head"><div><h2>季度评价</h2><p class="evaluation-muted">季度评价按季度方案独立计分：季度评分项 + 季度答辩 + 季度加减分，不读取也不合成三个月度结果。</p></div><el-button v-if="canManage" @click="router.push({path:'/evaluation/run/scoring',query:{period:'quarter'}})">季度评分</el-button></div>
      <el-table :data="quarterRows" empty-text="暂无季度评价结果">
        <el-table-column type="expand"><template #default="s"><div class="evaluation-snapshot"><div v-for="item in snapshot(s.row)" :key="item.code"><b>{{componentLabels[item.code as ComponentCode]||item.code}}</b><span>得分 {{scoreText(item.sourceScore)}} / {{scoreText(item.fullScore||100)}}</span><span>权重 {{item.weight}}%</span><span>贡献 {{scoreText(item.weightedScore)}}</span></div><div v-if="s.row.quarter_snapshot"><b>季度加分 / 扣分</b><span>+{{scoreText(s.row.quarter_snapshot.bonus)}} / -{{scoreText(s.row.quarter_snapshot.deduction)}}</span><span v-for="a in (s.row.quarter_snapshot.adjustments||[])" :key="a.id">{{a.adjustment_type==='BONUS'?'加分':'扣分'}} {{scoreText(a.points)}} · {{a.reason}}</span></div><div v-if="!snapshot(s.row)" class="evaluation-empty">该季度没有分项快照</div></div></template></el-table-column>
        <el-table-column prop="period_key" label="季度" width="110"/>
        <el-table-column prop="version" label="版本" width="75"><template #default="s">V{{s.row.version}}</template></el-table-column>
        <el-table-column label="季度综合分" width="110"><template #default="s"><strong>{{scoreText(s.row.final_score)}}</strong></template></el-table-column>
        <el-table-column label="加 / 扣分" width="130"><template #default="s">+{{scoreText(s.row.bonus)}} / -{{scoreText(s.row.deduction)}}</template></el-table-column>
        <el-table-column label="状态" width="105"><template #default="s"><el-tag :type="s.row.status==='PUBLISHED'?'success':'warning'" effect="plain">{{s.row.status==='PUBLISHED'?'已发布':s.row.status==='SUPERSEDED'?'历史版本':'草稿'}}</el-tag><el-tag v-if="s.row.pending_revision" size="small" type="warning">待修订</el-tag></template></el-table-column>
        <el-table-column prop="missing_items" label="缺失项"><template #default="s"><span v-if="s.row.missing_items" class="evaluation-warning">{{String(s.row.missing_items).split(',').map((x:string)=>componentLabels[x as ComponentCode]||x).join('、')}}</span><span v-else class="evaluation-good">无</span></template></el-table-column>
        <el-table-column v-if="canManage" label="操作" width="130"><template #default="s"><el-button v-if="s.row.status==='DRAFT'" link type="primary" @click="publish(s.row)">发布</el-button><el-button v-if="isAdmin&&s.row.status==='PUBLISHED'&&s.row.source_type!=='HISTORICAL'" link @click="reopen(s.row)">重开</el-button></template></el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="quarterPanel.open" title="生成季度评价" width="min(480px,94vw)">
      <el-alert title="只对已有已发布季度方案的批次生成；已发布季度不会被覆盖，需要变更请先重开。" type="info" :closable="false" show-icon/>
      <el-form label-position="top" style="margin-top:16px"><div style="display:flex;gap:10px;align-items:center"><el-input-number v-model="quarterPanel.year" :min="2000" :max="2100" :controls="false" style="width:130px"/><el-select v-model="quarterPanel.quarter" filterable style="width:140px"><el-option v-for="n in 4" :key="n" :value="n" :label="`第${n}季度`"/></el-select><span class="evaluation-muted">即 {{quarterPanel.year}}-Q{{quarterPanel.quarter}}</span></div></el-form>
      <template #footer><el-button @click="quarterPanel.open=false">取消</el-button><el-button type="primary" @click="quarterPanel.open=false;generateQuarter()">生成草稿</el-button></template>
    </el-dialog>
    </template>

  </div>
</template>
