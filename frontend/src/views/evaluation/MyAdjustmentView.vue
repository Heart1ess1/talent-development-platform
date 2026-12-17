<script setup lang="ts">
import {computed,onMounted,reactive,ref} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import EmptyState from '@/components/evaluation/EmptyState.vue'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import '@/styles/evaluation-center.css'

const tasks=ref<any[]>([]),claims=ref<any[]>([]),loading=ref(false),saving=ref(false)
const submitOpen=ref(false)
const form=reactive<any>({taskId:null,taskTitle:'',categoryId:null,content:'',evidenceFileId:null})
const activeTask=computed(()=>tasks.value.find(x=>x.id===form.taskId))
async function load(){loading.value=true;try{const [t,c]=await Promise.all([api.get<any,Envelope<any[]>>('/evaluation/my-adjustment-tasks'),api.get<any,Envelope<any[]>>('/evaluation/my-adjustment-claims')]);tasks.value=t.data;claims.value=c.data}finally{loading.value=false}}
function openSubmit(task:any,category:any){Object.assign(form,{taskId:task.id,taskTitle:task.title,categoryId:category.id,content:'',evidenceFileId:null});submitOpen.value=true}
async function submit(){if(!form.content.trim())return ElMessage.warning('请填写工作内容');saving.value=true;try{await api.post('/evaluation/adjustment-claims',{taskId:form.taskId,categoryId:form.categoryId,content:form.content,evidenceFileId:form.evidenceFileId});ElMessage.success('申报已提交，等待管理员评定');submitOpen.value=false;await load()}finally{saving.value=false}}
async function withdraw(claim:any){await ElMessageBox.confirm('撤回该申报？截止前可以重新提交。','撤回申报',{confirmButtonText:'撤回',cancelButtonText:'取消'});await api.post(`/evaluation/adjustment-claims/${claim.id}/withdraw`);ElMessage.success('已撤回');await load()}
onMounted(load)
</script>

<template>
<div class="ev-page" v-loading="loading">
  <PageHeader eyebrow="综合评价 · 我的" title="我的加分申报" description="管理员发布加分任务后，可在此提交工作内容；评定通过的分值会直接计入对应月度或季度评价。"/>

  <SectionCard title="待办任务" description="只在任务进行中可申报；被驳回后可以在截止前修改并重新提交。">
    <div v-if="tasks.length" class="my-task-list">
      <article v-for="task in tasks" :key="task.id" class="my-task-card">
        <div class="my-task-head"><div><strong>{{task.title}}</strong><span class="evaluation-muted">{{task.batch_name}} · {{task.period_type==='QUARTER'?'季度任务':'月度任务'}} {{task.period_key}}</span></div><el-tag effect="plain" type="success">进行中</el-tag></div>
        <p class="evaluation-muted">{{task.note||'按类别提交工作内容，管理员评定后自动计分。'}}</p>
        <div class="my-category" v-for="category in task.categories" :key="category.id">
          <div><strong>{{category.name}}</strong><span class="evaluation-muted">建议 {{category.suggested_points??'—'}} 分{{category.max_points?`，单项上限 ${category.max_points}`:''}}</span><div class="evaluation-muted" v-if="category.description">{{category.description}}</div></div>
          <div class="my-category-actions">
            <StatusTag v-if="category.my_status" :status="category.my_status" :label="category.my_status==='APPROVED'?`已通过 ${category.my_points} 分`:undefined"/>
            <el-button v-if="!category.my_status||['WITHDRAWN','REJECTED'].includes(category.my_status)" link type="primary" @click="openSubmit(task,category)">{{category.my_status?'重新申报':'申报'}}</el-button>
            <el-button v-if="category.my_status==='SUBMITTED'" link @click="withdraw(claims.find(c=>c.task_id===task.id&&c.category_id===category.id))">撤回</el-button>
          </div>
        </div>
      </article>
    </div>
    <EmptyState v-else title="当前没有进行中的加减分任务" description="管理员发起加减分任务后，任务会出现在这里，可按类别申报。"/>
  </SectionCard>

  <SectionCard title="我的申报记录" description="驳回会显示管理员填写的理由。">
    <el-table :data="claims" empty-text="暂无申报记录">
      <el-table-column prop="task_title" label="任务" min-width="180"/>
      <el-table-column prop="category_name" label="类别" min-width="120"/>
      <el-table-column prop="content" label="内容" min-width="240" show-overflow-tooltip/>
      <el-table-column label="状态" width="100"><template #default="s"><StatusTag :status="s.row.status"/></template></el-table-column>
      <el-table-column label="得分" width="85"><template #default="s">{{s.row.awarded_points??'—'}}</template></el-table-column>
      <el-table-column prop="review_comment" label="评定意见" min-width="180" show-overflow-tooltip/>
      <el-table-column label="周期" width="120"><template #default="s">{{s.row.period_type==='QUARTER'?'季度':'月度'}} {{s.row.period_key}}</template></el-table-column>
    </el-table>
  </SectionCard>

  <el-dialog v-model="submitOpen" :title="`申报 · ${form.taskTitle}`" width="min(560px,94vw)">
    <el-form label-position="top">
      <el-form-item label="类别"><el-select v-model="form.categoryId" filterable style="width:100%"><el-option v-for="c in (activeTask?.categories||[])" :key="c.id" :label="c.name" :value="c.id"/></el-select></el-form-item>
      <el-form-item label="工作内容" required><el-input v-model="form.content" type="textarea" :rows="5" maxlength="2000" show-word-limit placeholder="写清事情、结果和可核实的证据"/></el-form-item>
    </el-form>
    <template #footer><el-button @click="submitOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="submit">提交申报</el-button></template>
  </el-dialog>
</div>
</template>

<style scoped>
.my-task-list{display:grid;grid-template-columns:repeat(auto-fill,minmax(340px,1fr));gap:14px}
.my-task-card{border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);padding:var(--ev-space-4) var(--ev-space-5);background:var(--ev-surface)}
.my-task-head{display:flex;justify-content:space-between;gap:10px;align-items:flex-start}
.my-task-head strong{display:block;font-size:15px;color:#1f3350}
.my-task-head .evaluation-muted{display:block;font-size:12px;margin-top:4px}
.my-task-card>p{font-size:12px;margin:10px 0}
.my-category{display:flex;justify-content:space-between;gap:10px;padding:9px 0;border-top:1px dashed #e8edf4;font-size:13px}
.my-category strong{margin-right:8px}
.my-category .evaluation-muted{font-size:12px}
.my-category-actions{display:flex;align-items:center;gap:6px;flex-shrink:0}
</style>
