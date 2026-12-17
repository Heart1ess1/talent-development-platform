<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {useRouter} from 'vue-router'
import {CirclePlus,Document,Histogram,Remove} from '@element-plus/icons-vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {useAuthStore} from '@/stores/auth'
import {componentLabels,scoreText,type ComponentCode} from '@/evaluation/model'
import '@/styles/evaluation-center.css'

const auth=useAuthStore(),router=useRouter()
const props=defineProps<{embedded?:boolean}>()
const isAdmin=computed(()=>['ADMIN','SUPER_ADMIN'].includes(auth.user?.role||''))
const employees=ref<any[]>([]),selected=ref<number>(),detail=ref<any>(),loading=ref(false),saving=ref(false)
const quarter=reactive({year:new Date().getFullYear(),quarter:Math.floor(new Date().getMonth()/3)+1})
const scoreOpen=ref(false),scoreForm=reactive<any>({component:'',evaluatorName:'',scopeId:0,score:null,comment:''})
const adjustOpen=ref(false),adjustForm=reactive<any>({type:'BONUS',points:null,reason:''})
const quarterKey=computed(()=>`${quarter.year}-Q${quarter.quarter}`)
async function loadEmployees(){employees.value=(await api.get<any,Envelope<any>>('/employees',{params:{size:200}})).data.records;if(!selected.value&&employees.value.length)selected.value=employees.value[0].id}
async function load(){
  if(!selected.value)return
  loading.value=true
  try{detail.value=(await api.get<any,Envelope<any>>('/evaluation/quarter/detail',{params:{employeeId:selected.value,quarter:quarterKey.value}})).data}
  catch(error:any){detail.value=null;ElMessage.warning(error?.response?.data?.message||'该季度没有可用的季度评分方案')}
  finally{loading.value=false}
}
function canScore(item:any,entry:any){return isAdmin.value||Boolean(entry?.canEvaluate)||Boolean(item.canEvaluate)}
function openScore(item:any,entry?:any){scoreForm.component=item.code;scoreForm.evaluatorName=entry?.evaluatorName||entry?.stationName||(item.code==='TRAINING'?'培训方评价':'');scoreForm.scopeId=entry?.stationId||0;scoreForm.score=entry?.score??null;scoreForm.comment=entry?.comment||'';scoreOpen.value=true}
async function submitScore(){
  if(scoreForm.score==null)return ElMessage.warning('请填写评分')
  saving.value=true
  try{
    await api.put('/evaluation/quarter/components/'+scoreForm.component,{employeeId:selected.value,quarter:quarterKey.value,scopeId:scoreForm.scopeId||null,score:scoreForm.score,comment:scoreForm.comment||'季度评价'})
    ElMessage.success('季度评分已保存');scoreOpen.value=false;await load()
  }finally{saving.value=false}
}
function openAdjust(){adjustForm.type='BONUS';adjustForm.points=null;adjustForm.reason='';adjustOpen.value=true}
async function submitAdjust(){
  if(adjustForm.points==null||!adjustForm.reason.trim())return ElMessage.warning('请填写分值和原因')
  saving.value=true
  try{
    await api.post('/evaluation/quarter/adjustments',{employeeId:selected.value,quarter:quarterKey.value,type:adjustForm.type,points:adjustForm.points,reason:adjustForm.reason})
    ElMessage.success('季度加减分已登记');adjustOpen.value=false;await load()
  }finally{saving.value=false}
}
async function generate(){
  await ElMessageBox.confirm(`按已发布季度方案为 ${quarterKey.value} 生成季度评价草稿（已有发布版本不会被覆盖）？`,'生成季度评价',{type:'warning'})
  const count=(await api.post<any,Envelope<number>>('/evaluation/summaries/generate-quarter',null,{params:{year:quarter.year,quarter:quarter.quarter}})).data
  ElMessage.success(`已生成 ${count} 份季度草稿`);await load()
}
watch(selected,load);watch(()=>[quarter.year,quarter.quarter],load)
onMounted(async()=>{await loadEmployees();await load()})
</script>

<template>
<div class="evaluation-module-page" v-loading="loading">
  <header class="evaluation-page-head">
    <div><span v-if="props.embedded" class="eyebrow">季度评价</span><h1 v-else>评价</h1><p v-if="!props.embedded">季度评价按季度模板独立计分：季度评分项 + 季度答辩 + 季度加减分，不读取月度结果。评分人由系统自动指派，可在“调整评分人”中纠正例外。</p></div>
    <div class="evaluation-head-actions">
      <el-input-number v-model="quarter.year" :min="2000" :max="2100" :controls="false" style="width:120px"/>
      <el-select v-model="quarter.quarter" filterable style="width:130px"><el-option v-for="n in 4" :key="n" :value="n" :label="`第${n}季度`"/></el-select>
      <el-select v-model="selected" filterable placeholder="选择员工" style="width:240px"><el-option v-for="employee in employees" :key="employee.id" :value="employee.id" :label="`${employee.name}（${employee.employee_no}）`"/></el-select>
      <el-button @click="generate">生成季度草稿</el-button>
      <el-button v-if="!props.embedded" type="primary" @click="router.push('/evaluation/results')">结果中心</el-button>
    </div>
  </header>

  <section v-if="detail" class="evaluation-summary-grid">
    <article class="evaluation-summary-card blue"><span class="summary-icon"><el-icon><Histogram/></el-icon></span><div><small>季度综合分</small><strong>{{scoreText(detail.finalScore)}}</strong></div></article>
    <article class="evaluation-summary-card green"><span class="summary-icon"><el-icon><CirclePlus/></el-icon></span><div><small>季度加分</small><strong>{{scoreText(detail.bonus)}}</strong></div></article>
    <article class="evaluation-summary-card amber"><span class="summary-icon"><el-icon><Remove/></el-icon></span><div><small>季度扣分</small><strong>{{scoreText(detail.deduction)}}</strong></div></article>
    <article class="evaluation-summary-card violet"><span class="summary-icon"><el-icon><Document/></el-icon></span><div><small>季度方案</small><strong>{{detail.templateName||('方案 #'+detail.schemeId)}}</strong></div></article>
  </section>

  <section v-if="detail" class="evaluation-workspace">
    <div class="evaluation-workspace-head"><div><h2>{{quarterKey}} 评分项</h2><p>{{detail.locked?'季度评价已发布，需重开后才能修改':'季度方案评分项与季度答辩状态'}}</p></div></div>
    <el-table :data="detail.components" empty-text="季度方案没有评分项">
      <el-table-column label="评分项" min-width="130"><template #default="s"><strong>{{componentLabels[s.row.code as ComponentCode]||s.row.code}}</strong><el-tag v-if="!s.row.enabled" size="small" type="info" style="margin-left:6px">未启用</el-tag></template></el-table-column>
      <el-table-column label="得分 / 满分" width="150"><template #default="s">{{scoreText(s.row.sourceScore)}} / {{scoreText(s.row.fullScore)}}</template></el-table-column>
      <el-table-column label="权重" width="90"><template #default="s">{{s.row.weight}}%</template></el-table-column>
      <el-table-column label="贡献" width="100"><template #default="s">{{scoreText(s.row.weightedScore)}}</template></el-table-column>
      <el-table-column label="状态" width="110"><template #default="s"><el-tag :type="s.row.status==='PENDING'?'warning':s.row.status==='DISABLED'?'info':'success'" effect="plain">{{s.row.status==='PENDING'?'待评分':s.row.status==='DISABLED'?'未启用':'已就绪'}}</el-tag></template></el-table-column>
      <el-table-column label="明细" min-width="320"><template #default="s"><div v-if="s.row.code==='EXAM'||s.row.code==='TASK'" class="evaluation-muted">{{(s.row.breakdown||[]).map((x:any)=>`${x.name}：${scoreText(x.scorePercent)}（权重${x.weight}%）`).join('；')||'本季度没有已发布来源'}}</div><div v-else-if="s.row.code==='DEFENSE'" class="evaluation-muted">{{s.row.sourceScore==null?(s.row.missingReason||'季度答辩成绩未发布'):`答辩 ${scoreText(s.row.sourceScore)} / ${scoreText(s.row.fullScore)}`}}</div><div v-for="(entry,index) in (s.row.breakdown||[])" v-else :key="index" class="quarter-entry"><span>{{entry.evaluatorName||entry.stationName||(s.row.code==='TRAINING'?'培训方评价':'')}}</span><span>{{scoreText(entry.score)}}</span><el-button v-if="!detail.locked&&canScore(s.row,entry)" link type="primary" @click="openScore(s.row,entry)">{{entry.score==null?'录入':'修改'}}</el-button></div><el-button v-if="s.row.code==='TRAINING'&&!(s.row.breakdown||[]).length&&!detail.locked&&canScore(s.row,null)" link type="primary" @click="openScore(s.row)">录入培训季度评分</el-button></template></el-table-column>
    </el-table>
  </section>

  <section v-if="detail" class="evaluation-workspace">
    <div class="evaluation-workspace-head"><div><h2>季度加减分</h2><p>加分 / 扣分按季度模板上限封顶，直接计入季度综合分。</p></div><el-button v-if="!detail.locked" type="primary" @click="openAdjust">登记季度加扣分</el-button></div>
    <el-table :data="detail.adjustments||[]" empty-text="本季度暂无加扣分">
      <el-table-column label="类型" width="90"><template #default="s"><el-tag :type="s.row.adjustment_type==='BONUS'?'success':'danger'" effect="plain">{{s.row.adjustment_type==='BONUS'?'加分':'扣分'}}</el-tag></template></el-table-column>
      <el-table-column prop="points" label="分值" width="90"/>
      <el-table-column prop="reason" label="原因" min-width="240"/>
      <el-table-column prop="creator_name" label="登记人" width="130"/>
      <el-table-column prop="created_at" label="登记时间" width="170"/>
    </el-table>
  </section>

  <el-dialog v-model="scoreOpen" :title="`季度评分 · ${componentLabels[scoreForm.component as ComponentCode]||scoreForm.component}`" width="min(480px,94vw)">
    <el-form label-position="top">
      <el-form-item v-if="scoreForm.evaluatorName" label="评分对象">{{scoreForm.evaluatorName}}</el-form-item>
      <el-form-item label="评分" required><el-input-number v-model="scoreForm.score" :min="0" :max="100" :precision="2" :step="0.5" style="width:100%"/></el-form-item>
      <el-form-item label="评价意见"><el-input v-model="scoreForm.comment" type="textarea" maxlength="1000"/></el-form-item>
    </el-form>
    <template #footer><el-button @click="scoreOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="submitScore">保存评分</el-button></template>
  </el-dialog>

  <el-dialog v-model="adjustOpen" title="登记季度加扣分" width="min(480px,94vw)">
    <el-form label-position="top">
      <el-form-item label="类型"><el-radio-group v-model="adjustForm.type"><el-radio-button value="BONUS">加分</el-radio-button><el-radio-button value="DEDUCTION">扣分</el-radio-button></el-radio-group></el-form-item>
      <el-form-item label="分值" required><el-input-number v-model="adjustForm.points" :min="0.01" :max="100" :precision="2" style="width:100%"/></el-form-item>
      <el-form-item label="原因" required><el-input v-model="adjustForm.reason" type="textarea" maxlength="1000"/></el-form-item>
    </el-form>
    <template #footer><el-button @click="adjustOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="submitAdjust">确认登记</el-button></template>
  </el-dialog>
</div>
</template>

<style scoped>
.quarter-entry{display:grid;grid-template-columns:minmax(140px,1fr) 90px 70px;gap:8px;align-items:center;padding:4px 0;border-bottom:1px dashed #eee}
</style>
