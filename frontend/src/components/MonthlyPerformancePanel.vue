<script setup lang="ts">
import {computed,onMounted,ref,watch} from 'vue'
import {useRoute} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {useAuthStore} from '@/stores/auth'
import {scoreText} from '@/evaluation/model'
import {filterPerformanceMembers,performanceBase,performancePeriodText,performanceQuery,type PerformanceGroup,type PerformanceMember} from '@/evaluation/performance'

/**
 * 绩效等级只读查看：等级由结果中心发布成绩时自动在建组并结算，
 * 这里只负责回看历史版本、导出与（管理员）重开修订，不再提供建组、调比例、改名单与发布入口。
 */
const props=defineProps<{month?:string;quarter?:string;period?:'month'|'quarter'}>(),route=useRoute(),auth=useAuthStore()
const period=computed<'month'|'quarter'>(()=>props.period||'month')
const periodText=computed(()=>performancePeriodText(period.value))
const slotKey=computed(()=>period.value==='quarter'?props.quarter:props.month)
const base=computed(()=>performanceBase(period.value))
const periodParams=computed(()=>performanceQuery(period.value,props.month,props.quarter))
const batches=ref<Array<{id:number;name:string}>>([]),batchId=ref<number>(),versions=ref<PerformanceGroup[]>([]),selectedId=ref<number>(),saved=ref<PerformanceGroup>()
const busy=ref(false),loading=ref(false),error=ref(''),keyword=ref(''),grade=ref(''),page=ref(1),pageSize=20
const isAdmin=computed(()=>['ADMIN','SUPER_ADMIN'].includes(auth.user?.role||''))
const rows=computed<PerformanceMember[]>(()=>saved.value?.members||[])
const filtered=computed(()=>filterPerformanceMembers(rows.value,keyword.value,grade.value))
const paged=computed(()=>filtered.value.slice((page.value-1)*pageSize,page.value*pageSize))
const included=computed(()=>rows.value.filter(r=>r.participating).length)
const distribution=computed(()=>{
  const g=saved.value;if(!g)return undefined
  if(g.targets)return {targets:g.targets,actual:g.actual,tie_expanded:g.tie_expanded}
  if(typeof g.distribution_snapshot==='string'){try{return JSON.parse(g.distribution_snapshot)}catch{return undefined}}
  return g.distribution_snapshot
})
let loadGeneration=0
async function load(prefer?:number){
  const generation=++loadGeneration;loading.value=true;error.value='';versions.value=[];saved.value=undefined
  try{if(!batchId.value||!slotKey.value)return
    const list=(await api.get<any,Envelope<PerformanceGroup[]>>(base.value,{params:{batchId:batchId.value,...periodParams.value}})).data
    if(generation!==loadGeneration)return
    versions.value=list;const target=list.find(x=>x.id===prefer)||list[0];selectedId.value=target?.id
    if(target){const detail=(await api.get<any,Envelope<PerformanceGroup>>(`${base.value}/${target.id}`)).data;if(generation===loadGeneration){saved.value=detail;page.value=1}}
  }catch(e:any){if(generation===loadGeneration)error.value=e.response?.data?.message||'绩效结果加载失败'}finally{if(generation===loadGeneration)loading.value=false}
}
async function action(work:()=>Promise<void>){if(busy.value)return;busy.value=true;error.value='';try{await work()}catch(e:any){if(e==='cancel'||e==='close')return;error.value=e.response?.data?.message||'操作失败，请刷新后重试'}finally{busy.value=false}}
async function reopen(){await action(async()=>{if(!saved.value)return;const reason=(await ElMessageBox.prompt(`重开将保留原正式结果；修订后请在结果中心重新发布成绩，等级会一并重算。请填写原因。`,`重开${periodText.value}绩效`,{inputType:'textarea',inputValidator:v=>!!v?.trim()&&v.length<=1000||'请填写不超过1000字的原因'})).value;const result=(await api.post<any,Envelope<PerformanceGroup>>(`${base.value}/${saved.value.id}/reopen`,{reason})).data;await load(result.id);ElMessage.success('已创建修订版本，请在结果中心重新发布成绩与等级')})}
async function download(){await action(async()=>{if(!saved.value)return;const blob=await api.get<any,Blob>(`/evaluation/performance/${saved.value.id}/export`,{responseType:'blob'});const url=URL.createObjectURL(blob),a=document.createElement('a');a.href=url;a.download=`月度绩效-${saved.value.batch_name}-${props.month}-V${saved.value.version}.xlsx`;a.click();URL.revokeObjectURL(url)})}
watch([keyword,grade],()=>page.value=1)
watch([batchId,slotKey],()=>{void load()})
onMounted(async()=>{try{batches.value=(await api.get<any,Envelope<Array<{id:number;name:string}>>>('/batches')).data;const requested=Number(route.query.batchId);batchId.value=batches.value.some(b=>b.id===requested)?requested:batches.value[0]?.id}catch{error.value='培养批次加载失败，请刷新页面重试'}})
</script>

<template>
  <section class="performance-panel" v-loading="loading||busy">
    <div class="performance-toolbar">
      <el-select v-model="batchId" filterable placeholder="选择培养批次" aria-label="绩效培养批次"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select>
      <el-select v-if="versions.length" v-model="selectedId" filterable aria-label="绩效版本" @change="(id:number)=>load(id)"><el-option v-for="g in versions" :key="g.id" :value="g.id" :label="`V${g.version} · ${{DRAFT:'草稿',PUBLISHED:'已发布',SUPERSEDED:'历史版本'}[g.status]||g.status}`"/></el-select>
      <el-button :disabled="!batchId" @click="load(selectedId)">刷新</el-button>
      <el-button v-if="saved&&period==='month'" @click="download">导出本组结果</el-button>
      <el-button v-if="isAdmin&&saved?.status==='PUBLISHED'" @click="reopen">重开修订</el-button>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon/>
    <el-alert title="等级由结果中心发布成绩时自动结算，这里只读；要改等级请先在结果中心重开成绩后重新发布。比例在「配置 → 绩效等级比例」维护。" type="info" :closable="false" show-icon/>
    <section v-if="saved" class="performance-card">
      <h2>{{period==='quarter'?'当季':'当月'}}绩效结果 <small>{{slotKey}} · V{{saved.version}}</small></h2>
      <p>同培养批次按综合分排名；同分同档并进入较高档，实际比例可能偏离目标。A/B/C 比例：{{saved.ratio_a}}% / {{saved.ratio_b}}% / {{saved.ratio_c}}%，参评 {{included}} 人 / 不参评 {{rows.length-included}} 人。</p>
      <div v-if="distribution" class="distribution"><article v-for="(g,i) in ['A','B','C']" :key="g"><b>{{g}} 档</b><span>目标 {{distribution.targets[i]}} 人</span><strong>{{distribution.actual?`${distribution.actual[i]} 人`:'待评分完整'}}</strong><small>实际 {{distribution.actual&&included?((distribution.actual[i]/included)*100).toFixed(2)+'%':'—'}}</small></article></div>
      <el-alert v-if="distribution?.tie_expanded" title="分界出现同分，已统一进入较高档；实际人数和比例与目标存在偏差。" type="warning" :closable="false"/>
      <div class="performance-toolbar"><el-input v-model="keyword" clearable placeholder="搜索姓名、工号" aria-label="搜索绩效人员"/><el-select v-model="grade" filterable clearable placeholder="全部等级" aria-label="绩效等级筛选"><el-option v-for="g in ['A','B','C']" :key="g" :label="`${g}档`" :value="g"/><el-option label="不参评" value="EXCLUDED"/></el-select><span class="muted">筛选仅影响展示。</span></div>
      <el-table :data="paged" empty-text="暂无匹配人员" row-key="employee_id">
        <el-table-column prop="employee_no" label="工号" min-width="100"/><el-table-column prop="employee_name" label="姓名" min-width="100"/>
        <el-table-column label="综合分" width="100"><template #default="s">{{scoreText(s.row.final_score)}}</template></el-table-column>
        <el-table-column prop="rank_no" label="并列名次" width="95"/>
        <el-table-column label="绩效等级" width="110"><template #default="s"><el-tag v-if="s.row.grade" :type="s.row.grade==='A'?'success':s.row.grade==='C'?'warning':'info'">{{s.row.grade}}</el-tag><span v-else>{{s.row.participating?'无等级':'不参评'}}</span></template></el-table-column>
        <el-table-column v-if="saved.version>1" label="原分 / 原等级" min-width="120"><template #default="s">{{scoreText(s.row.old_score)}} / {{s.row.old_grade||'—'}}</template></el-table-column>
        <el-table-column label="参评状态" min-width="180"><template #default="s"><span v-if="!s.row.participating">{{s.row.exclusion_reason||'不参评'}}</span><span v-else>参评</span></template></el-table-column>
      </el-table>
      <el-pagination v-model:current-page="page" :page-size="pageSize" :total="filtered.length" layout="total, prev, pager, next"/>
    </section>
    <el-empty v-else-if="!loading" :description="`${slotKey||''} 还没有等级结算结果：结果中心发布本期成绩时会自动建组并结算 A/B/C。`"/>
  </section>
</template>

<style scoped>
.performance-panel{display:grid;gap:16px}.performance-toolbar,.section-head,.ratio-form{display:flex;align-items:center;gap:12px;flex-wrap:wrap}.performance-toolbar>.el-select,.performance-toolbar>.el-input{width:220px}.performance-card{padding:22px;background:var(--app-surface,#fff);border:1px solid var(--app-border,#e5e7eb);border-radius:12px;min-width:0}.performance-card h2{margin:0;font-size:18px}.performance-card h2 small{font-size:14px;font-weight:400;color:var(--app-text-secondary,#737373);margin-left:10px}.performance-card p,.muted{color:var(--app-text-secondary,#737373);font-size:14px;line-height:1.6}.invalid{color:var(--el-color-danger)}.section-head{justify-content:space-between;margin-bottom:16px}.performance-card>.performance-toolbar{margin:14px 0}.distribution{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:12px;margin:16px 0}.distribution article{display:grid;gap:8px;padding:18px;border:1px solid var(--app-border,#e5e7eb);border-radius:9px}.distribution article b{font-size:18px}.distribution article strong{font-size:24px}.distribution article span,.distribution article small{color:var(--app-text-secondary,#737373)}.performance-card>.el-alert{margin:12px 0}.performance-card>.el-pagination{margin-top:16px;justify-content:flex-end}@media(max-width:760px){.performance-card{padding:15px}.distribution{grid-template-columns:1fr}.performance-toolbar>.el-select,.performance-toolbar>.el-input{width:100%}}
</style>
