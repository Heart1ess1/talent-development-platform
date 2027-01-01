<script setup lang="ts">
import {onMounted,ref,watch} from 'vue'
import {api,type Envelope} from '@/api'
import {usePortraitPage,dateTime} from './usePortraitPage'
import {componentLabels,scoreText,type ComponentCode} from '@/evaluation/model'
import {qualitativePortraitRequest,qualitativePortraitText,qualitativeDimensionText,qualitativeTagSummary,qualitativeBreakdownText} from '@/evaluation/qualitative'

const props=defineProps<{employeeId:number}>()
const dateRange=ref<string[]>([])
/** 综合评价默认看月度；季度视图复用同一接口与快照口径，只把 period/等级来源换成季度。 */
const period=ref<'MONTH'|'QUARTER'>('MONTH')
const q=usePortraitPage<any>(()=>props.employeeId,'evaluations',()=>({type:period.value,dateFrom:dateRange.value[0],dateTo:dateRange.value[1]}))
const qualitative=ref<any[]>([])
watch(dateRange,()=>q.load(1),{deep:true})
watch(period,()=>q.load(1))

/** 月度与季度快照字段名不同（effectiveScore / sourceScore、fullScore / maxScore），统一成一套展示口径。 */
function components(row:any){
  const raw=row.type==='QUARTER'?(row.quarterSnapshot||row.componentSnapshot):(row.componentSnapshot||row.quarterSnapshot)
  try{
    const parsed=typeof raw==='string'?JSON.parse(raw||'{}'):raw
    const list=parsed?.components
    if(!Array.isArray(list))return []
    return list.map((c:any)=>{const code=c.code||c.componentCode;return {code,label:componentLabels[code as ComponentCode]||code,score:c.effectiveScore??c.sourceScore??c.rawScore??c.score,full:c.fullScore??c.maxScore??100,weight:c.weight,contribution:c.weightedScore,qualitative:code==='QUALITATIVE'?c:null}})
  }catch{return []}
}
const statusText=(row:any)=>row.status==='SUPERSEDED'?'历史版本':row.status==='PUBLISHED'?'已发布':'未发布'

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
    <header>
      <el-radio-group v-model="period" aria-label="评价周期"><el-radio-button value="MONTH">月度</el-radio-button><el-radio-button value="QUARTER">季度</el-radio-button></el-radio-group>
      <div class="filters"><el-date-picker v-model="dateRange" type="daterange" value-format="YYYY-MM-DD" start-placeholder="生成日期起" end-placeholder="生成日期止" range-separator="至"/></div>
    </header>
    <el-alert v-if="q.error.value" type="error" :title="q.error.value" show-icon>
      <template #default><el-button link type="primary" @click="q.load(q.page.value)">重试</el-button></template>
    </el-alert>
    <el-table v-else :data="q.records.value" v-loading="q.loading.value" height="100%" stripe :empty-text="period==='QUARTER'?'暂无季度评价记录':'暂无评价记录'">
      <el-table-column type="expand"><template #default="s">
        <div class="evaluation-detail">
          <span v-for="item in components(s.row)" :key="item.code"><b>{{item.label}}</b> {{scoreText(item.score)}} / {{scoreText(item.full)}} · 权重 {{item.weight}}% · 贡献 {{scoreText(item.contribution)}}<template v-if="item.qualitative">（{{qualitativeBreakdownText(item.qualitative)}}）</template></span>
          <span v-if="s.row.type==='QUARTER'"><b>季度答辩 / 季度加扣分</b> {{scoreText(s.row.defenseScore)}} · +{{scoreText(s.row.bonus??0)}} / -{{scoreText(s.row.deduction??0)}}</span>
          <span v-else><b>答辩 / 加扣分</b> {{scoreText(s.row.defenseScore)}} · +{{scoreText(s.row.bonus??0)}} / -{{scoreText(s.row.deduction??0)}}</span>
          <span v-if="!components(s.row).length" class="muted">该周期没有分项快照</span>
        </div>
      </template></el-table-column>
      <el-table-column prop="period" label="周期" min-width="120"><template #default="s"><span>{{s.row.period}}</span><el-tag size="small" effect="plain" class="period-tag">{{s.row.type==='QUARTER'?'季度':'月度'}}</el-tag><el-tag v-if="s.row.sourceType==='HISTORICAL'" size="small" type="warning" effect="plain" class="history-tag">历史导入</el-tag></template></el-table-column>
      <el-table-column prop="version" label="版本" width="80"/>
      <el-table-column label="状态" width="110"><template #default="s"><el-tag :type="s.row.status==='SUPERSEDED'?'info':s.row.status==='PUBLISHED'?'success':'warning'">{{statusText(s.row)}}</el-tag></template></el-table-column>
      <el-table-column label="综合分" width="110"><template #default="s"><strong>{{scoreText(s.row.finalScore)}}</strong></template></el-table-column>
      <el-table-column label="绩效等级" min-width="130"><template #default="s"><el-tag v-if="s.row.performanceGrade">{{s.row.performanceGrade}}</el-tag><span v-else>{{s.row.status==='PUBLISHED'?'未划分':'待发布'}}</span><el-tag v-if="s.row.performancePending" type="warning" size="small">待修订</el-tag></template></el-table-column>
      <el-table-column prop="missingItems" label="缺项 / 豁免" min-width="180"><template #default="s">{{s.row.missingItems||'无'}}</template></el-table-column>
      <el-table-column label="生成 / 发布时间" min-width="190"><template #default="s">{{dateTime(s.row.generatedAt)}}<br>{{dateTime(s.row.publishedAt)}}</template></el-table-column>
    </el-table>
    <footer><el-pagination v-model:current-page="q.page.value" :page-size="q.size.value" :total="q.total.value" layout="total, prev, pager, next" @current-change="q.load"/></footer>
  </section>
</template>

<style scoped>.panel{height:100%;display:grid;grid-template-rows:auto auto auto minmax(0,1fr) auto;gap:10px}.panel header,.filters{display:flex;justify-content:space-between;align-items:center;gap:8px}.panel header span{font-size:14px;color:#868686}.panel footer{display:flex;justify-content:flex-end}.evaluation-detail{display:flex;flex-wrap:wrap;gap:12px 28px;margin:4px 44px;color:#535353}
.evaluation-detail b{color:#313131;margin-right:6px}
.period-tag{margin-left:6px}
.qualitative-block:empty{display:none}
.qualitative-title{display:flex;align-items:baseline;gap:12px;margin-bottom:8px}.qualitative-title h3{margin:0;font-size:15px;color:#313131}.qualitative-title span{color:#9a9a9a;font-size:13px}
.qualitative-card{padding:10px 12px;margin-bottom:8px;border:1px solid #ececec;border-radius:9px;background:#fbfbfb}
.qualitative-head{display:flex;flex-wrap:wrap;align-items:center;gap:8px}.qualitative-head strong{font-size:14px;color:#313131}
.qualitative-meta{color:#8b8b8b;font-size:13px}
.qualitative-dims{display:flex;flex-wrap:wrap;gap:6px 16px;margin-top:7px;color:#535353;font-size:13px}
.qualitative-tags{display:flex;flex-wrap:wrap;gap:6px;margin-top:8px}
@media(max-width:760px){.panel header,.filters{align-items:flex-start;flex-direction:column}}</style>
