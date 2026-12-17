<script setup lang="ts">
import {computed,onMounted,reactive,ref} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import '@/styles/evaluation-center.css'

const tasks=ref<any[]>([]),claims=ref<any[]>([]),loading=ref(false),saving=ref(false)
const submitOpen=ref(false)
const form=reactive<any>({taskId:null,taskTitle:'',categoryId:null,content:'',evidenceFileId:null})
const activeTask=computed(()=>tasks.value.find(x=>x.id===form.taskId))
const statusText:any={SUBMITTED:'待评定',APPROVED:'已通过',REJECTED:'已驳回',WITHDRAWN:'已撤回',REVOKED:'已撤销'}
function statusType(status:string){return status==='APPROVED'?'success':status==='SUBMITTED'?'warning':'info'}
async function load(){loading.value=true;try{const [t,c]=await Promise.all([api.get<any,Envelope<any[]>>('/evaluation/my-adjustment-tasks'),api.get<any,Envelope<any[]>>('/evaluation/my-adjustment-claims')]);tasks.value=t.data;claims.value=c.data}finally{loading.value=false}}
function openSubmit(task:any,category:any){Object.assign(form,{taskId:task.id,taskTitle:task.title,categoryId:category.id,content:'',evidenceFileId:null});submitOpen.value=true}
async function submit(){if(!form.content.trim())return ElMessage.warning('请填写工作内容');saving.value=true;try{await api.post('/evaluation/adjustment-claims',{taskId:form.taskId,categoryId:form.categoryId,content:form.content,evidenceFileId:form.evidenceFileId});ElMessage.success('申报已提交，等待管理员评定');submitOpen.value=false;await load()}finally{saving.value=false}}
async function withdraw(claim:any){await ElMessageBox.confirm('撤回该申报？截止前可以重新提交。','撤回申报');await api.post(`/evaluation/adjustment-claims/${claim.id}/withdraw`);ElMessage.success('已撤回');await load()}
onMounted(load)
</script>

<template>
<div class="evaluation-module-page" v-loading="loading">
  <header class="evaluation-page-head"><div><span class="eyebrow">综合评价 · 我的加分申报</span><h1>我的加分申报</h1><p>管理员发布加分任务后，可在此提交工作内容；评定通过的分值会直接计入对应月度或季度评价。</p></div></header>

  <section class="evaluation-workspace">
    <div class="evaluation-workspace-head"><div><h2>待办任务</h2><p>只在任务进行中可申报；被驳回后可以在截止前修改并重新提交。</p></div></div>
    <div v-if="tasks.length" class="my-task-list">
      <article v-for="task in tasks" :key="task.id" class="my-task-card">
        <div class="my-task-head"><div><strong>{{task.title}}</strong><span class="evaluation-muted">{{task.batch_name}} · {{task.period_type==='QUARTER'?'季度任务':'月度任务'}} {{task.period_key}}</span></div><el-tag effect="plain" type="success">进行中</el-tag></div>
        <p class="evaluation-muted">{{task.note||'按类别提交工作内容，管理员评定后自动计分。'}}</p>
        <div class="my-category" v-for="category in task.categories" :key="category.id">
          <div><strong>{{category.name}}</strong><span class="evaluation-muted">建议 {{category.suggested_points??'—'}} 分{{category.max_points?`，单项上限 ${category.max_points}`:''}}</span><div class="evaluation-muted" v-if="category.description">{{category.description}}</div></div>
          <div class="my-category-actions">
            <el-tag v-if="category.my_status" :type="statusType(category.my_status)" effect="plain">{{statusText[category.my_status]}}<template v-if="category.my_status==='APPROVED'"> {{category.my_points}} 分</template></el-tag>
            <el-button v-if="!category.my_status||['WITHDRAWN','REJECTED'].includes(category.my_status)" link type="primary" @click="openSubmit(task,category)">{{category.my_status?'重新申报':'申报'}}</el-button>
            <el-button v-if="category.my_status==='SUBMITTED'" link @click="withdraw(claims.find(c=>c.task_id===task.id&&c.category_id===category.id))">撤回</el-button>
          </div>
        </div>
      </article>
    </div>
    <div v-else class="evaluation-empty">当前没有进行中的加减分任务。</div>
  </section>

  <section class="evaluation-workspace">
    <div class="evaluation-workspace-head"><div><h2>我的申报记录</h2><p>驳回会显示管理员填写的理由。</p></div></div>
    <el-table :data="claims" empty-text="暂无申报记录">
      <el-table-column prop="task_title" label="任务" min-width="180"/>
      <el-table-column prop="category_name" label="类别" min-width="120"/>
      <el-table-column prop="content" label="内容" min-width="240" show-overflow-tooltip/>
      <el-table-column label="状态" width="100"><template #default="s"><el-tag :type="statusType(s.row.status)" effect="plain">{{statusText[s.row.status]}}</el-tag></template></el-table-column>
      <el-table-column label="得分" width="85"><template #default="s">{{s.row.awarded_points??'—'}}</template></el-table-column>
      <el-table-column prop="review_comment" label="评定意见" min-width="180" show-overflow-tooltip/>
      <el-table-column label="周期" width="120"><template #default="s">{{s.row.period_type==='QUARTER'?'季度':'月度'}} {{s.row.period_key}}</template></el-table-column>
    </el-table>
  </section>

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
.my-task-card{border:1px solid #e4eaf2;border-radius:10px;padding:16px 18px;background:#fff}
.my-task-head{display:flex;justify-content:space-between;gap:10px;align-items:flex-start}
.my-task-head strong{display:block;font-size:15px;color:#1f3350}
.my-task-head .evaluation-muted{display:block;font-size:12px;margin-top:4px}
.my-task-card>p{font-size:12px;margin:10px 0}
.my-category{display:flex;justify-content:space-between;gap:10px;padding:9px 0;border-top:1px dashed #e8edf4;font-size:13px}
.my-category strong{margin-right:8px}
.my-category .evaluation-muted{font-size:12px}
.my-category-actions{display:flex;align-items:center;gap:6px;flex-shrink:0}
</style>
