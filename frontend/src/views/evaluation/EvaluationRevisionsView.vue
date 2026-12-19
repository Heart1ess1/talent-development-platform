<script setup lang="ts">
import {onMounted,ref} from 'vue'
import {useRouter} from 'vue-router'
import {api,type Envelope} from '@/api'
import {scoreText} from '@/evaluation/model'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import EmptyState from '@/components/evaluation/EmptyState.vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import '@/styles/evaluation-center.css'
const router=useRouter()
const groups=ref<any[]>([]),selected=ref<any>(),loading=ref(false)
async function load(){groups.value=(await api.get<any,Envelope<any[]>>('/evaluation/revisions')).data}
async function inspect(row:any){loading.value=true;try{selected.value=(await api.post<any,Envelope<any>>(`/evaluation/revisions/${row.id}/refresh`)).data}finally{loading.value=false}}
async function publish(){await ElMessageBox.confirm('将同时发布组内月度评价，原版本保留在历史记录中。确认发布？','发布关联修订',{type:'warning',confirmButtonText:'成组发布',cancelButtonText:'取消'});await api.post(`/evaluation/revisions/${selected.value.id}/publish`,{reviewToken:selected.value.reviewToken});ElMessage.success('关联修订已成组发布');selected.value=null;await load()}
async function waive(row:any){const reason=(await ElMessageBox.prompt('填写缺项豁免原因','管理员核定',{confirmButtonText:'下一步',cancelButtonText:'取消',inputPlaceholder:'填写豁免原因'})).value;const score=Number((await ElMessageBox.prompt('输入0至100的综合分，最多两位小数','核定分数',{confirmButtonText:'确认核定',cancelButtonText:'取消',inputPattern:/^(100(?:\.0{1,2})?|\d{1,2}(?:\.\d{1,2})?)$/})).value);selected.value=(await api.post<any,Envelope<any>>(`/evaluation/revisions/${selected.value.id}/waivers`,{summaryId:row.summary_id,reason,score})).data;ElMessage.success('已记录管理员核定')}
onMounted(load)
</script>
<template>
  <div class="ev-page" v-loading="loading">
    <PageHeader eyebrow="综合评价 · 结果" title="修订与重开" description="发布后的成绩变更会形成修订组，核对无误后成组发布；原版本保留在历史记录中。">
      <template #actions>
        <el-button @click="load">刷新</el-button>
      </template>
    </PageHeader>

    <SectionCard title="修订组" description="选中修订组重新核对最新评分来源，确认无误后成组发布。">
      <el-table v-if="groups.length" :data="groups" empty-text="当前周期没有待审核的修订组">
        <el-table-column prop="id" label="修订组" width="90"/>
        <el-table-column prop="reason" label="原因" min-width="220"/>
        <el-table-column prop="member_count" label="关联汇总数" width="120"/>
        <el-table-column prop="creator_name" label="创建人" width="140"/>
        <el-table-column prop="created_at" label="创建时间" width="180"/>
        <el-table-column label="操作" width="140">
          <template #default="s">
            <el-button link @click="inspect(s.row)">刷新并核对</el-button>
          </template>
        </el-table-column>
      </el-table>
      <EmptyState v-else title="当前周期没有待审核的修订组" description="成绩发生变更并提交修订后，会在这里按修订组列出。"/>
    </SectionCard>

    <SectionCard v-if="selected" :title="`修订组 #${selected.id}`" description="原正式版本在本组发布前保持有效；评分来源发生变化时，系统会要求重新核对。">
      <template #actions>
        <el-button @click="inspect(selected)">重新计算</el-button>
      </template>
      <el-table :data="selected.members">
        <el-table-column prop="employee_no" label="工号"/>
        <el-table-column prop="employee_name" label="姓名"/>
        <el-table-column prop="period_key" label="期间"/>
        <el-table-column label="类型"><template #default="s">{{s.row.summary_type==='MONTH'?'月度':'季度'}}</template></el-table-column>
        <el-table-column prop="version" label="新版本"/>
        <el-table-column label="原综合分"><template #default="s">{{scoreText(s.row.old_final_score)}}</template></el-table-column>
        <el-table-column label="新综合分"><template #default="s">{{scoreText(s.row.final_score)}}</template></el-table-column>
        <el-table-column label="待处理" min-width="220">
          <template #default="s">
            {{s.row.revision_override_score!=null?'已核定豁免：'+s.row.waiver_reason:s.row.error_message||s.row.missing_items||'已完整'}}
            <el-button v-if="s.row.missing_items&&!s.row.error_message" link @click="waive(s.row)">管理员核定</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-alert v-if="selected.performanceGroupIds?.length" title="该修订涉及 ABC 绩效，须重新核对全组等级并统一发布。" type="warning" :closable="false" style="margin-top:16px"/>
      <div class="revision-decisions">
        <el-button v-if="selected.performanceGroupIds?.length" type="primary" @click="router.push({path:'/evaluation/run/scoring',query:{tab:'performance',period:'month',month:selected.performanceGroups?.[0]?.month,batchId:String(selected.performanceGroups?.[0]?.batchId||'')}})">前往绩效划分</el-button>
        <el-button v-else type="primary" :disabled="selected.members.some((r:any)=>r.error_message||(r.missing_items&&r.revision_override_score==null)||r.final_score==null)" @click="publish">成组审核发布</el-button>
      </div>
    </SectionCard>
  </div>
</template>

<style scoped>
.revision-decisions{display:flex;justify-content:flex-end;gap:var(--ev-space-2);margin-top:var(--ev-space-4)}
</style>
