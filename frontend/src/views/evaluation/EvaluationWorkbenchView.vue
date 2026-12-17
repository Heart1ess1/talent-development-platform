<script setup lang="ts">
import {computed,onMounted,ref,watch} from 'vue'
import {useRouter} from 'vue-router'
import {CircleCheck,Connection,Document,EditPen,Histogram,List,Refresh,Setting} from '@element-plus/icons-vue'
import {api,type Envelope} from '@/api'
import {useAuthStore} from '@/stores/auth'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatCard from '@/components/evaluation/StatCard.vue'
import '@/styles/evaluation-center.css'

const auth=useAuthStore(),router=useRouter()
const month=ref(new Date().toISOString().slice(0,7)),loading=ref(false),loadError=ref('')
const overview=ref<any>({totalEmployees:0,schemeCoveredEmployees:0,draftSummaries:0,publishedSummaries:0,missingSummaries:0,pendingManualScores:0,pendingTaskReviews:0,pendingExamReviews:0,unpublishedExamResults:0,unassignedRatingTasks:0})
const canManage=computed(()=>auth.can('evaluation:manage'))
const coverage=computed(()=>overview.value.totalEmployees?Math.round(overview.value.schemeCoveredEmployees/overview.value.totalEmployees*100):0)
const completion=computed(()=>overview.value.totalEmployees?Math.round(overview.value.publishedSummaries/overview.value.totalEmployees*100):0)

/** 按活动性质分三段：配置是否就绪、本期还要做什么、结果是否可发布。 */
const configItems=computed(()=>[
  {title:'评分方案覆盖',description:'已按模板发布方案并生成评分任务的员工占比',count:overview.value.schemeCoveredEmployees,total:overview.value.totalEmployees,ok:coverage.value>=100,to:'/evaluation/config/templates',action:'管理模板与方案',icon:Connection},
  {title:'待补评分人的任务',description:'自动指派失败会阻止提交，需要人工补人或换人',count:overview.value.unassignedRatingTasks,ok:!overview.value.unassignedRatingTasks,to:'/evaluation/run/assignments',action:'去处理例外',icon:Setting}
])
const runItems=computed(()=>[
  {title:'待提交人工评分',description:'导师、站点、区域经理或培训方评分尚未完成',count:overview.value.pendingManualScores,to:'/evaluation/run/scoring',action:'去打分',icon:EditPen},
  ...(canManage.value?[{title:'待完善答辩成绩',description:'已启用答辩的月度评价仍缺少正式成绩',count:overview.value.pendingDefenseScores||0,to:'/evaluation/run/defenses',action:'去录入',icon:Document}]:[]),
  {title:'待评分任务成果',description:'完成分配给你的任务评分，系统会自动进入月评',count:overview.value.pendingTaskReviews,to:'/task-scoring?status=MY_PENDING',action:'去评分',icon:List},
  {title:'遗留主观题阅卷',description:'历史主观题完成阅卷后等待考试结束自动下发',count:overview.value.pendingExamReviews,to:'/exams/results?focus=review',action:'前往考试中心',icon:List}
])
const resultItems=computed(()=>[
  {title:'待发布汇总草稿',description:'分数齐全、等待生成并发布结果的员工',count:overview.value.draftSummaries,to:'/evaluation/results',action:'去发布',icon:Histogram},
  {title:'存在缺失项',description:'缺少来源成绩或评分人的员工，缺失项不补齐无法发布',count:overview.value.missingSummaries,to:'/evaluation/results',action:'去核对',icon:Document}
])

async function load(){
  loadError.value='';loading.value=true
  try{overview.value=(await api.get<any,Envelope<any>>('/evaluation/overview',{params:{month:month.value}})).data}
  catch(error:any){loadError.value=error?.response?.data?.message||'本月概览加载失败，请稍后重试'}
  finally{loading.value=false}
}
function go(path:string){router.push(path)}
watch(month,load);onMounted(load)
</script>

<template>
  <div class="ev-page" v-loading="loading">
    <PageHeader eyebrow="综合评价 · 执行" title="本期任务" description="一屏看清本期三件事：配置是否就绪、还要打多少分、结果能不能发布。配置类动作在“配置”分组，回看与重开在“结果”分组。">
      <template #actions>
        <el-date-picker v-model="month" type="month" value-format="YYYY-MM" :clearable="false"/>
        <el-button :icon="Refresh" @click="load">刷新</el-button>
      </template>
    </PageHeader>

    <el-alert v-if="loadError" :title="loadError" type="error" :closable="false" show-icon>
      <template #default><el-button link type="primary" @click="load">重新加载</el-button></template>
    </el-alert>

    <div class="ev-stat-grid">
      <StatCard label="方案覆盖" :value="`${coverage}%`" tone="primary" :icon="Connection" :hint="`${overview.schemeCoveredEmployees} / ${overview.totalEmployees} 人`"/>
      <StatCard label="发布进度" :value="`${completion}%`" tone="success" :icon="Histogram" :hint="`${overview.publishedSummaries} 人已发布`"/>
      <StatCard label="待打分" :value="overview.pendingManualScores" tone="info" :icon="EditPen" hint="人工评分未提交"/>
      <StatCard label="待发布草稿" :value="overview.draftSummaries" tone="warning" :icon="Document" :hint="`缺失项 ${overview.missingSummaries} 人`"/>
    </div>

    <SectionCard title="配置就绪度" description="搭一次：方案与评分人就绪，本期才能正常打分。">
      <div class="workbench-list">
        <article v-for="item in configItems" :key="item.title" class="workbench-row">
          <span class="workbench-icon"><el-icon><component :is="item.icon"/></el-icon></span>
          <div class="workbench-copy"><strong>{{item.title}}</strong><p>{{item.description}}</p></div>
          <div class="workbench-meta">
            <el-tag :type="item.ok?'success':'warning'" effect="plain">{{item.total!=null?`${item.count} / ${item.total}`:`${item.count} 项`}}</el-tag>
            <el-button link type="primary" @click="go(item.to)">{{item.action}}</el-button>
          </div>
        </article>
      </div>
    </SectionCard>

    <SectionCard title="本期执行" description="每期处理：还有哪些评分、阅卷、答辩没完成。">
      <div class="workbench-list">
        <article v-for="item in runItems" :key="item.title" class="workbench-row">
          <span class="workbench-icon"><el-icon><component :is="item.icon"/></el-icon></span>
          <div class="workbench-copy"><strong>{{item.title}}</strong><p>{{item.description}}</p></div>
          <div class="workbench-meta">
            <el-tag :type="item.count?'warning':'success'" effect="plain">{{item.count?`${item.count} 项`:'已完成'}}</el-tag>
            <el-button link type="primary" @click="go(item.to)">{{item.action}}</el-button>
          </div>
        </article>
      </div>
    </SectionCard>

    <SectionCard title="结果待发布" description="回看与发布：草稿齐全后到结果中心生成并发布，发布后自动锁定。">
      <template #actions>
        <el-button v-if="canManage" :icon="CircleCheck" @click="go('/evaluation/results')">进入结果中心</el-button>
      </template>
      <div class="workbench-list">
        <article v-for="item in resultItems" :key="item.title" class="workbench-row">
          <span class="workbench-icon"><el-icon><component :is="item.icon"/></el-icon></span>
          <div class="workbench-copy"><strong>{{item.title}}</strong><p>{{item.description}}</p></div>
          <div class="workbench-meta">
            <el-tag :type="item.count?'warning':'success'" effect="plain">{{item.count?`${item.count} 人`:'无'}}</el-tag>
            <el-button link type="primary" @click="go(item.to)">{{item.action}}</el-button>
          </div>
        </article>
      </div>
    </SectionCard>
  </div>
</template>

<style scoped>
.workbench-list{display:grid;gap:10px}
.workbench-row{display:grid;grid-template-columns:40px minmax(0,1fr) auto;gap:14px;align-items:center;padding:14px 16px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface-muted)}
.workbench-icon{display:flex;width:40px;height:40px;align-items:center;justify-content:center;border-radius:var(--ev-radius-card);color:var(--app-primary);background:var(--app-primary-soft);font-size:18px}
.workbench-copy strong{display:block;font-size:14px;color:var(--ev-text)}
.workbench-copy p{margin:4px 0 0;color:var(--ev-text-muted);font-size:13px}
.workbench-meta{display:flex;align-items:center;gap:12px}
@media(max-width:760px){.workbench-row{grid-template-columns:36px minmax(0,1fr)}.workbench-meta{grid-column:1 / -1;justify-content:flex-start}}
</style>
