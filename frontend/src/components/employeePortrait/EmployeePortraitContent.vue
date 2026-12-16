<script setup lang="ts">
import {nextTick,onBeforeUnmount,ref,watch} from 'vue'
import {api,type Envelope} from '@/api'
import type {Overview} from './types'
import PortraitHeader from './PortraitHeader.vue'
import PortraitOverview from './PortraitOverview.vue'
import PortraitCoursePanel from './PortraitCoursePanel.vue'
import PortraitTaskPanel from './PortraitTaskPanel.vue'
import PortraitExamPanel from './PortraitExamPanel.vue'
import PortraitEvaluationPanel from './PortraitEvaluationPanel.vue'
import PortraitStationPanel from './PortraitStationPanel.vue'
import PortraitTimelinePanel from './PortraitTimelinePanel.vue'

const props=defineProps<{employeeId?:number|null}>()
const active=ref('overview')
const overview=ref<Overview|null>(null)
const loading=ref(false)
const error=ref('')
const refreshKey=ref(0)
let generation=0
let controller:AbortController|undefined

async function loadOverview(){
  const id=props.employeeId
  if(!id)return
  const current=++generation
  controller?.abort()
  controller=new AbortController()
  loading.value=true
  error.value=''
  overview.value=null
  try{
    const r=await api.get<any,Envelope<Overview>>(`/employees/${id}/portrait/overview`,{signal:controller.signal,silentError:true} as any)
    if(current===generation)overview.value=r.data
  }catch(e:any){
    if(e?.code!=='ERR_CANCELED'&&current===generation)error.value=e?.response?.data?.message||'培养画像加载失败'
  }finally{
    if(current===generation)loading.value=false
  }
}
function reset(){
  generation++
  controller?.abort()
  overview.value=null
  error.value=''
  active.value='overview'
}
function refresh(){if(active.value==='overview')loadOverview();else refreshKey.value++}
watch(()=>props.employeeId,async(id)=>{reset();if(id){refreshKey.value++;await nextTick();loadOverview()}},{immediate:true})
onBeforeUnmount(()=>{generation++;controller?.abort()})
defineExpose({refresh})
</script>
<template>
  <div class="portrait-shell">
    <div class="portrait-summary">
      <PortraitHeader v-if="overview" :overview="overview"/>
      <el-skeleton v-else-if="loading" :rows="2" animated/>
      <el-alert v-else-if="error" type="error" :title="error" show-icon><template #default><el-button link type="primary" @click="loadOverview">重试</el-button></template></el-alert>
    </div>
    <el-tabs v-model="active" class="portrait-tabs">
      <el-tab-pane label="培养概览" name="overview"><PortraitOverview v-if="overview" :overview="overview"/><el-empty v-else-if="!loading&&!error" description="暂无培养概览"/></el-tab-pane>
      <el-tab-pane label="课程学习" name="courses" lazy><PortraitCoursePanel v-if="employeeId" :key="`courses-${employeeId}-${refreshKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="闯关任务" name="tasks" lazy><PortraitTaskPanel v-if="employeeId" :key="`tasks-${employeeId}-${refreshKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="考试成绩" name="exams" lazy><PortraitExamPanel v-if="employeeId" :key="`exams-${employeeId}-${refreshKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="综合评价" name="evaluations" lazy><PortraitEvaluationPanel v-if="employeeId" :key="`evaluations-${employeeId}-${refreshKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="服务站与位置" name="stations" lazy><PortraitStationPanel v-if="employeeId" :key="`stations-${employeeId}-${refreshKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="成长记录" name="timeline" lazy><PortraitTimelinePanel v-if="employeeId" :key="`timeline-${employeeId}-${refreshKey}`" :employee-id="employeeId"/></el-tab-pane>
    </el-tabs>
  </div>
</template>
<style>
.portrait-shell{height:100%;display:grid;grid-template-rows:auto minmax(0,1fr);grid-template-columns:minmax(0,1fr);overflow:hidden}
.portrait-shell>.portrait-summary{min-width:0;min-height:86px;padding:12px 18px;border-bottom:1px solid #e8e8e8;background:#fafafa}
.portrait-shell>.portrait-tabs{min-width:0;min-height:0;display:grid;grid-template-rows:auto minmax(0,1fr);grid-template-columns:minmax(0,1fr)}
.portrait-shell .portrait-tabs>.el-tabs__header{min-width:0;margin:0;padding:0 18px}
.portrait-shell .portrait-tabs>.el-tabs__content{min-width:0;min-height:0;overflow:auto;padding:14px 18px 18px}
.portrait-shell .portrait-tabs>.el-tabs__content>.el-tab-pane{height:100%}
.portrait-shell .portrait-head .identity{min-width:0;overflow-wrap:anywhere}
@media(max-width:760px){.portrait-shell>.portrait-summary,.portrait-shell .portrait-tabs>.el-tabs__content{padding-left:10px;padding-right:10px}.portrait-shell .portrait-tabs>.el-tabs__header{padding:0 10px}}
</style>
