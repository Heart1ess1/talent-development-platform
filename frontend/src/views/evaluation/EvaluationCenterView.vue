<script setup lang="ts">
import {computed} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {useAuthStore} from '@/stores/auth'
import {evaluationPeriod,withPeriod,type EvaluationPeriod} from '@/evaluation/navigation'
import EvaluationMonthlyView from './EvaluationMonthlyView.vue'
import QuarterEvaluationView from './QuarterEvaluationView.vue'
import '@/styles/evaluation-center.css'

const auth=useAuthStore(),route=useRoute(),router=useRouter()
const period=computed(()=>evaluationPeriod(route.query))
const canManage=computed(()=>auth.can('evaluation:manage'))

function switchPeriod(value:string|number|boolean|undefined){
  const next:EvaluationPeriod=value==='quarter'?'quarter':'month'
  if(next===period.value)return
  router.replace({path:'/evaluation',query:withPeriod(route.query,next)})
}
</script>

<template>
<div class="evaluation-module-page">
  <header class="evaluation-page-head">
    <div><span class="eyebrow">综合评价</span><h1>评价</h1><p>月度与季度共用同一套流程，只切换周期；评分人由系统自动指派，可在“调整评分人”中纠正例外。</p></div>
    <div class="evaluation-head-actions">
      <el-radio-group :model-value="period" @change="switchPeriod">
        <el-radio-button value="month">月度</el-radio-button>
        <el-radio-button value="quarter">季度</el-radio-button>
      </el-radio-group>
      <el-button v-if="canManage" @click="router.push('/evaluation/assignments')">调整评分人</el-button>
    </div>
  </header>
  <EvaluationMonthlyView v-if="period==='month'" embedded/>
  <QuarterEvaluationView v-else embedded/>
</div>
</template>
