<script setup lang="ts">
import {computed} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {useAuthStore} from '@/stores/auth'
import {evaluationPeriod,withPeriod,type EvaluationPeriod} from '@/evaluation/navigation'
import EvaluationScoringPanel from './EvaluationScoringPanel.vue'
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
    <div><span class="eyebrow">综合评价</span><h1>评价</h1><p>月度与季度共用同一套打分面板、提交与校验；评分人由系统按导师、站点负责人、培训管理员自动指派，只有匹配不到的例外才需要调整。</p></div>
    <div class="evaluation-head-actions">
      <el-radio-group :model-value="period" @change="switchPeriod">
        <el-radio-button value="month">月度</el-radio-button>
        <el-radio-button value="quarter">季度</el-radio-button>
      </el-radio-group>
      <el-button v-if="canManage" @click="router.push('/evaluation/assignments')">调整评分人</el-button>
    </div>
  </header>
  <EvaluationScoringPanel :key="period" :period="period" embedded/>
</div>
</template>
