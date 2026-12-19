<script setup lang="ts">
import {computed} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {defensePeriod,withPeriod,type EvaluationPeriod} from '@/evaluation/navigation'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import DefenseEvaluationView from './DefenseEvaluationView.vue'
import QuarterDefenseView from './QuarterDefenseView.vue'
import '@/styles/evaluation-center.css'

const route=useRoute(),router=useRouter()
const period=computed(()=>defensePeriod(route.query))

function switchPeriod(value:string|number|boolean|undefined){
  const next:EvaluationPeriod=value==='quarter'?'quarter':'month'
  if(next===period.value)return
  router.replace({path:'/evaluation/run/defenses',query:withPeriod(route.query,next)})
}
</script>

<template>
<div class="ev-page">
  <PageHeader eyebrow="综合评价 · 执行" title="答辩" description="月度答辩场次与季度答辩场次共用同一入口、同一套列表与操作；成绩发布后自动进入对应周期的评价。">
    <template #actions>
      <el-radio-group :model-value="period" @change="switchPeriod">
        <el-radio-button value="month">月度答辩场次</el-radio-button>
        <el-radio-button value="quarter">季度答辩场次</el-radio-button>
      </el-radio-group>
    </template>
  </PageHeader>
  <DefenseEvaluationView v-if="period==='month'" embedded/>
  <QuarterDefenseView v-else embedded/>
</div>
</template>
