<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {validPerformanceRatios} from '@/evaluation/performance'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import ErrorState from '@/components/evaluation/ErrorState.vue'
import '@/styles/evaluation-center.css'

/** 绩效等级比例配置：按周期类型各一套全局默认，并允许按批次覆盖；只影响之后新建的结算组。 */
type PeriodType='MONTH'|'QUARTER'
interface RatioRow{period_type:PeriodType;ratio_a:number;ratio_b:number;ratio_c:number;source?:string;talent_batch_id?:number;batch_name?:string;updated_at?:string}
interface Overview{defaults:RatioRow[];overrides:RatioRow[]}

const tabs:{key:PeriodType;label:string}[]=[{key:'MONTH',label:'月度'},{key:'QUARTER',label:'季度'}]
const active=ref<PeriodType>('MONTH')
const overview=ref<Overview>({defaults:[],overrides:[]})
const batches=ref<Array<{id:number;name:string}>>([])
const loading=ref(false),saving=ref(false),loadError=ref('')
const globalForm=reactive({a:20,b:70,c:10})
const dialogOpen=ref(false)
const editForm=reactive<{batchId:number|null;a:number;b:number;c:number}>({batchId:null,a:20,b:70,c:10})

const sourceText:Record<string,string>={BATCH:'批次覆盖',CONFIG:'全局默认',DEFAULT:'内置兜底'}
const currentDefault=computed(()=>overview.value.defaults.find(x=>x.period_type===active.value))
const currentOverrides=computed(()=>overview.value.overrides.filter(x=>x.period_type===active.value))
const total=computed(()=>Math.round((Number(globalForm.a)+Number(globalForm.b)+Number(globalForm.c))*100)/100)
/** 已被覆盖的批次不能再建一行，避免出现同批次两套比例。 */
const availableBatches=computed(()=>batches.value.filter(b=>!currentOverrides.value.some(x=>x.talent_batch_id===b.id)))

function syncForm(){
  const row=currentDefault.value
  if(row)Object.assign(globalForm,{a:Number(row.ratio_a),b:Number(row.ratio_b),c:Number(row.ratio_c)})
}
async function load(){
  loading.value=true;loadError.value=''
  try{
    const [data,batchResponse]=await Promise.all([api.get<any,Envelope<Overview>>('/evaluation/performance/ratios'),api.get<any,Envelope<Array<{id:number;name:string}>>>('/batches')])
    overview.value=data.data;batches.value=batchResponse.data;syncForm()
  }catch(error:any){loadError.value=error?.response?.data?.message||'绩效比例配置加载失败'}
  finally{loading.value=false}
}
watch(active,syncForm)

function valid(a:number,b:number,c:number){return validPerformanceRatios([a,b,c])}

async function saveGlobal(){
  if(!valid(globalForm.a,globalForm.b,globalForm.c))return ElMessage.warning('A/B/C 比例须为 0 至 100、最多两位小数，且合计为 100%')
  saving.value=true
  try{
    await api.put('/evaluation/performance/ratios',{periodType:active.value,batchId:null,ratioA:globalForm.a,ratioB:globalForm.b,ratioC:globalForm.c})
    ElMessage.success('已保存默认比例')
    await load()
  }finally{saving.value=false}
}

function openOverride(row?:RatioRow){
  if(row)Object.assign(editForm,{batchId:row.talent_batch_id!,a:Number(row.ratio_a),b:Number(row.ratio_b),c:Number(row.ratio_c)})
  else Object.assign(editForm,{batchId:availableBatches.value[0]?.id??null,a:globalForm.a,b:globalForm.b,c:globalForm.c})
  if(!editForm.batchId&&!row)return ElMessage.warning('所有培养批次都已单独配置，无需再新增')
  dialogOpen.value=true
}

async function saveOverride(){
  if(!editForm.batchId)return ElMessage.warning('请选择培养批次')
  if(!valid(editForm.a,editForm.b,editForm.c))return ElMessage.warning('A/B/C 比例须为 0 至 100、最多两位小数，且合计为 100%')
  saving.value=true
  try{
    await api.put('/evaluation/performance/ratios',{periodType:active.value,batchId:editForm.batchId,ratioA:editForm.a,ratioB:editForm.b,ratioC:editForm.c})
    ElMessage.success('已保存批次比例');dialogOpen.value=false;await load()
  }finally{saving.value=false}
}

async function removeOverride(row:RatioRow){
  await ElMessageBox.confirm(`删除后「${row.batch_name}」将回到${tabs.find(t=>t.key===active.value)?.label}默认比例，已发布期间不受影响。`,'删除批次覆盖',{type:'warning'})
  await api.delete('/evaluation/performance/ratios',{params:{periodType:active.value,batchId:row.talent_batch_id}})
  ElMessage.success('已删除批次覆盖');await load()
}

onMounted(load)
</script>

<template>
  <div class="ev-page" v-loading="loading">
    <PageHeader eyebrow="综合评价 · 配置" title="绩效等级比例" description="结果中心发布成绩时按这里的比例自动结算 A/B/C。月度、季度各有一套全局默认，个别批次可以单独覆盖；取不到配置时按 20/70/10 兜底。">
      <template #actions>
        <el-button @click="load">刷新</el-button>
        <el-button type="primary" :loading="saving" @click="saveGlobal">保存默认比例</el-button>
      </template>
    </PageHeader>

    <ErrorState v-if="loadError" :message="loadError" @retry="load"/>

    <el-tabs v-model="active" class="ratio-tabs">
      <el-tab-pane v-for="tab in tabs" :key="tab.key" :label="`${tab.label}比例`" :name="tab.key"/>
    </el-tabs>

    <SectionCard :title="`${active==='MONTH'?'月度':'季度'}默认比例`" :description="`所有未单独配置的批次都按这一套结算，当前来源：${sourceText[currentDefault?.source||'DEFAULT']}。`">
      <div class="ratio-row">
        <label>A 档比例（%）<el-input-number v-model="globalForm.a" :min="0" :max="100" :precision="2" :step="1"/></label>
        <label>B 档比例（%）<el-input-number v-model="globalForm.b" :min="0" :max="100" :precision="2" :step="1"/></label>
        <label>C 档比例（%）<el-input-number v-model="globalForm.c" :min="0" :max="100" :precision="2" :step="1"/></label>
        <span class="ratio-total" :class="{invalid:total!==100}">合计 {{total}}%</span>
      </div>
      <p class="ratio-hint">修改只影响之后新建的结算组；已发布期间的比例与人数以发布当时的快照为准，不会回溯重算。</p>
    </SectionCard>

    <SectionCard :title="`按批次覆盖（${currentOverrides.length}）`" description="批次内人数很少时，配额取整与并列同分会让实际人数偏离比例，属正常现象。">
      <template #actions><el-button type="primary" plain @click="openOverride()">新增批次覆盖</el-button></template>
      <el-table :data="currentOverrides" stripe empty-text="该周期类型还没有批次覆盖">
        <el-table-column prop="batch_name" label="培养批次" min-width="200"/>
        <el-table-column prop="ratio_a" label="A 档（%）" width="110" align="center"/>
        <el-table-column prop="ratio_b" label="B 档（%）" width="110" align="center"/>
        <el-table-column prop="ratio_c" label="C 档（%）" width="110" align="center"/>
        <el-table-column prop="updated_at" label="最后修改时间" width="180" align="center"/>
        <el-table-column label="操作" width="150" align="right">
          <template #default="{row}">
            <el-button link type="primary" @click="openOverride(row)">编辑</el-button>
            <el-button link type="danger" @click="removeOverride(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </SectionCard>

    <el-dialog v-model="dialogOpen" :title="`${active==='MONTH'?'月度':'季度'}批次比例`" width="480px" destroy-on-close>
      <el-form label-position="top">
        <el-form-item label="培养批次" required>
          <el-select v-model="editForm.batchId" filterable placeholder="选择培养批次" style="width:100%">
            <el-option v-for="batch in batches" :key="batch.id" :label="batch.name" :value="batch.id" :disabled="availableBatches.every(x=>x.id!==batch.id)"/>
          </el-select>
        </el-form-item>
        <el-form-item label="A / B / C 比例（%）" required>
          <div class="ratio-row">
            <el-input-number v-model="editForm.a" :min="0" :max="100" :precision="2"/>
            <el-input-number v-model="editForm.b" :min="0" :max="100" :precision="2"/>
            <el-input-number v-model="editForm.c" :min="0" :max="100" :precision="2"/>
          </div>
        </el-form-item>
      </el-form>
      <template #footer><el-button @click="dialogOpen=false">取消</el-button><el-button type="primary" :loading="saving" @click="saveOverride">保存</el-button></template>
    </el-dialog>
  </div>
</template>

<style scoped>
.ratio-tabs{margin:4px 0 0}
.ratio-row{display:flex;flex-wrap:wrap;align-items:center;gap:16px}
.ratio-row label{display:flex;align-items:center;gap:8px;font-size:13px;color:var(--ev-text-muted)}
.ratio-total{font-weight:600;color:#2f7a4d}
.ratio-total.invalid{color:#c0392b}
.ratio-hint{margin:12px 0 0;color:var(--ev-text-muted);font-size:13px}
</style>
