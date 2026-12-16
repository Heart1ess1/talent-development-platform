<script setup lang="ts">
import {onMounted,ref} from 'vue'
import {Refresh} from '@element-plus/icons-vue'
import {api,type Envelope} from '@/api'
import EmployeePortraitContent from '@/components/employeePortrait/EmployeePortraitContent.vue'

const employeeId=ref<number|null>(null)
const loading=ref(true)
const content=ref<InstanceType<typeof EmployeePortraitContent>|null>(null)

async function load(){
  loading.value=true
  try{
    const r=await api.get<any,Envelope<any>>('/profile/employee',{silentError:true} as any)
    employeeId.value=r.data?.id??null
  }catch{
    employeeId.value=null
  }finally{
    loading.value=false
  }
}
onMounted(load)
</script>

<template>
  <div class="page portrait-page" v-loading="loading">
    <div class="page-head">
      <div>
        <h2>我的培养画像</h2>
        <p>只读展示本人在平台的培养过程数据，不支持切换或查看其他人员。</p>
      </div>
      <el-button :icon="Refresh" :disabled="!employeeId||loading" @click="content?.refresh()">刷新画像</el-button>
    </div>
    <section class="portrait-board">
      <EmployeePortraitContent v-if="employeeId" ref="content" :employee-id="employeeId"/>
      <el-empty v-else-if="!loading" description="当前账号尚未关联员工档案，请联系管理员"/>
    </section>
  </div>
</template>

<style scoped>
.portrait-page{display:flex;flex-direction:column;height:calc(100vh - 104px);min-height:560px}
.page-head p{margin:6px 0 0;color:#909090;font-size:14px}
.portrait-board{flex:1;min-height:0;border:1px solid #e8e8e8;border-radius:12px;background:#fff;overflow:hidden}
</style>
