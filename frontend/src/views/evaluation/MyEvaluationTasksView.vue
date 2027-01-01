<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {useRouter} from 'vue-router'
import {Calendar,Check,Clock,EditPen,Refresh} from '@element-plus/icons-vue'
import {ElMessage} from 'element-plus'
import {api,type Envelope} from '@/api'
import {componentLabels,scoreText,type ComponentCode} from '@/evaluation/model'
import {qualitativeDimensionDefinitions,qualitativeScoreBody,qualitativeTagBody,qualitativeTagLimit,qualitativeTagsOfKind,qualitativeTaskRequest,qualitativeTotal} from '@/evaluation/qualitative'
import {useAuthStore} from '@/stores/auth'
import EmptyState from '@/components/evaluation/EmptyState.vue'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import ErrorState from '@/components/evaluation/ErrorState.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatCard from '@/components/evaluation/StatCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import '@/styles/evaluation-center.css'

function currentQuarter(){const now=new Date();return `${now.getFullYear()}-Q${Math.floor(now.getMonth()/3)+1}`}

const router=useRouter(),auth=useAuthStore(),loading=ref(false),rows=ref<any[]>([]),period=ref<'MONTH'|'QUARTER'>('MONTH'),month=ref(new Date().toISOString().slice(0,7)),quarter=ref(currentQuarter()),status=ref(''),component=ref('')
const statusLabels:Record<string,string>={UPCOMING:'未开始',PENDING:'待评分',IN_PROGRESS:'评分中',OVERDUE:'已逾期',COMPLETED:'已完成',CLOSED:'已锁定'}
const metrics=computed(()=>({pending:rows.value.filter(x=>['PENDING','IN_PROGRESS'].includes(x.status)).length,overdue:rows.value.filter(x=>x.status==='OVERDUE').length,completed:rows.value.filter(x=>['COMPLETED','CLOSED'].includes(x.status)).length}))
const quarterOptions=computed(()=>{const now=new Date(),options:string[]=[];for(let index=0;index<8;index++){const date=new Date(now.getFullYear(),now.getMonth()-index*3,1);options.push(`${date.getFullYear()}-Q${Math.floor(date.getMonth()/3)+1}`)}return options})
const loadError=ref('')

async function load(){
  loadError.value='';loading.value=true
  try{rows.value=(await api.get<any,Envelope<any[]>>('/evaluation/assignments/mine',{params:{period:period.value,month:period.value==='MONTH'?month.value:undefined,quarter:period.value==='QUARTER'?quarter.value:undefined,status:status.value||undefined,component:component.value||undefined}})).data}
  catch(error:any){loadError.value=error?.response?.data?.message||'我的评分任务加载失败，请稍后重试'}
  finally{loading.value=false}
}

const qualitative=reactive({open:false,loading:false,submitting:false,row:null as any,view:null as any,scores:{} as Record<string,number|null>,comment:'',positive:[] as number[],negative:[] as number[]})
const qualitativeTotalScore=computed(()=>qualitative.view?qualitativeTotal((qualitative.view.dimensions||[]).map((x:any)=>({score:qualitative.scores[x.dimensionCode],weight:x.weight}))):null)
const qualitativeReady=computed(()=>qualitativeTotalScore.value!==null)
const canSubmitQualitative=computed(()=>Boolean(qualitative.view?.submittable))
const canTag=computed(()=>Boolean(qualitative.view?.tagEnabled)&&canSubmitQualitative.value)
const positiveTagOptions=computed(()=>positiveTagCatalog(qualitative.view))
const negativeTagOptions=computed(()=>negativeTagCatalog(qualitative.view))
function positiveTagCatalog(view:any){return (view?.availableTags||[]).filter((x:any)=>x.tagKind==='POSITIVE')}
function negativeTagCatalog(view:any){return (view?.availableTags||[]).filter((x:any)=>x.tagKind==='NEGATIVE')}

function score(row:any){
  if(row.component_type==='QUALITATIVE')return openQualitative(row)
  router.push({path:'/evaluation/run/scoring',query:{period:period.value==='QUARTER'?'quarter':'month',employeeId:String(row.employee_id),month:period.value==='MONTH'?String(row.period_month).slice(0,7):undefined,quarter:period.value==='QUARTER'?String(row.period_key):undefined}})
}

async function openQualitative(row:any){
  qualitative.open=true;qualitative.loading=true;qualitative.row=row;qualitative.view=null;qualitative.comment='';qualitative.scores={};qualitative.positive=[];qualitative.negative=[]
  try{
    const request=qualitativeTaskRequest(period.value,Number(row.id))
    const view=(await api.get<any,Envelope<any>>(request.url,{params:request.params})).data
    qualitative.view=view;qualitative.comment=view.comment||''
    for(const dimension of view.dimensions||[])qualitative.scores[dimension.dimensionCode]=dimension.score===null||dimension.score===undefined?null:Number(dimension.score)
    qualitative.positive=qualitativeTagsOfKind(view.myTags,'POSITIVE');qualitative.negative=qualitativeTagsOfKind(view.myTags,'NEGATIVE')
  }catch(error:any){ElMessage.error(error?.response?.data?.message||'定性评价任务加载失败');qualitative.open=false}
  finally{qualitative.loading=false}
}

async function submitQualitative(){
  if(!qualitative.view)return
  if(!qualitativeReady.value)return ElMessage.warning('请完整填写四项得分')
  if(qualitative.positive.length>qualitativeTagLimit||qualitative.negative.length>qualitativeTagLimit)return ElMessage.warning(`正向、反向标签各最多选择 ${qualitativeTagLimit} 个`)
  qualitative.submitting=true
  try{
    const taskId=Number(qualitative.row.id)
    const scores=(qualitative.view.dimensions||[]).map((x:any)=>({dimensionCode:x.dimensionCode,score:Number(qualitative.scores[x.dimensionCode])}))
    await api.put('/evaluation/qualitative/task/scores',qualitativeScoreBody(period.value,taskId,scores,qualitative.comment))
    // 标签只挂在本次评分记录上，不影响四维得分与综合分；无标签能力的角色不调用该接口。
    if(qualitative.view.tagEnabled)await api.put('/evaluation/qualitative/task/tags',qualitativeTagBody(period.value,taskId,qualitative.positive,qualitative.negative))
    ElMessage.success('定性评价已提交');qualitative.open=false;await load()
  }finally{qualitative.submitting=false}
}

function myScore(row:any){return row.reviewers.find((x:any)=>Number(x.reviewerId)===Number(auth.user?.id))?.score??null}
function periodText(row:any){return period.value==='QUARTER'?String(row.period_key||''):String(row.period_month||'').slice(0,7)}
function dueText(value?:string){return value?String(value).replace('T',' ').slice(0,16):'未设置截止时间'}
watch([period,month,quarter,status,component],load);onMounted(load)
</script>

<template>
  <div class="ev-page" v-loading="loading">
    <PageHeader eyebrow="综合评价 · 我的" title="我的评分任务" description="只显示分配给我的评分任务；定性评价按四维打分，月度与季度分别独立打分。">
      <template #actions>
        <el-radio-group v-model="period" size="small"><el-radio-button label="MONTH">月度</el-radio-button><el-radio-button label="QUARTER">季度</el-radio-button></el-radio-group>
        <el-date-picker v-if="period==='MONTH'" v-model="month" type="month" value-format="YYYY-MM" :clearable="false"/>
        <el-select v-else v-model="quarter" filterable style="width:130px"><el-option v-for="option in quarterOptions" :key="option" :label="option" :value="option"/></el-select>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
      </template>
    </PageHeader>

    <ErrorState v-if="loadError" :message="loadError" @retry="load"/>

    <div class="ev-stat-grid">
      <StatCard label="分配给我" :value="rows.length" tone="primary" :icon="Calendar"/>
      <StatCard label="待我处理" :value="metrics.pending" tone="warning" :icon="Clock"/>
      <StatCard label="已逾期" :value="metrics.overdue" tone="info" :icon="EditPen"/>
      <StatCard label="已完成 / 锁定" :value="metrics.completed" tone="success" :icon="Check"/>
    </div>

    <SectionCard title="任务清单">
      <div class="my-task-filters"><el-select v-model="component" clearable filterable placeholder="全部评分项"><el-option label="站长评价" value="STATION"/><el-option label="技能导师评价" value="SKILL_MENTOR"/><el-option label="技管老师评价" value="TECH_MANAGER"/><el-option label="区域经理评价" value="AREA_MANAGER"/><el-option label="班主任评价" value="CLASS_TEACHER"/><el-option label="定性评价" value="QUALITATIVE"/></el-select><el-select v-model="status" clearable filterable placeholder="全部状态"><el-option v-for="(label,key) in statusLabels" :key="key" :label="label" :value="key"/></el-select></div>
      <div v-if="rows.length" class="my-task-list">
        <article v-for="row in rows" :key="`${row.component_type}-${row.id}`" :class="{overdue:row.status==='OVERDUE'}">
          <div class="task-person"><span>{{row.employee_name.slice(0,1)}}</span><div><strong>{{row.employee_name}} <small>{{row.employee_no}}</small></strong><p>{{row.batch_name||'未分配批次'}} · {{row.station_name||'未分配站点'}}</p></div></div>
          <div class="task-scope"><strong>{{componentLabels[row.component_type as ComponentCode]}}</strong><span>{{periodText(row)}}</span><span v-if="row.scope_name">{{row.scope_name}}</span><p v-if="row.note">{{row.note}}</p></div>
          <div class="task-progress"><span>团队进度 {{row.submittedCount}} / {{row.reviewerCount}}</span><el-progress :percentage="row.reviewerCount?Math.round(row.submittedCount*100/row.reviewerCount):0" :show-text="false"/><small>当前平均 {{scoreText(row.averageScore)}} · 我的评分 {{scoreText(myScore(row))}}</small></div>
          <div class="task-action"><StatusTag :status="row.status"/><span class="task-due">{{dueText(row.due_at)}}</span><el-button v-if="!row.locked" type="primary" @click="score(row)">{{row.personal_opportunity?'补评分一次':row.status==='UPCOMING'?'查看安排':myScore(row)===null?'开始评分':'修改评分'}}</el-button><el-button v-else @click="score(row)">查看结果</el-button></div>
        </article>
      </div>
      <EmptyState v-else title="当前筛选条件下没有分配给你的评分任务" description="换一个月度/季度或放宽评分项、状态筛选；如果确实没有任务，等待管理员分配后再来。"/>
    </SectionCard>

    <el-dialog v-model="qualitative.open" title="定性评价打分" width="min(760px, 94vw)" :close-on-click-modal="false">
      <div v-loading="qualitative.loading">
        <template v-if="qualitative.view">
          <div class="qualitative-head"><strong>{{qualitative.view.employeeName}} <small>{{qualitative.view.employeeNo}}</small></strong><span>{{qualitative.view.period==='QUARTER'?'季度':'月度'}} · 截止 {{dueText(qualitative.view.dueAt)}}</span></div>
          <el-alert v-if="!canSubmitQualitative" :title="qualitative.view.locked?'该周期结果已发布':'当前不可提交（未分配或已过截止时间）'" description="如确需补评，请联系管理员补人或在评分人例外中处理。" type="warning" :closable="false" show-icon/>
          <div class="qualitative-dimensions">
            <div v-for="dimension in qualitative.view.dimensions" :key="dimension.dimensionCode" class="qualitative-dimension">
              <span><strong>{{dimension.label||dimension.dimensionCode}}</strong><small>子权重 {{dimension.weight}}%</small></span>
              <el-input-number v-model="qualitative.scores[dimension.dimensionCode]" :min="0" :max="100" :precision="2" :disabled="!canSubmitQualitative" controls-position="right"/>
            </div>
          </div>
          <div class="template-total"><span>加权总分（满分 100）</span><strong>{{qualitativeTotalScore===null?'待填完整':qualitativeTotalScore.toFixed(2)}}</strong></div>
          <el-input v-model="qualitative.comment" type="textarea" :rows="3" maxlength="1000" show-word-limit :disabled="!canSubmitQualitative" placeholder="填写评价事实、表现与改进建议（非必填）"/>
          <div v-if="qualitative.view.tagEnabled" class="qualitative-tags">
            <div class="qualitative-tags-head"><strong>画像标签（非必填，不影响分数）</strong><span>正向、反向各最多 {{qualitativeTagLimit}} 个</span></div>
            <div class="qualitative-tag-row"><span>正向标签</span><el-select v-model="qualitative.positive" multiple filterable :disabled="!canTag" :multiple-limit="qualitativeTagLimit" placeholder="如：主动担当、服务意识强"><el-option v-for="tag in positiveTagOptions" :key="tag.tagItemId" :label="tag.label" :value="tag.tagItemId"/></el-select></div>
            <div class="qualitative-tag-row"><span>反向标签</span><el-select v-model="qualitative.negative" multiple filterable :disabled="!canTag" :multiple-limit="qualitativeTagLimit" placeholder="如：安全规范待加强"><el-option v-for="tag in negativeTagOptions" :key="tag.tagItemId" :label="tag.label" :value="tag.tagItemId"/></el-select></div>
            <p v-if="!positiveTagOptions.length&&!negativeTagOptions.length" class="qualitative-hint">标签库尚未维护，请联系培训管理员在「定性评价标签」中新增后再打标签。</p>
          </div>
          <p class="qualitative-hint">{{qualitative.view.tagEnabled?'你具备标签能力：标签按评分人挂在本条评分记录上，只进画像展示。':'你当前只做四维打分。'}}</p>
        </template>
      </div>
      <template #footer><el-button @click="qualitative.open=false">取消</el-button><el-button type="primary" :loading="qualitative.submitting" :disabled="!canSubmitQualitative||!qualitativeReady" @click="submitQualitative">提交定性评价</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.my-task-filters{display:flex;gap:10px;margin-bottom:14px}.my-task-filters .el-select{width:180px}.my-task-list article{display:grid;grid-template-columns:minmax(210px,1.1fr) minmax(170px,.8fr) minmax(220px,1fr) 150px;gap:18px;align-items:center;padding:17px 0;border-bottom:1px solid var(--ev-border)}.my-task-list article.overdue{margin:0 -12px;padding:17px 12px;border-radius:8px;background:var(--ev-danger-soft)}.task-person{display:flex;gap:10px;align-items:center}.task-person>span{display:flex;width:40px;height:40px;align-items:center;justify-content:center;border-radius:11px;color:var(--app-primary);background:var(--app-primary-soft);font-weight:700}.task-person strong,.task-person p,.task-scope strong,.task-scope span,.task-scope p,.task-progress span,.task-progress small,.task-due{display:block}.task-person small{color:var(--ev-text-muted);font-weight:400}.task-person p,.task-scope span,.task-scope p,.task-progress small,.task-due{margin:4px 0 0;color:var(--ev-text-muted);font-size:14px}.task-scope p{overflow:hidden;max-width:260px;text-overflow:ellipsis;white-space:nowrap}.task-progress .el-progress{margin:7px 0}.task-action{text-align:right}.task-action .el-button{width:100%;margin-top:9px}
.qualitative-head{display:flex;justify-content:space-between;gap:12px;margin-bottom:12px}.qualitative-head small{color:var(--ev-text-muted);font-weight:400}.qualitative-head span{color:var(--ev-text-muted);font-size:14px}.qualitative-dimensions{margin:14px 0}.qualitative-dimension{display:grid;grid-template-columns:minmax(0,1fr) 160px;gap:12px;align-items:center;padding:10px 0;border-bottom:1px solid var(--ev-border)}.qualitative-dimension span strong,.qualitative-dimension span small{display:block}.qualitative-dimension span small{margin-top:3px;color:var(--ev-text-muted);font-size:13px}.template-total{display:flex;justify-content:space-between;align-items:center;margin:7px 0 14px;font-weight:700}.qualitative-hint{margin:10px 0 0;color:var(--ev-text-muted);font-size:13px}
.qualitative-tags{margin-top:14px;padding:12px 14px;border:1px solid var(--ev-border);border-radius:9px;background:var(--app-page-bg)}
.qualitative-tags-head{display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:10px}
.qualitative-tags-head strong{font-size:14px}.qualitative-tags-head span{color:var(--ev-text-muted);font-size:13px}
.qualitative-tag-row{display:grid;grid-template-columns:74px minmax(0,1fr);gap:10px;align-items:center;margin-bottom:9px}
.qualitative-tag-row>span{color:#606060;font-size:14px}
@media(max-width:1050px){.my-task-list article{grid-template-columns:1fr 1fr}.task-action{text-align:left}}@media(max-width:650px){.my-task-filters{display:grid}.my-task-filters .el-select{width:100%}.my-task-list article{grid-template-columns:1fr}}
</style>
