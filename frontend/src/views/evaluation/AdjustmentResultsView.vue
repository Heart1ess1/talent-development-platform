<script setup lang="ts">
import {computed,onMounted,reactive,ref} from 'vue'
import {ElMessage} from 'element-plus'
import {Calendar,Coin,Document,Refresh,Tickets} from '@element-plus/icons-vue'
import {api,type Envelope} from '@/api'
import EmptyState from '@/components/evaluation/EmptyState.vue'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import ErrorState from '@/components/evaluation/ErrorState.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatCard from '@/components/evaluation/StatCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import {adjustmentOuterStats, countText, groupAdjustmentClaims, peopleText} from '@/evaluation/adjustment'
import {scoreText} from '@/evaluation/model'
import {loadEnabledBusinessUnits} from '@/utils/masterData'
import '@/styles/evaluation-center.css'

const batches=ref<any[]>([]),businessUnits=ref<any[]>([])
const tasks=ref<any[]>([]),detail=ref<any>(null),claims=ref<any[]>([])
const loading=ref(false),detailLoading=ref(false),saving=ref(false),reviewOpen=ref(false)
const filters=reactive<any>({batchId:null,periodType:'',status:''})
const claimFilter=reactive<any>({status:'',keyword:''})
const reviewForm=reactive<any>({id:null,employeeName:'',categoryName:'',content:'',action:'APPROVE',awardedPoints:null,comment:''})
const scopeModeText:any={ALL:'全部员工',FILTER:'按条件筛选',MANUAL:'手动挑选','ALL+FILTER':'全部员工 + 条件筛选','ALL+MANUAL':'全部员工 + 手动挑选','FILTER+MANUAL':'条件筛选 + 手动挑选','ALL+FILTER+MANUAL':'全部员工 + 条件筛选 + 手动挑选',EMPTY:'未匹配到员工'}
const claimStatusText:any={SUBMITTED:'待评定',APPROVED:'已通过',REJECTED:'已驳回',WITHDRAWN:'已撤回',REVOKED:'已撤销'}
const approvedClaims=computed(()=>claims.value.filter(row=>row.status==='APPROVED'))
const awardedTotal=computed(()=>Number(approvedClaims.value.reduce((sum,row)=>sum+Number(row.awarded_points||0),0).toFixed(2)))
const pendingItems=computed(()=>claims.value.filter(row=>row.status==='SUBMITTED').length)
/** 员工行：内层项数口径（该员工申报几条、已评几条）。 */
const employeeGroups=computed(()=>groupAdjustmentClaims(claims.value))
const visibleGroups=computed(()=>employeeGroups.value
  .map(group=>({...group,claims:group.claims.filter((row:any)=>matchesClaimFilter(row))}))
  .filter(group=>group.claims.length>0)
)
/** 外层汇总：人数口径（有申报的员工数、仍有未评完申报的员工数）。 */
const totals=computed(()=>adjustmentOuterStats(tasks.value))

function matchesClaimFilter(row:any){
  return (!claimFilter.status||row.status===claimFilter.status)&&
    (!claimFilter.keyword||`${row.employee_name||''} ${row.employee_no||''}`.toLowerCase().includes(claimFilter.keyword.trim().toLowerCase()))
}

const loadError=ref('')
async function loadTasks(){
  loadError.value='';loading.value=true
  try{
    tasks.value=(await api.get<any,Envelope<any[]>>('/evaluation/adjustment-tasks',{params:{periodType:filters.periodType||undefined,status:filters.status||undefined,batchId:filters.batchId||undefined}})).data
    if(detail.value&&!tasks.value.some(row=>row.id===detail.value.id)){detail.value=null;claims.value=[]}
  }catch(error:any){loadError.value=error?.response?.data?.message||'加减分明细加载失败，请稍后重试'}
  finally{loading.value=false}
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
function openReview(row:any){
  const category=(detail.value?.categories||[]).find((x:any)=>x.id===row.category_id)
  Object.assign(reviewForm,{id:row.id,employeeName:row.employee_name,categoryName:row.category_name,content:row.content,action:'APPROVE',awardedPoints:category?.suggested_points??row.suggested_points??null,comment:''})
  reviewOpen.value=true
}
async function submitReview(){
  if(reviewForm.action==='APPROVE'&&reviewForm.awardedPoints==null)return ElMessage.warning('请填写通过分值')
  if(reviewForm.action==='REJECT'&&!reviewForm.comment.trim())return ElMessage.warning('驳回必须填写理由')
  saving.value=true
  try{
    await api.post(`/evaluation/adjustment-claims/${reviewForm.id}/review`,{action:reviewForm.action,awardedPoints:reviewForm.action==='APPROVE'?reviewForm.awardedPoints:null,comment:reviewForm.comment})
    ElMessage.success('评定已保存');reviewOpen.value=false
    await loadTasks();if(detail.value)await openTask(detail.value)
  }finally{saving.value=false}
}
onMounted(async()=>{
  const [batch,units]=await Promise.all([api.get<any,Envelope<any[]>>('/batches'),loadEnabledBusinessUnits()])
  batches.value=batch.data;businessUnits.value=units
  await loadTasks()
  if(tasks.value.length)await openTask(tasks.value[0])
})
</script>

<template>
<div class="ev-page" v-loading="loading">
  <PageHeader eyebrow="综合评价 · 结果" title="加减分明细" description="外层统计按人数：申报人数＝有申报的员工数，待评人数＝还有未评完申报的员工数（员工全部申报都评完才算已评）；展开某个员工后按项数：申报数＝该员工申报条数，已评数＝其中已评定条数。">
    <template #actions>
      <el-select v-model="filters.batchId" clearable filterable placeholder="全部批次" style="width:150px" @change="loadTasks"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select>
      <el-select v-model="filters.periodType" clearable filterable placeholder="全部周期" style="width:120px" @change="loadTasks"><el-option label="月度" value="MONTH"/><el-option label="季度" value="QUARTER"/></el-select>
      <el-select v-model="filters.status" clearable filterable placeholder="全部状态" style="width:120px" @change="loadTasks"><el-option label="草稿" value="DRAFT"/><el-option label="已发布" value="PUBLISHED"/><el-option label="已结束" value="CLOSED"/></el-select>
      <el-button :icon="Refresh" @click="loadTasks">刷新</el-button>
    </template>
  </PageHeader>

  <ErrorState v-if="loadError" :message="loadError" @retry="loadTasks"/>

  <div class="ev-stat-grid">
    <StatCard label="加减分任务" :value="totals.tasks" tone="primary" :icon="Tickets"/>
    <StatCard label="参与人数" :value="countText(totals.participants)" tone="info" :icon="Document"/>
    <StatCard label="申报人数" :value="countText(totals.claimants)" tone="success" :icon="Coin"/>
    <StatCard label="待评人数" :value="countText(totals.pendingEmployees)" tone="warning" :icon="Calendar"/>
  </div>

  <SectionCard title="按任务汇总" description="这三个数字都是人数：参与人数＝任务名单人数，申报人数＝有申报的员工数，待评人数＝仍有未评完申报的员工数。">
    <el-table :data="tasks" empty-text="当前筛选条件下没有加减分任务">
      <el-table-column label="任务" min-width="200"><template #default="s"><strong>{{s.row.title}}</strong><div class="evaluation-muted">{{s.row.note||'未填写说明'}}</div></template></el-table-column>
      <el-table-column label="类型" width="90"><template #default="s"><el-tag :type="s.row.adjust_type==='BONUS'?'success':'danger'" effect="plain">{{s.row.adjust_type==='BONUS'?'加分':'减分'}}</el-tag></template></el-table-column>
      <el-table-column label="周期" width="120"><template #default="s">{{s.row.period_type==='QUARTER'?'季度':'月度'}} {{s.row.period_key}}</template></el-table-column>
      <el-table-column prop="batch_name" label="批次" min-width="130"/>
      <el-table-column label="参与范围" width="130"><template #default="s">{{scopeModeText[s.row.scope_mode]||s.row.scope_mode||'手动挑选'}}</template></el-table-column>
      <el-table-column label="参与人数 / 申报人数 / 待评人数" width="210"><template #default="s">{{peopleText(s.row.participant_count)}} / {{peopleText(s.row.claim_employee_count)}} / {{peopleText(s.row.pending_employee_count)}}</template></el-table-column>
      <el-table-column label="状态" width="100"><template #default="s"><StatusTag :status="s.row.status"/></template></el-table-column>
      <el-table-column label="操作" width="110" fixed="right"><template #default="s"><el-button link type="primary" @click="openTask(s.row)">查看明细</el-button></template></el-table-column>
    </el-table>
  </SectionCard>

  <SectionCard v-if="detail" :title="`${detail.title} · 员工明细`" :description="`周期 ${detail.period_key}；参与 ${detail.participants?.length||0} 人；有申报的员工 ${employeeGroups.length} 人，其中待评 ${employeeGroups.filter(g=>!g.reviewed).length} 人；申报共 ${claims.length} 项，待评 ${pendingItems} 项，已计分 ${approvedClaims.length} 项合计 ${scoreText(awardedTotal)} 分。员工行内是项数，展开可逐条评定。`" v-loading="detailLoading">
    <template #actions>
      <el-select v-model="claimFilter.status" clearable filterable placeholder="全部申报状态" style="width:140px"><el-option v-for="(label,key) in claimStatusText" :key="key" :label="label" :value="key"/></el-select>
      <el-input v-model="claimFilter.keyword" clearable placeholder="姓名／工号" style="width:160px"/>
    </template>
    <el-table :data="visibleGroups" row-key="employeeId" empty-text="该任务下没有申报或登记记录">
      <el-table-column type="expand">
        <template #default="s">
          <div class="adjustment-claim-lines">
            <el-table :data="s.row.claims" size="small" empty-text="没有匹配的申报">
              <el-table-column label="类别" min-width="110"><template #default="c">{{c.row.category_name}}</template></el-table-column>
              <el-table-column label="内容" min-width="220" show-overflow-tooltip><template #default="c">{{c.row.content}}</template></el-table-column>
              <el-table-column label="来源" width="100"><template #default="c">{{c.row.source==='ADMIN'?'管理员登记':'员工申报'}}</template></el-table-column>
              <el-table-column label="状态" width="100"><template #default="c"><StatusTag :status="c.row.status" :label="claimStatusText[c.row.status]||c.row.status"/></template></el-table-column>
              <el-table-column label="计分" width="80"><template #default="c">{{c.row.awarded_points??'—'}}</template></el-table-column>
              <el-table-column label="操作" width="90"><template #default="c"><el-button v-if="c.row.status==='SUBMITTED'" link type="primary" @click="openReview(c.row)">评定</el-button></template></el-table-column>
            </el-table>
          </div>
        </template>
      </el-table-column>
      <el-table-column prop="employee_no" label="工号" width="140"/>
      <el-table-column prop="employeeName" label="姓名" width="100"/>
      <el-table-column label="申报数（项）" width="110"><template #default="s">{{s.row.claimCount}}</template></el-table-column>
      <el-table-column label="已评数（项）" width="110"><template #default="s">{{s.row.reviewedCount}}</template></el-table-column>
      <el-table-column label="员工状态" width="110"><template #default="s"><el-tag :type="s.row.reviewed?'success':'warning'" effect="plain">{{s.row.reviewed?'已评':'待评'}}</el-tag></template></el-table-column>
      <el-table-column label="已计分（分）" width="110"><template #default="s">{{scoreText(s.row.awardedPoints)}}</template></el-table-column>
      <el-table-column label="操作" width="110" fixed="right"><template #default="s"><el-button v-if="s.row.claims.some((c:any)=>c.status==='SUBMITTED')" link type="primary" @click="openReview(s.row.claims.find((c:any)=>c.status==='SUBMITTED'))">评定</el-button></template></el-table-column>
    </el-table>
  </SectionCard>

  <EmptyState v-if="!loading&&!detail" title="选择上面的任务查看员工明细" description="按员工聚合申报数、已评数与已计分，展开可逐条评定。"/>

  <el-dialog v-model="reviewOpen" title="评定申报" width="min(560px,96vw)">
    <el-form label-position="top">
      <el-form-item label="员工"><el-input :model-value="reviewForm.employeeName" disabled/></el-form-item>
      <el-form-item label="类别与内容"><el-input :model-value="`${reviewForm.categoryName}：${reviewForm.content}`" disabled/></el-form-item>
      <el-form-item label="评定结果"><el-radio-group v-model="reviewForm.action"><el-radio-button value="APPROVE">通过</el-radio-button><el-radio-button value="REJECT">驳回</el-radio-button></el-radio-group></el-form-item>
      <el-form-item v-if="reviewForm.action==='APPROVE'" label="通过分值"><el-input-number v-model="reviewForm.awardedPoints" :min="0.01" :max="100" :precision="2" style="width:100%"/></el-form-item>
      <el-form-item :label="reviewForm.action==='REJECT'?'驳回理由（必填）':'评定意见'"><el-input v-model="reviewForm.comment" type="textarea" :rows="3" maxlength="1000"/></el-form-item>
    </el-form>
    <template #footer><el-button @click="reviewOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="submitReview">保存评定</el-button></template>
  </el-dialog>
</div>
</template>

<style scoped>
.adjustment-claim-lines{padding:6px 12px 10px 40px;background:var(--app-page-bg)}
</style>
