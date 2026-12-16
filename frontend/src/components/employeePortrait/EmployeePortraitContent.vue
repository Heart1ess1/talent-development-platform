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

const props=defineProps<{employeeId?:number|null;autoRefreshKey?:number}>()
const active=ref('overview')
const overview=ref<Overview|null>(null)
const loading=ref(false)
const error=ref('')
const panelKey=ref(0)
let generation=0
let controller:AbortController|undefined

async function loadOverview(clear:boolean){
  const id=props.employeeId
  if(!id)return
  const current=++generation
  controller?.abort()
  controller=new AbortController()
  loading.value=true
  error.value=''
  if(clear)overview.value=null
  try{
    const r=await api.get<any,Envelope<Overview>>(`/employees/${id}/portrait/overview`,{signal:controller.signal,silentError:true} as any)
    if(current===generation)overview.value=r.data
  }catch(e:any){
    if(e?.code!=='ERR_CANCELED'&&current===generation){error.value=e?.response?.data?.message||'培养画像加载失败';overview.value=null}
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
/** 刷新：头部/指标与当前页签一起重载，避免只刷页签时概览停留在旧值。 */
function refresh(){panelKey.value++;loadOverview(false)}
/** 人员切换或外部要求重开（弹窗每次打开）时，退回概览并整体重载。 */
watch([()=>props.employeeId,()=>props.autoRefreshKey],async([id])=>{reset();panelKey.value++;if(id){await nextTick();loadOverview(true)}},{immediate:true})
onBeforeUnmount(()=>{generation++;controller?.abort()})
defineExpose({refresh})
</script>
<template>
  <div class="portrait-shell">
    <div class="portrait-summary">
      <PortraitHeader v-if="overview" :overview="overview"/>
      <el-skeleton v-else-if="loading" :rows="2" animated/>
      <el-alert v-else-if="error" type="error" :title="error" show-icon><template #default><el-button link type="primary" @click="loadOverview(true)">重试</el-button></template></el-alert>
    </div>
    <el-tabs v-model="active" class="portrait-tabs">
      <el-tab-pane label="培养概览" name="overview"><PortraitOverview v-if="overview" :overview="overview"/><el-empty v-else-if="!loading&&!error" description="暂无培养概览"/></el-tab-pane>
      <el-tab-pane label="课程学习" name="courses" lazy><PortraitCoursePanel v-if="employeeId" :key="`courses-${employeeId}-${panelKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="闯关任务" name="tasks" lazy><PortraitTaskPanel v-if="employeeId" :key="`tasks-${employeeId}-${panelKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="考试成绩" name="exams" lazy><PortraitExamPanel v-if="employeeId" :key="`exams-${employeeId}-${panelKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="综合评价" name="evaluations" lazy><PortraitEvaluationPanel v-if="employeeId" :key="`evaluations-${employeeId}-${panelKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="服务站与位置" name="stations" lazy><PortraitStationPanel v-if="employeeId" :key="`stations-${employeeId}-${panelKey}`" :employee-id="employeeId"/></el-tab-pane>
      <el-tab-pane label="成长记录" name="timeline" lazy><PortraitTimelinePanel v-if="employeeId" :key="`timeline-${employeeId}-${panelKey}`" :employee-id="employeeId"/></el-tab-pane>
    </el-tabs>
  </div>
</template>
<style scoped>
.portrait-shell{height:100%;display:grid;grid-template-rows:auto minmax(0,1fr);grid-template-columns:minmax(0,1fr);overflow:hidden}
.portrait-summary{min-width:0;min-height:86px;padding:12px 18px;border-bottom:1px solid #e8e8e8;background:#fafafa}
.portrait-tabs{min-width:0;min-height:0;display:grid;grid-template-rows:auto minmax(0,1fr);grid-template-columns:minmax(0,1fr)}
.portrait-tabs :deep(.el-tabs__header){min-width:0;margin:0;padding:0 18px}
.portrait-tabs :deep(.el-tabs__content){min-width:0;min-height:0;overflow:auto;padding:14px 18px 18px}
.portrait-tabs :deep(.el-tab-pane){height:100%}
.portrait-shell :deep(.portrait-head .identity){min-width:0;overflow-wrap:anywhere}
@media(max-width:760px){.portrait-summary,.portrait-tabs :deep(.el-tabs__content){padding-left:10px;padding-right:10px}.portrait-tabs :deep(.el-tabs__header){padding:0 10px}}
</style>
