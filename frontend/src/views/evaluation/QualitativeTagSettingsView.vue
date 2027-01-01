<script setup lang="ts">
import {computed,onMounted,reactive,ref} from 'vue'
import {ElMessage} from 'element-plus'
import {api,type Envelope} from '@/api'
import {qualitativeTagLimit,qualitativeTagCatalogRequest} from '@/evaluation/qualitative'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import ErrorState from '@/components/evaluation/ErrorState.vue'
import '@/styles/evaluation-center.css'

/** 定性评价画像标签维护：走 evaluation:manage 专用接口，数据落 dictionary_item（方案 §7）。 */
interface TagItem{id:number;kind:'POSITIVE'|'NEGATIVE';label:string;sortOrder:number;enabled:boolean}

const rows=ref<TagItem[]>([])
const loading=ref(false),saving=ref(false),loadError=ref('')
const dialogOpen=ref(false),editingId=ref<number|null>(null)
const form=reactive<{kind:'POSITIVE'|'NEGATIVE';label:string;sortOrder:number;enabled:boolean}>({kind:'POSITIVE',label:'',sortOrder:0,enabled:true})
const groups=computed(()=>[
  {kind:'POSITIVE' as const,title:'正向标签',description:'用于画像里的绿色标签，例如“主动担当”“服务意识强”。'},
  {kind:'NEGATIVE' as const,title:'反向标签',description:'用于画像里的橙色标签，例如“安全规范待加强”。'}
])
const counts=computed(()=>({POSITIVE:rows.value.filter(x=>x.kind==='POSITIVE').length,NEGATIVE:rows.value.filter(x=>x.kind==='NEGATIVE').length}))

async function load(){
  loading.value=true;loadError.value=''
  try{
    const request=qualitativeTagCatalogRequest(true)
    rows.value=(await api.get<any,Envelope<TagItem[]>>(request.url,{params:request.params})).data
  }catch(error:any){loadError.value=error?.response?.data?.message||'标签加载失败'}
  finally{loading.value=false}
}

function openCreate(kind:'POSITIVE'|'NEGATIVE'){
  editingId.value=null
  Object.assign(form,{kind,label:'',sortOrder:rows.value.filter(x=>x.kind===kind).length*10,enabled:true})
  dialogOpen.value=true
}

function openEdit(row:TagItem){
  editingId.value=row.id
  Object.assign(form,{kind:row.kind,label:row.label,sortOrder:row.sortOrder,enabled:row.enabled})
  dialogOpen.value=true
}

async function save(){
  const label=form.label.trim()
  if(!label)return ElMessage.warning('请填写标签名称')
  saving.value=true
  try{
    if(editingId.value)await api.put(`/evaluation/qualitative/tags/${editingId.value}`,{label,sortOrder:form.sortOrder,enabled:form.enabled})
    else await api.post('/evaluation/qualitative/tags',{kind:form.kind,label,sortOrder:form.sortOrder,enabled:form.enabled})
    ElMessage.success(editingId.value?'标签已更新':'标签已新增')
    dialogOpen.value=false;await load()
  }finally{saving.value=false}
}

async function changeStatus(row:TagItem){
  try{
    await api.put(`/evaluation/qualitative/tags/${row.id}`,{label:row.label,sortOrder:row.sortOrder,enabled:row.enabled})
    ElMessage.success(row.enabled?'标签已启用':'标签已停用')
    await load()
  }catch{row.enabled=!row.enabled}
}

onMounted(load)
</script>

<template>
  <div class="ev-page" v-loading="loading">
    <PageHeader eyebrow="综合评价 · 配置" title="定性评价标签" description="维护评分人可选的正向、反向画像标签。标签只进个人画像展示，不计分、不影响综合分与绩效分档；单个评分人正向、反向各最多选 5 个。">
      <template #actions>
        <el-button @click="load">刷新</el-button>
        <el-button type="primary" @click="openCreate('POSITIVE')">新增正向标签</el-button>
        <el-button @click="openCreate('NEGATIVE')">新增反向标签</el-button>
      </template>
    </PageHeader>

    <ErrorState v-if="loadError" :message="loadError" @retry="load"/>

    <SectionCard v-for="group in groups" :key="group.kind" :title="`${group.title}（${counts[group.kind]}）`" :description="group.description">
      <el-table :data="rows.filter(x=>x.kind===group.kind)" stripe empty-text="该方向还没有标签">
        <el-table-column prop="label" label="标签名称" min-width="220"/>
        <el-table-column prop="sortOrder" label="排序" width="100" align="center"/>
        <el-table-column label="状态" width="130" align="center">
          <template #default="{row}"><el-switch v-model="row.enabled" inline-prompt active-text="启用" inactive-text="停用" @change="changeStatus(row)"/></template>
        </el-table-column>
        <el-table-column label="操作" width="100" align="right">
          <template #default="{row}"><el-button link type="primary" @click="openEdit(row)">编辑</el-button></template>
        </el-table-column>
      </el-table>
      <p class="tag-hint">评分人一次最多可选 {{qualitativeTagLimit}} 个正向标签与 {{qualitativeTagLimit}} 个反向标签；停用后不再出现在评分页，历史标签仍保留在画像里。</p>
    </SectionCard>

    <el-dialog v-model="dialogOpen" :title="editingId?'编辑标签':'新增标签'" width="480px" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="方向">
          <el-input :model-value="form.kind==='POSITIVE'?'正向标签':'反向标签'" disabled/>
        </el-form-item>
        <el-form-item label="标签名称（评分人看到的内容）" required>
          <el-input v-model="form.label" maxlength="64" show-word-limit placeholder="例如 主动担当"/>
        </el-form-item>
        <el-form-item label="排序值">
          <el-input-number v-model="form.sortOrder" :min="-9999" :max="9999"/>
        </el-form-item>
      </el-form>
      <template #footer><el-button @click="dialogOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="save">保存</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.tag-hint{margin:12px 0 0;color:var(--ev-text-muted);font-size:13px}
</style>
