<script setup lang="ts">
import {onMounted,ref,watch} from 'vue'
import {api,type Envelope} from '@/api'
import {usePortraitPage,dateTime,score} from './usePortraitPage'
import {qualitativePortraitRequest,qualitativePortraitText,qualitativeDimensionText,qualitativeTagSummary} from '@/evaluation/qualitative'

function showDefense(row:any){if(row.defenseScore!=null)return true;try{return JSON.parse(row.componentSnapshot||'{}').components?.some((c:any)=>c.code==='DEFENSE'&&c.enabled)}catch{return false}}
const props=defineProps<{employeeId:number}>()
const dateRange=ref<string[]>([])
const q=usePortraitPage<any>(()=>props.employeeId,'evaluations',()=>({type:'MONTH',dateFrom:dateRange.value[0],dateTo:dateRange.value[1]}))
const qualitative=ref<any[]>([])
watch(dateRange,()=>q.load(1),{deep:true})

/** 定性评价与标签：按周期倒序，同一标签合并展示并保留来源评分人（方案 §7）。 */
async function loadQualitative(){
  if(!props.employeeId){qualitative.value=[];return}
  try{
    const request=qualitativePortraitRequest(props.employeeId)
    qualitative.value=(await api.get<any,Envelope<any[]>>(request.url,{params:request.params})).data
  }catch{qualitative.value=[]}
}
onMounted(()=>{q.load();loadQualitative()})
</script>

<template>
  <section class="panel">
    <section class="qualitative-block">
      <template v-if="qualitative.length">
        <header class="qualitative-title"><h3>定性评价与标签</h3><span>标签只做画像展示，不计分、不影响综合分与绩效分档</span></header>
        <div v-for="item in qualitative" :key="`${item.period}-${item.periodKey}`" class="qualitative-card">
          <div class="qualitative-head">
            <strong>{{item.period==='QUARTER'?'季度':'月度'}} {{item.periodKey}}</strong>
            <el-tag size="small" :type="item.published?'success':'info'" effect="plain">{{item.published?'已发布':'未发布'}}</el-tag>
            <span class="qualitative-meta">{{qualitativePortraitText(item)}}</span>
          </div>
          <div class="qualitative-dims"><span v-for="text in qualitativeDimensionText(item.dimensions)" :key="text">{{text}}</span></div>
          <div class="qualitative-tags">
            <template v-if="(item.positiveTags||[]).length"><el-tag v-for="tag in qualitativeTagSummary(item.positiveTags)" :key="`p-${tag.tagItemId}`" type="success" effect="light" size="small">{{tag.text}}</el-tag></template>
            <template v-if="(item.negativeTags||[]).length"><el-tag v-for="tag in qualitativeTagSummary(item.negativeTags)" :key="`n-${tag.tagItemId}`" type="warning" effect="light" size="small">{{tag.text}}</el-tag></template>
            <span v-if="!(item.positiveTags||[]).length&&!(item.negativeTags||[]).length" class="qualitative-meta">本周期暂无画像标签</span>
          </div>
        </div>
      </template>
    </section>
    <header><div class="filters"><el-date-picker v-model="dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="生成日期起" end-placeholder="生成日期止" range-separator="至"/></div></header>
    <el-alert v-if="q.error.value" type="error" :title="q.error.value" show-icon>
      <template #default><el-button link type="primary" @click="q.load(q.page.value)">重试</el-button></template>
    </el-alert>
    <el-table v-else :data="q.records.value" v-loading="q.loading.value" height="100%" stripe empty-text="暂无评价记录">
      <el-table-column type="expand"><template #default="s"><div class="evaluation-detail"><span>考试：{{score(s.row.examScore)}}</span><span>任务：{{score(s.row.taskScore)}}</span><span>导师：{{score(s.row.mentorScore)}}</span><span>服务站：{{score(s.row.stationScore)}}</span><span>培训：{{score(s.row.trainingScore)}}</span><span v-if="showDefense(s.row)">答辩：{{score(s.row.defenseScore)}}</span><span>加分：{{score(s.row.bonus??0)}}</span><span>扣分：{{score(s.row.deduction??0)}}</span></div></template></el-table-column>
      <el-table-column prop="period" label="周期" min-width="120"><template #default="s"><span>{{s.row.period}}</span><el-tag v-if="s.row.sourceType==='HISTORICAL'" size="small" type="warning" effect="plain" class="history-tag">历史导入</el-tag></template></el-table-column>
      <el-table-column prop="version" label="版本" width="80"/>
      <el-table-column label="状态" width="110"><template #default="s"><el-tag :type="s.row.status==='SUPERSEDED'?'info':s.row.provisional?'warning':'success'">{{s.row.status==='SUPERSEDED'?'历史版本':s.row.provisional?'暂定':'已发布'}}</el-tag></template></el-table-column>
      <el-table-column label="最终得分" width="110"><template #default="s"><strong>{{score(s.row.finalScore)}}</strong></template></el-table-column>
      <el-table-column label="绩效等级" min-width="120"><template #default="s"><el-tag v-if="s.row.performanceGrade">{{s.row.performanceGrade}}</el-tag><span v-else>未划分</span><el-tag v-if="s.row.performancePending" type="warning" size="small">待修订</el-tag></template></el-table-column>
      <el-table-column prop="missingItems" label="缺项" min-width="180"><template #default="s">{{s.row.missingItems||'-'}}</template></el-table-column>
      <el-table-column label="生成 / 发布时间" min-width="190"><template #default="s">{{dateTime(s.row.generatedAt)}}<br>{{dateTime(s.row.publishedAt)}}</template></el-table-column>
    </el-table>
    <footer><el-pagination v-model:current-page="q.page.value" :page-size="q.size.value" :total="q.total.value" layout="total, prev, pager, next" @current-change="q.load"/></footer>
  </section>
</template>

<style scoped>.panel{height:100%;display:grid;grid-template-rows:auto auto minmax(0,1fr) auto;gap:10px}.panel header,.filters{display:flex;justify-content:space-between;align-items:center;gap:8px}.panel header span{font-size:14px;color:#868686}.panel footer{display:flex;justify-content:flex-end}.evaluation-detail{display:flex;flex-wrap:wrap;gap:12px 28px;margin:4px 44px;color:#535353}
.qualitative-block:empty{display:none}
.qualitative-title{display:flex;align-items:baseline;gap:12px;margin-bottom:8px}.qualitative-title h3{margin:0;font-size:15px;color:#313131}.qualitative-title span{color:#9a9a9a;font-size:13px}
.qualitative-card{padding:10px 12px;margin-bottom:8px;border:1px solid #ececec;border-radius:9px;background:#fbfbfb}
.qualitative-head{display:flex;flex-wrap:wrap;align-items:center;gap:8px}.qualitative-head strong{font-size:14px;color:#313131}
.qualitative-meta{color:#8b8b8b;font-size:13px}
.qualitative-dims{display:flex;flex-wrap:wrap;gap:6px 16px;margin-top:7px;color:#535353;font-size:13px}
.qualitative-tags{display:flex;flex-wrap:wrap;gap:6px;margin-top:8px}
@media(max-width:760px){.panel header,.filters{align-items:flex-start;flex-direction:column}}</style>
