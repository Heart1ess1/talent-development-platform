<script setup lang="ts">
import {computed,onMounted,ref} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {ArrowLeft,EditPen,Right,UserFilled} from '@element-plus/icons-vue'
import ScheduleDialog from '@/components/ScheduleDialog.vue'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import StatCard from '@/components/evaluation/StatCard.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import EmptyState from '@/components/evaluation/EmptyState.vue'
import {api,type Envelope} from '@/api'
import {componentLabels,scoreText,type ComponentCode} from '@/evaluation/model'
import '@/styles/evaluation-center.css'

const scheduleDialog=ref<InstanceType<typeof ScheduleDialog>>()
const route=useRoute(),router=useRouter(),loading=ref(false),detail=ref<any>()
const statusLabels:Record<string,string>={UPCOMING:'未开始',UNASSIGNED:'未分配',PENDING:'待评分',IN_PROGRESS:'评分中',OVERDUE:'已逾期',COMPLETED:'已完成',CLOSED:'已锁定'}
const progress=computed(()=>detail.value?.reviewerCount?Math.round(detail.value.submittedCount*100/detail.value.reviewerCount):0)
const assignedByScope=computed(()=>detail.value?.reviewers?.some((row:any)=>row.assignmentSource==='SCOPE_RULE'))
const descriptionText=computed(()=>{
  const row=detail.value
  if(!row)return undefined
  const component=componentLabels[row.component_type as ComponentCode]||row.component_type
  return `${row.employee_no} · ${component}${row.scope_name?` · ${row.scope_name}`:''} · ${String(row.period_month).slice(0,7)}`
})
async function load(){loading.value=true;try{detail.value=(await api.get<any,Envelope<any>>(`/evaluation/assignments/${route.params.id}`)).data}finally{loading.value=false}}
function goScore(){router.push({path:'/evaluation/run/scoring',query:{period:'month',employeeId:String(detail.value.employee_id),month:String(detail.value.period_month).slice(0,7)}})}
function timeText(value?:string){return value?String(value).replace('T',' ').slice(0,16):'—'}
onMounted(load)
</script>

<template>
  <div class="ev-page" v-loading="loading">
    <PageHeader :title="detail?.employee_name||'评分任务'" :description="descriptionText">
      <template #actions>
        <el-button :icon="ArrowLeft" @click="router.push('/evaluation/run/assignments')">返回评分人例外</el-button>
        <template v-if="detail">
          <el-button @click="scheduleDialog?.open('EVALUATION',Number(route.params.id))">调整时限／个人补评分</el-button>
          <StatusTag :status="detail.status" :label="statusLabels[detail.status]"/>
          <el-button type="primary" :icon="Right" @click="goScore">进入评价打分</el-button>
        </template>
      </template>
    </PageHeader>

    <template v-if="detail">
      <div class="ev-stat-grid">
        <StatCard label="评分人数" :value="detail.reviewerCount" tone="primary" :icon="UserFilled"/>
        <StatCard label="提交进度" :value="`${detail.submittedCount} / ${detail.reviewerCount}`" tone="info" :icon="EditPen"/>
        <StatCard label="当前平均" :value="scoreText(detail.averageScore)" tone="warning" :icon="EditPen"/>
        <div class="detail-date"><StatCard label="截止时间" :value="timeText(detail.due_at)" tone="success" :icon="UserFilled"/></div>
      </div>

      <div class="assignment-detail-grid">
        <SectionCard title="评分人及提交情况">
          <div v-if="detail.reviewers.length" class="reviewer-detail-list">
            <article v-for="row in detail.reviewers" :key="row.reviewerId">
              <div class="reviewer-avatar">{{row.reviewerName.slice(0,1)}}</div>
              <div><strong>{{row.reviewerName}}</strong><span>{{row.username}} · {{row.role}}</span><p v-if="row.comment">{{row.comment}}</p><small>分配：{{timeText(row.assignedAt)}}<template v-if="row.submittedAt"> · 提交：{{timeText(row.submittedAt)}}</template></small></div>
              <div class="reviewer-score"><el-tag :type="row.score===null?'warning':'success'" effect="plain">{{row.score===null?'待提交':'已提交'}}</el-tag><b>{{scoreText(row.score)}}</b></div>
            </article>
          </div>
          <EmptyState v-else title="尚未匹配评分人" description="请返回评分任务页配置全员、批次或板块范围。"/>
        </SectionCard>

        <SectionCard class="assignment-source" title="分配依据">
          <el-alert v-if="detail.locked" title="评价结果已发布，当前任务已锁定" type="warning" :closable="false" show-icon/>
          <el-alert v-else-if="assignedByScope" title="当前评分人来自全员、批次或板块范围配置" type="success" :closable="false" show-icon/>
          <el-alert v-else title="当前评分人为历史或单独分配记录" type="info" :closable="false" show-icon/>
          <dl>
            <div><dt>所属批次</dt><dd>{{detail.batch_name||'—'}}</dd></div>
            <div><dt>所属板块</dt><dd>{{detail.business_unit_name||'—'}}</dd></div>
            <div><dt>截止时间</dt><dd>{{timeText(detail.due_at)}}</dd></div>
            <div><dt>任务说明</dt><dd>{{detail.note||'—'}}</dd></div>
          </dl>
          <el-button type="primary" plain style="width:100%" @click="router.push('/evaluation/run/assignments')">返回评分人例外</el-button>
        </SectionCard>
      </div>
    </template>
  </div>
  <ScheduleDialog ref="scheduleDialog" @changed="load"/>
</template>

<style scoped>
.detail-date :deep(.ev-stat-body strong){font-size:var(--ev-font-h3);line-height:22px}.assignment-detail-grid{display:grid;grid-template-columns:minmax(0,1.5fr) minmax(320px,.7fr);gap:16px}.assignment-detail-grid > .ev-section{margin-top:0}.reviewer-detail-list article{display:grid;grid-template-columns:44px minmax(0,1fr) auto;gap:12px;align-items:start;padding:16px 0;border-bottom:1px solid var(--ev-border)}.reviewer-avatar{display:flex;width:44px;height:44px;align-items:center;justify-content:center;border-radius:12px;color:var(--app-primary);background:var(--app-primary-soft);font-weight:700}.reviewer-detail-list strong,.reviewer-detail-list span,.reviewer-detail-list small{display:block}.reviewer-detail-list span,.reviewer-detail-list small{margin-top:4px;color:var(--ev-text-muted);font-size:14px}.reviewer-detail-list p{margin:9px 0;color:#606060;font-size:14px}.reviewer-score{text-align:right}.reviewer-score b{display:block;margin-top:8px;font-size:22px}.assignment-source dl{margin:20px 0}.assignment-source dl div{padding:12px 0;border-bottom:1px solid var(--ev-border)}.assignment-source dt{color:var(--ev-text-muted);font-size:14px}.assignment-source dd{margin:5px 0 0;color:#414141;white-space:pre-wrap}
@media(max-width:900px){.assignment-detail-grid{grid-template-columns:1fr}}
</style>
