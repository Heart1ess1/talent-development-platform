<script setup lang="ts">
import {computed,onMounted,reactive,ref} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {CircleCheck,Document,Sort,Warning} from '@element-plus/icons-vue'
import {api,type Envelope} from '@/api'
import '@/styles/evaluation-center.css'

interface Category{id:number;adjust_type:string;name:string;description?:string;suggested_points?:number|null;max_points?:number|null;enabled:boolean;sort_order:number}

const categories=ref<Category[]>([]),loading=ref(false),saving=ref(false),editorOpen=ref(false)
const filters=reactive<{adjustType:string;enabled:string}>({adjustType:'',enabled:''})
const form=reactive({id:null as number|null,adjustType:'BONUS',name:'',description:'',suggestedPoints:null as number|null,maxPoints:null as number|null,enabled:true,sortOrder:0})
const rows=computed(()=>categories.value.filter(row=>
  (!filters.adjustType||row.adjust_type===filters.adjustType)&&
  (!filters.enabled||(filters.enabled==='ON'?row.enabled:!row.enabled))
))
const bonusCount=computed(()=>categories.value.filter(row=>row.adjust_type==='BONUS'&&row.enabled).length)
const deductionCount=computed(()=>categories.value.filter(row=>row.adjust_type==='DEDUCTION'&&row.enabled).length)

async function load(){loading.value=true;try{categories.value=(await api.get<any,Envelope<Category[]>>('/evaluation/adjustment-categories')).data}finally{loading.value=false}}
function openCreate(adjustType:'BONUS'|'DEDUCTION'){
  Object.assign(form,{id:null,adjustType,name:'',description:'',suggestedPoints:null,maxPoints:null,enabled:true,sortOrder:0})
  editorOpen.value=true
}
function openEdit(row:Category){
  Object.assign(form,{id:row.id,adjustType:row.adjust_type,name:row.name,description:row.description||'',suggestedPoints:row.suggested_points,maxPoints:row.max_points,enabled:!!row.enabled,sortOrder:row.sort_order})
  editorOpen.value=true
}
async function save(){
  if(!form.name.trim())return ElMessage.warning('请填写类别名称')
  const body:any={adjustType:form.adjustType,name:form.name.trim(),description:form.description,suggestedPoints:form.suggestedPoints,maxPoints:form.maxPoints,enabled:form.enabled,sortOrder:form.sortOrder}
  saving.value=true
  try{
    if(form.id)await api.put(`/evaluation/adjustment-categories/${form.id}`,body)
    else await api.post('/evaluation/adjustment-categories',body)
    ElMessage.success(form.id?'类别已保存':'类别已新增')
    editorOpen.value=false
    await load()
  }finally{saving.value=false}
}
async function remove(row:Category){
  await ElMessageBox.confirm(`删除“${row.name}”？已被任务或申报引用时只能停用，不能删除。`,'删除加减分类别',{type:'warning',confirmButtonText:'删除',cancelButtonText:'取消'})
  await api.delete(`/evaluation/adjustment-categories/${row.id}`)
  ElMessage.success('类别已删除')
  await load()
}
onMounted(load)
</script>

<template>
<div class="evaluation-module-page" v-loading="loading">
  <header class="evaluation-page-head">
    <div>
      <span class="eyebrow">综合评价 · 配置</span>
      <h1>加减分类别与规则</h1>
      <p>这里只定义一次：类别名称、说明、建议分值与单项上限。发起加减分任务时从这些类别里挑选，评定与登记页只负责执行。</p>
    </div>
    <div class="evaluation-head-actions">
      <el-button @click="openCreate('BONUS')">新建加分类别</el-button>
      <el-button type="primary" @click="openCreate('DEDUCTION')">新建减分类别</el-button>
    </div>
  </header>

  <section class="evaluation-summary-grid">
    <article class="evaluation-summary-card blue"><span class="summary-icon"><el-icon><Document/></el-icon></span><div><small>类别总数</small><strong>{{categories.length}}</strong></div></article>
    <article class="evaluation-summary-card green"><span class="summary-icon"><el-icon><CircleCheck/></el-icon></span><div><small>启用加分</small><strong>{{bonusCount}}</strong></div></article>
    <article class="evaluation-summary-card amber"><span class="summary-icon"><el-icon><Warning/></el-icon></span><div><small>启用减分</small><strong>{{deductionCount}}</strong></div></article>
    <article class="evaluation-summary-card violet"><span class="summary-icon"><el-icon><Sort/></el-icon></span><div><small>已停用</small><strong>{{categories.length-bonusCount-deductionCount}}</strong></div></article>
  </section>

  <section class="evaluation-workspace">
    <div class="evaluation-workspace-head">
      <div><h2>类别清单</h2><p>停用后不能再被新任务选用，已产生的申报与计分不受影响。</p></div>
      <div class="evaluation-head-actions">
        <el-select v-model="filters.adjustType" clearable filterable placeholder="全部类型" style="width:130px"><el-option label="加分" value="BONUS"/><el-option label="减分" value="DEDUCTION"/></el-select>
        <el-select v-model="filters.enabled" clearable filterable placeholder="全部状态" style="width:130px"><el-option label="启用" value="ON"/><el-option label="停用" value="OFF"/></el-select>
      </div>
    </div>
    <el-table :data="rows" empty-text="暂无加减分类别，先新建一个类别">
      <el-table-column label="类别" min-width="200"><template #default="s"><strong>{{s.row.name}}</strong><div class="evaluation-muted">{{s.row.description||'未填写说明'}}</div></template></el-table-column>
      <el-table-column label="类型" width="90"><template #default="s"><el-tag :type="s.row.adjust_type==='BONUS'?'success':'danger'" effect="plain">{{s.row.adjust_type==='BONUS'?'加分':'减分'}}</el-tag></template></el-table-column>
      <el-table-column label="建议分值" width="110"><template #default="s">{{s.row.suggested_points??'—'}}</template></el-table-column>
      <el-table-column label="单项上限" width="110"><template #default="s">{{s.row.max_points??'未设置'}}</template></el-table-column>
      <el-table-column prop="sort_order" label="排序" width="80"/>
      <el-table-column label="状态" width="90"><template #default="s"><el-tag :type="s.row.enabled?'success':'info'" effect="plain">{{s.row.enabled?'启用':'停用'}}</el-tag></template></el-table-column>
      <el-table-column label="操作" width="130" fixed="right"><template #default="s"><el-button link type="primary" @click="openEdit(s.row)">编辑</el-button><el-button link type="danger" @click="remove(s.row)">删除</el-button></template></el-table-column>
    </el-table>
  </section>

  <el-drawer v-model="editorOpen" :title="form.id?'编辑加减分类别':'新建加减分类别'" size="min(560px,96vw)">
    <el-form label-position="top">
      <el-form-item label="类型" required><el-radio-group v-model="form.adjustType"><el-radio-button value="BONUS">加分</el-radio-button><el-radio-button value="DEDUCTION">减分</el-radio-button></el-radio-group></el-form-item>
      <el-form-item label="类别名称" required><el-input v-model="form.name" maxlength="64" show-word-limit placeholder="例如：突出贡献"/></el-form-item>
      <el-form-item label="说明"><el-input v-model="form.description" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="说明什么情况适用该类别"/></el-form-item>
      <div class="category-number-row">
        <el-form-item label="建议分值"><el-input-number v-model="form.suggestedPoints" :min="0" :max="100" :precision="2"/></el-form-item>
        <el-form-item label="单项上限"><el-input-number v-model="form.maxPoints" :min="0" :max="100" :precision="2"/></el-form-item>
        <el-form-item label="排序"><el-input-number v-model="form.sortOrder" :min="0" :max="999"/></el-form-item>
      </div>
      <el-form-item label="启用"><el-switch v-model="form.enabled"/><span class="evaluation-muted">停用后不能被新任务选用</span></el-form-item>
    </el-form>
    <template #footer><el-button @click="editorOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存类别</el-button></template>
  </el-drawer>
</div>
</template>

<style scoped>
.category-number-row{display:flex;gap:12px;flex-wrap:wrap}
</style>
