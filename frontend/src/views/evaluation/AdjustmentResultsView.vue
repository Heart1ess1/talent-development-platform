<script setup lang="ts">
import {computed,onMounted,reactive,ref} from 'vue'
import {Calendar,Coin,Document,Refresh,Tickets} from '@element-plus/icons-vue'
import {api,type Envelope} from '@/api'
import {scoreText} from '@/evaluation/model'
import {loadEnabledBusinessUnits} from '@/utils/masterData'
import '@/styles/evaluation-center.css'

const batches=ref<any[]>([]),businessUnits=ref<any[]>([])
const tasks=ref<any[]>([]),detail=ref<any>(null),claims=ref<any[]>([])
const loading=ref(false),detailLoading=ref(false)
const filters=reactive<any>({batchId:null,periodType:'',status:''})
const claimFilter=reactive<any>({status:'',keyword:''})
const scopeModeText:any={ALL:'全部员工',FILTER:'按条件筛选',MANUAL:'手动挑选','ALL+FILTER':'全部员工 + 条件筛选','ALL+MANUAL':'全部员工 + 手动挑选','FILTER+MANUAL':'条件筛选 + 手动挑选','ALL+FILTER+MANUAL':'全部员工 + 条件筛选 + 手动挑选',EMPTY:'未匹配到员工'}
const claimStatusText:any={SUBMITTED:'待评定',APPROVED:'已通过',REJECTED:'已驳回',WITHDRAWN:'已撤回',REVOKED:'已撤销'}
const approvedClaims=computed(()=>claims.value.filter(row=>row.status==='APPROVED'))
const awardedTotal=computed(()=>Number(approvedClaims.value.reduce((sum,row)=>sum+Number(row.awarded_points||0),0).toFixed(2)))
const pendingCount=computed(()=>claims.value.filter(row=>row.status==='SUBMITTED').length)
const filteredClaims=computed(()=>claims.value.filter(row=>
  (!claimFilter.status||row.status===claimFilter.status)&&
  (!claimFilter.keyword||`${row.employee_name||''} ${row.employee_no||''}`.toLowerCase().includes(claimFilter.keyword.trim().toLowerCase()))
))
const totals=computed(()=>({
  tasks:tasks.value.length,
  participants:tasks.value.reduce((sum,row)=>sum+Number(row.participant_count||0),0),
  claims:tasks.value.reduce((sum,row)=>sum+Number(row.claim_count||0),0),
  pending:tasks.value.reduce((sum,row)=>sum+Number(row.pending_count||0),0)
}))

async function loadTasks(){
  loading.value=true
  try{
    tasks.value=(await api.get<any,Envelope<any[]>>('/evaluation/adjustment-tasks',{params:{periodType:filters.periodType||undefined,status:filters.status||undefined,batchId:filters.batchId||undefined}})).data
    if(detail.value&&!tasks.value.some(row=>row.id===detail.value.id)){detail.value=null;claims.value=[]}
  }finally{loading.value=false}
}
async function openTask(row:any){
  detailLoading.value=true
  claimFilter.status='';claimFilter.keyword=''
  try{
    const [taskDetail,claimRows]=await Promise.all([
      api.get<any,Envelope<any>>(`/evaluation/adjustment-tasks/${row.id}`),
      api.get<any,Envelope<any[]>>(`/evaluation/adjustment-tasks/${row.id}/claims`)
    ])
    detail.value=taskDetail.data;claims.value=claimRows.data
  }finally{detailLoading.value=false}
}
onMounted(async()=>{
  const [batch,units]=await Promise.all([api.get<any,Envelope<any[]>>('/batches'),loadEnabledBusinessUnits()])
  batches.value=batch.data;businessUnits.value=units
  await loadTasks()
  if(tasks.value.length)await openTask(tasks.value[0])
})
</script>

<template>
<div class="evaluation-module-page" v-loading="loading">
  <header class="evaluation-page-head">
    <div>
      <span class="eyebrow">综合评价 · 结果</span>
      <h1>加减分明细</h1>
      <p>按任务回看参与人数、申报条数与已计分分值，按员工查看每一条加减分的来由与评定意见。本页只读，评定与登记请在“执行 → 加减分任务”中完成。</p>
    </div>
    <div class="evaluation-head-actions">
      <el-select v-model="filters.batchId" clearable filterable placeholder="全部批次" style="width:150px" @change="loadTasks"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select>
      <el-select v-model="filters.periodType" clearable filterable placeholder="全部周期" style="width:120px" @change="loadTasks"><el-option label="月度" value="MONTH"/><el-option label="季度" value="QUARTER"/></el-select>
      <el-select v-model="filters.status" clearable filterable placeholder="全部状态" style="width:120px" @change="loadTasks"><el-option label="草稿" value="DRAFT"/><el-option label="已发布" value="PUBLISHED"/><el-option label="已结束" value="CLOSED"/></el-select>
      <el-button :icon="Refresh" @click="loadTasks">刷新</el-button>
    </div>
  </header>

  <section class="evaluation-summary-grid">
    <article class="evaluation-summary-card blue"><span class="summary-icon"><el-icon><Tickets/></el-icon></span><div><small>加减分任务</small><strong>{{totals.tasks}}</strong></div></article>
    <article class="evaluation-summary-card violet"><span class="summary-icon"><el-icon><Document/></el-icon></span><div><small>参与人次</small><strong>{{totals.participants}}</strong></div></article>
    <article class="evaluation-summary-card green"><span class="summary-icon"><el-icon><Coin/></el-icon></span><div><small>申报条数</small><strong>{{totals.claims}}</strong></div></article>
    <article class="evaluation-summary-card amber"><span class="summary-icon"><el-icon><Calendar/></el-icon></span><div><small>待评定</small><strong>{{totals.pending}}</strong></div></article>
  </section>

  <section class="evaluation-workspace">
    <div class="evaluation-workspace-head"><div><h2>按任务汇总</h2><p>参与 / 申报 / 待评三个数字来自任务发布时的固定名单。</p></div></div>
    <el-table :data="tasks" empty-text="当前筛选条件下没有加减分任务">
      <el-table-column label="任务" min-width="200"><template #default="s"><strong>{{s.row.title}}</strong><div class="evaluation-muted">{{s.row.note||'未填写说明'}}</div></template></el-table-column>
      <el-table-column label="类型" width="90"><template #default="s"><el-tag :type="s.row.adjust_type==='BONUS'?'success':'danger'" effect="plain">{{s.row.adjust_type==='BONUS'?'加分':'减分'}}</el-tag></template></el-table-column>
      <el-table-column label="周期" width="120"><template #default="s">{{s.row.period_type==='QUARTER'?'季度':'月度'}} {{s.row.period_key}}</template></el-table-column>
      <el-table-column prop="batch_name" label="批次" min-width="130"/>
      <el-table-column label="参与范围" width="130"><template #default="s">{{scopeModeText[s.row.scope_mode]||s.row.scope_mode||'手动挑选'}}</template></el-table-column>
      <el-table-column label="参与 / 申报 / 待评" width="150"><template #default="s">{{s.row.participant_count}} / {{s.row.claim_count}} / {{s.row.pending_count}}</template></el-table-column>
      <el-table-column label="状态" width="100"><template #default="s"><el-tag :type="s.row.status==='PUBLISHED'?'success':s.row.status==='CLOSED'?'info':'warning'" effect="plain">{{s.row.status==='PUBLISHED'?'已发布':s.row.status==='CLOSED'?'已结束':'草稿'}}</el-tag></template></el-table-column>
      <el-table-column label="操作" width="110" fixed="right"><template #default="s"><el-button link type="primary" @click="openTask(s.row)">查看明细</el-button></template></el-table-column>
    </el-table>
  </section>

  <section v-if="detail" class="evaluation-workspace" v-loading="detailLoading">
    <div class="evaluation-workspace-head">
      <div><h2>{{detail.title}} · 员工明细</h2><p>周期 {{detail.period_key}}；参与 {{detail.participants?.length||0}} 人；已计分 {{approvedClaims.length}} 条，合计 {{scoreText(awardedTotal)}} 分；待评定 {{pendingCount}} 条。</p></div>
      <div class="evaluation-head-actions">
        <el-select v-model="claimFilter.status" clearable filterable placeholder="全部状态" style="width:130px"><el-option v-for="(label,key) in claimStatusText" :key="key" :label="label" :value="key"/></el-select>
        <el-input v-model="claimFilter.keyword" clearable placeholder="姓名／工号" style="width:160px"/>
      </div>
    </div>
    <el-table :data="filteredClaims" empty-text="该任务下没有申报或登记记录">
      <el-table-column prop="employee_no" label="工号" width="150"/>
      <el-table-column prop="employee_name" label="姓名" width="100"/>
      <el-table-column prop="category_name" label="类别" min-width="130"/>
      <el-table-column prop="content" label="内容" min-width="260" show-overflow-tooltip/>
      <el-table-column label="来源" width="100"><template #default="s">{{s.row.source==='ADMIN'?'管理员登记':'员工申报'}}</template></el-table-column>
      <el-table-column label="状态" width="100"><template #default="s"><el-tag :type="s.row.status==='APPROVED'?'success':s.row.status==='SUBMITTED'?'warning':'info'" effect="plain">{{claimStatusText[s.row.status]||s.row.status}}</el-tag></template></el-table-column>
      <el-table-column label="计分" width="90"><template #default="s"><strong>{{s.row.awarded_points??'—'}}</strong></template></el-table-column>
      <el-table-column prop="review_comment" label="评定意见" min-width="180" show-overflow-tooltip/>
      <el-table-column label="更新时间" width="150"><template #default="s">{{String(s.row.updated_at||s.row.created_at||'').replace('T',' ').slice(0,16)||'—'}}</template></el-table-column>
    </el-table>
  </section>

  <section v-else class="evaluation-workspace">
    <div class="evaluation-empty">选择上方任意任务查看员工加减分明细。</div>
  </section>
</div>
</template>
