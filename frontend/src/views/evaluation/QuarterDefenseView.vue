<script setup lang="ts">
import {computed,onMounted,reactive,ref} from 'vue'
import {useRouter} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api,type Envelope} from '@/api'
import {scoreText} from '@/evaluation/model'
import {loadEnabledBusinessUnits,loadDictionaryValues} from '@/utils/masterData'
import PageHeader from '@/components/evaluation/PageHeader.vue'
import SectionCard from '@/components/evaluation/SectionCard.vue'
import StatCard from '@/components/evaluation/StatCard.vue'
import StatusTag from '@/components/evaluation/StatusTag.vue'
import '@/styles/evaluation-center.css'
const router=useRouter()
const props=defineProps<{embedded?:boolean}>()
const rows=ref<any[]>([]),batches=ref<any[]>([]),units=ref<any[]>([]),classes=ref<any[]>([]),sessions=ref<any[]>([]),stage=ref(1)
const selectedSession=computed(()=>sessions.value.find(x=>x.stage_no===stage.value))
const stageLabels=['第一季度答辩','第二季度答辩','第三季度答辩','第四季度答辩']
const sessionOpen=ref(false),sessionForm=reactive<any>({stage:1,year:new Date().getFullYear(),quarter:1,version:0})
const filters=reactive<any>({batchId:null,businessUnitId:null,classId:null,keyword:'',status:''}),loading=ref(false),editorOpen=ref(false),historyOpen=ref(false),historyRows=ref<any[]>([])
const rowEditorOpen=ref(false),rowEditor=reactive<any>({})
const form=reactive<any>({employeeId:null,sessionId:null,score:null,comment:'',revisionOf:null}),importOpen=ref(false),importRevision=ref(false),imported=ref<any>(),fileInput=ref<HTMLInputElement>()
const labels:Record<string,string>={NOT_ENTERED:'未录入',DRAFT:'草稿',VALID:'校验通过',ERROR:'校验错误',PUBLISHED:'已发布',SUPERSEDED:'已被修订'}
const metricLabels:Record<string,string>={total:'本场人数',published:'已发布',drafts:'待发布草稿',pending:'未录入'}
const metrics=computed(()=>({total:rows.value.length,published:rows.value.filter(x=>x.status==='PUBLISHED').length,drafts:rows.value.filter(x=>['DRAFT','VALID'].includes(x.status)).length,pending:rows.value.filter(x=>x.status==='NOT_ENTERED').length}))
function query(){return {sessionId:selectedSession.value?.id,businessUnitId:filters.businessUnitId,classId:filters.classId,keyword:filters.keyword,status:filters.status}}
async function load(){if(!selectedSession.value?.id){rows.value=[];return}loading.value=true;try{rows.value=(await api.get<any,Envelope<any[]>>('/evaluation/defenses',{params:query()})).data}finally{loading.value=false}}
async function loadSessions(){rows.value=[];sessions.value=filters.batchId?(await api.get<any,Envelope<any[]>>('/evaluation/defenses/sessions',{params:{batchId:filters.batchId}})).data:[];await load()}
async function selectStage(value:number){stage.value=value;await load()}
function configure(row:any){const anchor=sessions.value.find(x=>x.period_key);let suggested=row.period_key;if(!suggested&&anchor){const [year,q]=anchor.period_key.split('-Q').map(Number);const ordinal=year*4+q-1+row.stage_no-anchor.stage_no;suggested=`${Math.floor(ordinal/4)}-Q${ordinal%4+1}`}const period=suggested?.split('-Q');Object.assign(sessionForm,{stage:row.stage_no,year:period?Number(period[0]):new Date().getFullYear(),quarter:period?Number(period[1]):row.stage_no,version:row.version});sessionOpen.value=true}
async function saveSession(){await api.put(`/evaluation/defenses/sessions/${filters.batchId}/${sessionForm.stage}`,{periodKey:`${sessionForm.year}-Q${sessionForm.quarter}`,version:sessionForm.version});ElMessage.success('季度答辩场次已设置');sessionOpen.value=false;await loadSessions()}
async function edit(row:any){if(row.configuration_error)return ElMessage.warning(row.configuration_error);const revisions=(await api.get<any,Envelope<any[]>>('/evaluation/defenses/history',{params:{employeeId:row.employee_id,sessionId:selectedSession.value.id}})).data;const current=revisions.find(x=>x.status==='PUBLISHED');Object.assign(form,{employeeId:row.employee_id,sessionId:selectedSession.value.id,employeeName:row.employee_name,stageLabel:selectedSession.value.label,periodKey:selectedSession.value.period_key,fullScore:row.full_score||100,score:row.score??null,comment:row.comment||'',revisionOf:current?.id||null});editorOpen.value=true}
async function save(){if(form.score==null)return ElMessage.warning('请填写答辩成绩');await api.post('/evaluation/defenses',form);ElMessage.success('草稿已保存');editorOpen.value=false;await load()}
async function publish(row:any){if(row.import_batch_id){imported.value=(await api.get<any,Envelope<any>>(`/evaluation/defenses/imports/${row.import_batch_id}`)).data;importOpen.value=true;return}await ElMessageBox.confirm('校验并发布该答辩成绩？已发布季度评价将生成关联修订稿。','发布答辩成绩',{confirmButtonText:'校验并发布',cancelButtonText:'取消'});await api.post(`/evaluation/defenses/${row.id}/publish`);ElMessage.success('答辩成绩已发布');await load()}
/**
 * 一键发布本场：把本场已录未发布的成绩整批校验并发布。
 * 未录入的人不阻塞（结果里列成「未录入」），已发布的人跳过；任一成绩校验不通过则整场不发布。
 */
const batchPublishing=ref(false),batchResult=reactive({open:false,title:'',summary:'',items:[] as string[]})
function showBatchResult(title:string,summary:string,items:string[]=[]){Object.assign(batchResult,{open:true,title,summary,items})}
async function publishSession(){
  if(!selectedSession.value?.id)return ElMessage.warning('请先设置并选择季度答辩场次')
  await ElMessageBox.confirm(`将校验并发布《${selectedSession.value.label}》本场全部已录入但未发布的成绩；未录入人员不阻塞发布，已发布成绩自动跳过，任一成绩校验不通过则整场都不发布。`,'一键发布本场',{type:'warning',confirmButtonText:'校验并发布',cancelButtonText:'取消'})
  batchPublishing.value=true
  try{
    const result=(await api.post<any,Envelope<any>>(`/evaluation/defenses/sessions/${selectedSession.value.id}/publish`)).data
    const notEntered:string[]=result.notEntered||[]
    showBatchResult('本场答辩成绩已发布',`已发布 ${result.published} 条，跳过 ${result.skipped} 条已发布；未录入 ${notEntered.length} 人。`,notEntered.length?[`未录入：${notEntered.join('、')}`]:[])
    await load()
  }catch(error:any){const [summary,...items]=(error?.response?.data?.message||'批量发布失败，请稍后重试').split('\n');showBatchResult('整场未发布',summary,items)}
  finally{batchPublishing.value=false}
}
async function showHistory(row:any){historyRows.value=(await api.get<any,Envelope<any[]>>('/evaluation/defenses/history',{params:{employeeId:row.employee_id,sessionId:selectedSession.value.id}})).data;historyOpen.value=true}
async function download(url:string,name:string){const response:any=await api.get(url,{params:query(),responseType:'blob'});const link=document.createElement('a');link.href=URL.createObjectURL(response);link.download=name;link.click();URL.revokeObjectURL(link.href)}
async function upload(event:Event){const file=(event.target as HTMLInputElement).files?.[0];if(!file)return;if(!selectedSession.value?.id)return ElMessage.warning('请先设置并选择季度答辩场次');const body=new FormData();body.append('file',file);loading.value=true;try{imported.value=(await api.post<any,Envelope<any>>('/evaluation/defenses/imports',body,{params:{sessionId:selectedSession.value.id,revision:importRevision.value}})).data;importOpen.value=true}finally{loading.value=false;(event.target as HTMLInputElement).value=''}}
function editImportRow(row:any){Object.assign(rowEditor,row);rowEditorOpen.value=true}
async function saveImportRow(){imported.value=(await api.put<any,Envelope<any>>(`/evaluation/defenses/imports/${imported.value.id}/rows/${rowEditor.id}`,{employee_no:rowEditor.employee_no,employee_name:rowEditor.employee_name,raw_score:rowEditor.raw_score,comment:rowEditor.comment})).data;rowEditorOpen.value=false}
async function validateImport(){imported.value=(await api.post<any,Envelope<any>>(`/evaluation/defenses/imports/${imported.value.id}/validate`)).data}
async function publishImport(){await ElMessageBox.confirm('确认发布全部校验通过的答辩成绩？','发布导入',{confirmButtonText:'发布成绩',cancelButtonText:'取消'});await api.post(`/evaluation/defenses/imports/${imported.value.id}/publish`);ElMessage.success('导入成绩已发布');importOpen.value=false;await load()}
onMounted(async()=>{const [b,u,c]=await Promise.all([api.get<any,Envelope<any[]>>('/batches'),loadEnabledBusinessUnits(),loadDictionaryValues('CLASS')]);batches.value=b.data;units.value=u;classes.value=c;filters.batchId=batches.value.find(x=>String(x.name).endsWith('届'))?.id||batches.value[0]?.id||null;await loadSessions()})
</script>
<template>
  <div class="ev-page" v-loading="loading">
    <PageHeader :eyebrow="props.embedded?undefined:'综合评价 · 执行'" :title="props.embedded?'季度答辩场次':'答辩'" :description="props.embedded?undefined:'每届仅设第一至第四季度四次答辩；成绩按场次对应季度参与季度评价。月度答辩场次独立运行，互不覆盖。'">
      <template #actions>
        <el-button v-if="!props.embedded" @click="router.push({path:'/evaluation/run/defenses',query:{period:'month'}})">月度答辩场次</el-button>
        <el-button @click="download('/evaluation/defenses/template','答辩成绩导入模板.xlsx')">下载模板</el-button>
        <el-checkbox v-model="importRevision">修订已有成绩</el-checkbox>
        <el-button type="primary" :disabled="!selectedSession?.id" @click="fileInput?.click()">导入答辩成绩</el-button>
        <el-button type="success" :disabled="!selectedSession?.id" :loading="batchPublishing" @click="publishSession">一键发布本场</el-button>
        <el-button :disabled="!selectedSession?.id" @click="download('/evaluation/defenses/export','答辩成绩.xlsx')">导出</el-button>
        <input ref="fileInput" type="file" accept=".xlsx,.xls" hidden @change="upload"/>
      </template>
    </PageHeader>
    <SectionCard title="答辩场次与成绩">
      <div class="defense-filters">
        <el-select v-model="filters.batchId" filterable placeholder="选择培养批次" aria-label="培养批次" @change="loadSessions"><el-option v-for="b in batches" :key="b.id" :label="b.name" :value="b.id"/></el-select>
        <el-select filterable v-model="stage" aria-label="答辩季度" @change="load"><el-option v-for="(label,index) in stageLabels" :key="index" :label="label" :value="index+1"/></el-select>
        <el-select v-model="filters.businessUnitId" clearable filterable placeholder="全部板块" aria-label="板块"><el-option v-for="u in units" :key="u.id" :label="u.name" :value="u.id"/></el-select>
        <el-select v-model="filters.classId" clearable filterable placeholder="全部班级" aria-label="班级"><el-option v-for="c in classes" :key="c.id" :label="c.label" :value="c.id"/></el-select>
        <el-input v-model="filters.keyword" placeholder="姓名／工号" aria-label="姓名或工号" clearable @keyup.enter="load"/>
        <el-select filterable v-model="filters.status" clearable placeholder="全部状态" aria-label="成绩状态"><el-option v-for="code in ['NOT_ENTERED','DRAFT','VALID','PUBLISHED']" :key="code" :label="labels[code]" :value="code"/></el-select>
        <el-button type="primary" @click="load">查询</el-button>
      </div>
      <div class="defense-stages"><article v-for="item in sessions" :key="item.stage_no" class="defense-stage" :class="{active:stage===item.stage_no}" @click="selectStage(item.stage_no)"><div><strong>{{item.label}}</strong><el-tag v-if="stage===item.stage_no" size="small">当前</el-tag></div><p>{{item.period_key?`对应季评：${item.period_key}`:'尚未设置对应评价季度'}}</p><el-button link type="primary" @click.stop="configure(item)">{{item.id?'调整对应季度':'设置对应季度'}}</el-button></article></div>
      <el-alert v-if="!selectedSession?.id" title="请先设置该届答辩场次对应的评价季度" description="每届固定四次答辩，可跨自然年安排；同一场次只计入一个季度。已有发布记录后，对应季度锁定，成绩仍可修订。" type="info" :closable="false"/>
      <div class="ev-stat-grid defense-summary"><StatCard v-for="(value,key) in metrics" :key="key" :label="metricLabels[key as string]||String(key)" :value="value" tone="primary"/></div>
      <el-table :data="rows" empty-text="暂无人员"><el-table-column prop="employee_no" label="工号" min-width="160"/><el-table-column prop="employee_name" label="姓名" min-width="100"/><el-table-column prop="batch_name" label="培养批次" min-width="150"/><el-table-column prop="business_unit_name" label="板块"/><el-table-column prop="class_name" label="班级"/><el-table-column prop="stage_label" label="答辩场次" min-width="130"/><el-table-column prop="period_key" label="对应季评" width="110"/><el-table-column label="成绩／满分" min-width="130"><template #default="s">{{scoreText(s.row.score)}} / {{scoreText(s.row.full_score)}}</template></el-table-column><el-table-column label="状态" width="110"><template #default="s"><StatusTag :status="s.row.status" :label="labels[s.row.status]"/></template></el-table-column><el-table-column label="来源" width="110"><template #default="s">{{s.row.id?(s.row.import_batch_id?'Excel导入':'人工录入'):'—'}}</template></el-table-column><el-table-column prop="updated_at" label="更新时间" min-width="160"/><el-table-column label="操作" min-width="190" fixed="right"><template #default="s"><el-button link @click="edit(s.row)">{{s.row.status==='PUBLISHED'?'修订':'录入／编辑'}}</el-button><el-button v-if="['DRAFT','VALID'].includes(s.row.status)" link type="primary" @click="publish(s.row)">校验发布</el-button><el-button link @click="showHistory(s.row)">历史</el-button></template></el-table-column></el-table>
    </SectionCard>
    <el-dialog v-model="sessionOpen" :title="`${stageLabels[sessionForm.stage-1]} · 对应评价季度`" width="480px"><el-alert title="按本届培养安排设置，可跨自然年" description="已有成绩发布后，对应季度将锁定；同届不同场次不能对应同一季评。" :closable="false"/><el-form label-position="top" style="margin-top:18px"><el-form-item label="评价年份"><el-input-number v-model="sessionForm.year" :min="2000" :max="2199" :precision="0"/></el-form-item><el-form-item label="评价季度"><el-select filterable v-model="sessionForm.quarter"><el-option v-for="q in 4" :key="q" :label="`第${q}季度（${(q-1)*3+1}—${q*3}月）`" :value="q"/></el-select></el-form-item></el-form><template #footer><el-button @click="sessionOpen=false">取消</el-button><el-button type="primary" @click="saveSession">保存对应关系</el-button></template></el-dialog>
    <el-drawer v-model="editorOpen" title="录入答辩最终成绩" size="min(520px,95vw)"><el-form label-position="top"><el-form-item label="员工">{{form.employeeName}}</el-form-item><el-form-item label="答辩场次">{{form.stageLabel}} · 对应季评 {{form.periodKey}}</el-form-item><el-form-item :label="`答辩成绩（满分 ${scoreText(form.fullScore)}）`"><el-input-number v-model="form.score" :min="0" :max="form.fullScore" :precision="2" :step="0.01"/></el-form-item><el-form-item label="评价意见"><el-input v-model="form.comment" type="textarea" :rows="5" maxlength="1000"/></el-form-item><el-alert v-if="form.revisionOf" title="本次保存为修订草稿，原已发布成绩保留至新版本发布。" :closable="false"/><el-button type="primary" @click="save">保存草稿</el-button></el-form></el-drawer>
    <el-dialog v-model="historyOpen" title="答辩成绩修订历史" width="min(800px,95vw)"><el-table :data="historyRows"><el-table-column prop="version" label="版本"/><el-table-column label="成绩"><template #default="s">{{scoreText(s.row.score)}}</template></el-table-column><el-table-column label="状态"><template #default="s">{{labels[s.row.status]}}</template></el-table-column><el-table-column prop="comment" label="意见"/><el-table-column prop="published_at" label="发布时间"/></el-table></el-dialog>
    <el-dialog v-model="batchResult.open" :title="batchResult.title" width="min(560px,94vw)">
      <el-alert :title="batchResult.summary" :type="batchResult.title==='整场未发布'?'warning':'success'" :closable="false" show-icon/>
      <ul v-if="batchResult.items.length" class="batch-failure-list"><li v-for="item in batchResult.items" :key="item">{{item}}</li></ul>
      <template #footer><el-button type="primary" @click="batchResult.open=false">知道了</el-button></template>
    </el-dialog>
    <el-dialog v-model="importOpen" title="答辩成绩导入校验" width="min(1000px,96vw)"><el-alert :title="`${imported?.stage_label||''} · 对应季评 ${imported?.period_key||''}；工号精确匹配，空成绩不计作零分。`" :closable="false"/><el-table :data="imported?.rows" max-height="460"><el-table-column prop="row_no" label="行号" width="65"/><el-table-column prop="employee_no" label="工号"/><el-table-column prop="employee_name" label="姓名"/><el-table-column prop="raw_score" label="原始成绩"/><el-table-column prop="error_message" label="错误原因" min-width="250"/><el-table-column label="操作"><template #default="s"><el-button v-if="imported.status==='DRAFT'" link @click="editImportRow(s.row)">修正</el-button></template></el-table-column></el-table><template #footer><el-button v-if="imported?.status==='DRAFT'" @click="validateImport">重新校验</el-button><el-button v-if="imported?.status==='DRAFT'" type="primary" :disabled="imported.rows.some((r:any)=>r.status!=='VALID')" @click="publishImport">审核发布</el-button></template></el-dialog>
    <el-dialog v-model="rowEditorOpen" title="修正导入行" width="min(520px,95vw)"><el-form label-position="top"><el-form-item label="工号"><el-input v-model="rowEditor.employee_no" maxlength="64"/></el-form-item><el-form-item label="姓名"><el-input v-model="rowEditor.employee_name" maxlength="128"/></el-form-item><el-form-item label="答辩成绩"><el-input v-model="rowEditor.raw_score" placeholder="最多两位小数，空值不代表零分"/></el-form-item><el-form-item label="评价意见"><el-input v-model="rowEditor.comment" type="textarea" maxlength="1000"/></el-form-item></el-form><template #footer><el-button type="primary" @click="saveImportRow">保存并重新校验</el-button></template></el-dialog>
  </div>
</template>
<style scoped>.defense-filters{display:flex;align-items:center;flex-wrap:nowrap;gap:10px;overflow-x:auto;padding-bottom:6px;margin-bottom:18px}.defense-filters>*{flex:0 0 140px;min-width:140px;width:140px}.defense-filters>.el-date-editor{flex-basis:150px;width:150px}.defense-filters>.el-input{flex-basis:180px;width:180px}.defense-filters>.el-button{flex:0 0 auto;min-width:0;width:auto}.defense-stages{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:12px;margin:6px 0 18px}.defense-stage{padding:16px;border:1px solid var(--ev-border);border-radius:var(--ev-radius-card);background:var(--ev-surface-muted);cursor:pointer}.defense-stage.active{border-color:var(--app-primary);background:var(--app-primary-soft);box-shadow:0 0 0 1px var(--app-primary-border) inset}.defense-stage>div{display:flex;justify-content:space-between;align-items:center;gap:8px}.defense-stage strong{font-size:var(--ev-font-body);color:var(--ev-text-strong)}.defense-stage p{font-size:var(--ev-font-hint);color:var(--ev-text-muted);margin:9px 0}.defense-summary{margin:18px 0}@media(max-width:850px){.defense-stages{grid-template-columns:repeat(2,minmax(0,1fr))}}.batch-failure-list{margin:12px 0 0;padding-left:20px;max-height:320px;overflow:auto;line-height:1.8;color:var(--ev-text-strong)}</style>
