<script setup lang="ts">
import {computed,onMounted,reactive,ref,watch} from 'vue'
import type {FormInstance,FormRules} from 'element-plus'
import {ElMessage,ElMessageBox} from 'element-plus'
import {
  Check,
  CircleCheck,
  CircleClose,
  CopyDocument,
  Delete,
  EditPen,
  Key,
  Location,
  Lock,
  MoreFilled,
  Plus,
  Refresh,
  School,
  Search,
  UserFilled,
  User as UserIcon
} from '@element-plus/icons-vue'
import {api,type Envelope} from '@/api'
import {useAuthStore} from '@/stores/auth'
import {avatarUrl,nameInitial} from '@/utils/avatar'
import {ROLE_LABELS as roleLabels,roleLabel,type Role} from '@/utils/role'

import {filterAccounts,accountFilterOptions,type AccountFilters,type AccountPersonnel} from './userFilters'
import {loadDictionaryValues,type DictionaryOption} from '@/utils/masterData'

type UserRow=AccountPersonnel&{
  id:number
  username:string
  display_name:string
  role:Role
  roles?:Role[]
  primary_role?:Role
  enabled:boolean
  must_change_password:boolean
  created_at?:string
  has_employee_profile?:boolean
  station_ids?:string
  station_manager_station_ids?:string
  area_manager_station_ids?:string
  station_manager_station_names?:string
  area_manager_station_names?:string
  class_scope_ids?:string
  class_scope_names?:string
  class_scope_count?:number
  station_names?:string
  avatar_token?:string
}
type Station={id:number;name:string;enabled?:boolean}

const auth=useAuthStore()
const canOps=computed(()=>auth.can('user:ops-role:manage'))
const superAdmin=computed(()=>auth.can('user:admin:manage'))

const rows=ref<UserRow[]>([])
const stations=ref<Station[]>([])
const loading=ref(false)
const saving=ref(false)
const deletingId=ref<number|null>(null)
const dialog=ref(false)
const scopeDialog=ref(false)
const classScopeDialog=ref(false)
const classScopeUser=ref<UserRow|null>(null)
const classScopeIds=ref<number[]>([])
const classScopeSaving=ref(false)
const classDictionary=ref<DictionaryOption[]>([])
const passwordDialog=ref(false)
const scopeUser=ref<UserRow|null>(null)
const rolesDialog=ref(false),rolesUser=ref<UserRow|null>(null)
const rolesForm=reactive<{roles:Role[];primaryRole:Role|null;stationManagerStationIds:number[];areaManagerStationIds:number[]}>({roles:[],primaryRole:null,stationManagerStationIds:[],areaManagerStationIds:[]})
const formRef=ref<FormInstance>()
const page=ref(1)
const pageSize=ref(10)
const selectedRows=ref<UserRow[]>([])
const accountBulkOpen=ref(false)
const accountBulkPreview=ref<any|null>(null)
const accountBulkPreviewing=ref(false)
const accountBulkSaving=ref(false)
const accountBulkAction=ref<'enabled'|'role'|'stationIds'>('enabled')
const accountBulkEnabled=ref<boolean|null>(null)
const accountBulkRole=ref<Role|null>(null)
const accountBulkRoleAction=ref<'GRANT'|'REVOKE'>('GRANT')
const accountBulkScopeRole=ref<Role>('STATION_MANAGER')
const accountBulkStations=ref<number[]>([])
const accountBulkSyncEmployee=ref(false)

const filters=reactive<AccountFilters>({keyword:'',role:'',enabled:'',batchId:'',businessUnitId:'',classId:'',linked:''})
const form=reactive<{username:string;displayName:string;role:Role;stationIds:number[]}>({
  username:'',
  displayName:'',
  role:'MENTOR',
  stationIds:[]
})
const scopeForm=reactive<{role:Role;stationIds:number[]}>({role:'STATION_MANAGER',stationIds:[]})
const passwordResult=reactive({title:'',password:'',description:''})

const roleDescriptions:Partial<Record<Role,string>>={
  MENTOR:'负责学员培养与任务指导',
  STATION_MANAGER:'管理指定服务站的人员与业务',
  AREA_MANAGER:'查看所辖服务站人员，或签一天及以上请假',
  TRAINING_ADMIN:'管理培训计划、课程与考试，或签一天及以上请假，审批未分配服务站员工的请假',
  ADMIN:'拥有平台级管理权限'
}
const createRoles=computed<Role[]>(()=>superAdmin.value
  ?['MENTOR','STATION_MANAGER','AREA_MANAGER','TRAINING_ADMIN','ADMIN']
  :['MENTOR','STATION_MANAGER','AREA_MANAGER','TRAINING_ADMIN']
)
const changeRoles:Role[]=['MENTOR','STATION_MANAGER','AREA_MANAGER','TRAINING_ADMIN','ADMIN','SUPER_ADMIN']
const formRules:FormRules={
  username:[
    {required:true,message:'请输入用户名',trigger:'blur'},
    {pattern:/^[A-Za-z0-9._-]+$/,message:'仅支持字母、数字、点、下划线和连字符',trigger:'blur'},
    {min:2,max:64,message:'长度应为 2–64 个字符',trigger:'blur'}
  ],
  displayName:[
    {required:true,message:'请输入姓名',trigger:'blur'},
    {min:2,max:40,message:'长度应为 2–40 个字符',trigger:'blur'}
  ],
  role:[{required:true,message:'请选择角色',trigger:'change'}],
  stationIds:[{
    validator:(_rule,value:number[],callback)=>{
      if(['STATION_MANAGER','AREA_MANAGER'].includes(form.role)&&!value.length)callback(new Error('请至少选择一个服务站'))
      else callback()
    },
    trigger:'change'
  }]
}

const stats=computed(()=>({
  total:rows.value.length,
  enabled:rows.value.filter(row=>row.enabled).length,
  admin:rows.value.filter(row=>rowRoles(row).some(role=>['ADMIN','SUPER_ADMIN','TRAINING_ADMIN'].includes(role))).length,
  pending:rows.value.filter(row=>row.must_change_password).length
}))
const filteredRows=computed(()=>filterAccounts(rows.value,filters))
const batchOptions=computed(()=>accountFilterOptions(rows.value,'batch_id','batch_name'))
const businessUnitOptions=computed(()=>accountFilterOptions(rows.value,'business_unit_id','business_unit_name'))
const classOptions=computed(()=>accountFilterOptions(rows.value,'class_id','class_name'))
const pagedRows=computed(()=>filteredRows.value.slice((page.value-1)*pageSize.value,page.value*pageSize.value))
const hasFilters=computed(()=>Object.values(filters).some(Boolean))

watch(filters,()=>{page.value=1})
watch([accountBulkEnabled,accountBulkRole,accountBulkRoleAction,accountBulkScopeRole,accountBulkStations,accountBulkSyncEmployee,selectedRows],()=>{accountBulkPreview.value=null},{deep:true,flush:'sync'})
watch(()=>scopeForm.role,role=>{if(scopeUser.value)scopeForm.stationIds=stationIds(scopeUser.value,role)})
watch(()=>rolesForm.roles,roles=>{
  if(rolesForm.primaryRole&&!roles.includes(rolesForm.primaryRole))rolesForm.primaryRole=roles[0]??null
})
watch(()=>form.role,role=>{
  if(!['STATION_MANAGER','AREA_MANAGER'].includes(role))form.stationIds=[]
  formRef.value?.clearValidate('stationIds')
})

async function load(){
  loading.value=true
  try{
    const userRequest=api.get<any,Envelope<UserRow[]>>('/users')
    const stationRequest=(canOps.value||superAdmin.value)
      ?api.get<any,Envelope<Station[]>>('/stations')
      :Promise.resolve(null)
    const [userResponse,stationResponse]=await Promise.all([userRequest,stationRequest])
    rows.value=userResponse.data
    if(stationResponse)stations.value=stationResponse.data.filter(station=>station.enabled!==false)
    const maxPage=Math.max(1,Math.ceil(filteredRows.value.length/pageSize.value))
    if(page.value>maxPage)page.value=maxPage
  }finally{
    loading.value=false
  }
}

function resetFilters(){
  Object.assign(filters,{keyword:'',role:'',enabled:'',batchId:'',businessUnitId:'',classId:'',linked:''})
}

function selectFilteredAccounts(){
  selectedRows.value=[...filteredRows.value]
}

function clearAccountSelection(){selectedRows.value=[]}

function openAccountBulk(action:'enabled'|'role'|'stationIds'){
  if(!selectedRows.value.length)return ElMessage.warning('请先选择账号')
  accountBulkAction.value=action
  accountBulkEnabled.value=null
  accountBulkRole.value=null
  accountBulkRoleAction.value='GRANT'
  accountBulkScopeRole.value='STATION_MANAGER'
  accountBulkStations.value=[]
  accountBulkSyncEmployee.value=false
  accountBulkPreview.value=null
  accountBulkOpen.value=true
}

function accountBulkChanges(){
  if(accountBulkAction.value==='enabled')return {enabled:accountBulkEnabled.value}
  if(accountBulkAction.value==='role')return {role:accountBulkRole.value,roleAction:accountBulkRoleAction.value,...(accountBulkRoleAction.value==='GRANT'&&['STATION_MANAGER','AREA_MANAGER'].includes(accountBulkRole.value||'')?{stationIds:accountBulkStations.value}:{})}
  return {scopeRole:accountBulkScopeRole.value,stationIds:accountBulkStations.value}
}

async function previewAccountBulk(){
  const changes=accountBulkChanges()
  if(accountBulkAction.value==='enabled'&&accountBulkEnabled.value===null)return ElMessage.warning('请选择账号状态')
  if(accountBulkAction.value==='role'&&!accountBulkRole.value)return ElMessage.warning('请选择目标角色')
  if(accountBulkAction.value==='stationIds'&&!accountBulkStations.value.length)return ElMessage.warning('请选择服务站范围')
  accountBulkPreviewing.value=true
  try{
    const response=await api.post<any,Envelope<any>>('/users/bulk/preview',{
      selection:{mode:'IDS',ids:selectedRows.value.map(row=>row.id),excludedIds:[]},
      changes,
      syncLinkedEmployeeStatus:accountBulkSyncEmployee.value
    })
    accountBulkPreview.value=response.data
  }finally{accountBulkPreviewing.value=false}
}

async function executeAccountBulk(){
  if(!accountBulkPreview.value)return previewAccountBulk()
  accountBulkSaving.value=true
  try{
    const response=await api.post<any,Envelope<any>>('/users/bulk/execute',{
      selection:{mode:'IDS',ids:selectedRows.value.map(row=>row.id),excludedIds:[]},
      changes:accountBulkChanges(),
      syncLinkedEmployeeStatus:accountBulkSyncEmployee.value,
      expectedCount:accountBulkPreview.value.matched,
      selectionHash:accountBulkPreview.value.selectionHash,
      requestId:crypto.randomUUID?.()||`${Date.now()}-${Math.random()}`
    })
    ElMessage.success(`已完成批量操作，共更新 ${response.data.changed} 个账号`)
    accountBulkOpen.value=false
    selectedRows.value=[]
    await load()
  }finally{accountBulkSaving.value=false}
}

function openCreate(){
  Object.assign(form,{username:'',displayName:'',role:'MENTOR',stationIds:[]})
  dialog.value=true
  requestAnimationFrame(()=>formRef.value?.clearValidate())
}

function showTemporaryPassword(title:string,password:string,description:string){
  Object.assign(passwordResult,{title,password,description})
  passwordDialog.value=true
}

async function create(){
  if(!await formRef.value?.validate().catch(()=>false))return
  saving.value=true
  try{
    const response=await api.post<any,Envelope<{temporaryPassword:string}>>('/users',{
      ...form,
      username:form.username.trim(),
      displayName:form.displayName.trim()
    })
    dialog.value=false
    showTemporaryPassword(
      '账号创建成功',
      response.data.temporaryPassword,
      `请将临时密码安全地发送给 ${form.displayName.trim()}。首次登录后系统会要求修改密码。`
    )
    await load()
  }finally{
    saving.value=false
  }
}

async function resetPassword(row:UserRow){
  await ElMessageBox.confirm(
    `重置后，${row.display_name} 的当前登录状态将失效，并需要使用新临时密码登录。`,
    '确认重置密码？',
    {confirmButtonText:'确认重置',cancelButtonText:'取消',type:'warning'}
  )
  const response=await api.post<any,Envelope<{temporaryPassword:string}>>(`/users/${row.id}/reset-password`)
  showTemporaryPassword(
    '密码重置成功',
    response.data.temporaryPassword,
    `请将新密码安全地发送给 ${row.display_name}。首次登录后必须修改密码，此密码关闭后将不再显示。`
  )
  await load()
}

async function copyTemporaryPassword(){
  try{
    if(navigator.clipboard?.writeText)await navigator.clipboard.writeText(passwordResult.password)
    else{
      const input=document.createElement('textarea')
      input.value=passwordResult.password
      input.style.position='fixed'
      input.style.opacity='0'
      document.body.appendChild(input)
      input.select()
      document.execCommand('copy')
      document.body.removeChild(input)
    }
    ElMessage.success('临时密码已复制')
  }catch{
    ElMessage.error('复制失败，请手动复制')
  }
}

async function toggle(row:UserRow){
  const enabling=!row.enabled
  await ElMessageBox.confirm(
    enabling
      ?`启用后，${row.display_name} 将可以重新登录平台。`
      :`停用后，${row.display_name} 将立即无法登录平台。已有登录状态也会失效。`,
    `确认${enabling?'启用':'停用'}该账号？`,
    {
      confirmButtonText:enabling?'确认启用':'确认停用',
      cancelButtonText:'取消',
      type:enabling?'info':'warning'
    }
  )
  await api.put(`/users/${row.id}/enabled`,{enabled:enabling})
  ElMessage.success(`账号已${enabling?'启用':'停用'}`)
  await load()
}

function rowRoles(row:UserRow):Role[]{
  const list=row.roles?.length?row.roles:[row.role]
  return [...new Set(list)] as Role[]
}
function primaryRoleOf(row:UserRow):Role{
  return row.primary_role||rowRoles(row)[0]||row.role
}
function roleSummary(row:UserRow){
  return rowRoles(row).map(role=>roleLabels[role]).join('、')
}
function assignableRoles(row:UserRow|null):Role[]{
  return row?.has_employee_profile?['EMPLOYEE',...changeRoles]:[...changeRoles]
}
function openRoles(row:UserRow,addEmployee=false){
  const current=rowRoles(row)
  const roles=addEmployee&&!current.includes('EMPLOYEE')?['EMPLOYEE' as Role,...current]:current
  rolesUser.value=row
  rolesForm.roles=roles
  rolesForm.primaryRole=primaryRoleOf(row)
  if(!roles.includes(rolesForm.primaryRole))rolesForm.primaryRole=roles[0]??null
  rolesForm.stationManagerStationIds=stationIds(row,'STATION_MANAGER')
  rolesForm.areaManagerStationIds=stationIds(row,'AREA_MANAGER')
  rolesDialog.value=true
}
async function saveRoles(){
  if(!rolesUser.value)return
  if(!rolesForm.roles.length)return ElMessage.warning('请至少选择一个角色')
  if(!rolesForm.primaryRole||!rolesForm.roles.includes(rolesForm.primaryRole))return ElMessage.warning('请选择已分配角色中的主身份')
  if(rolesForm.roles.includes('STATION_MANAGER')&&!rolesForm.stationManagerStationIds.length)return ElMessage.warning('请选择站长负责的服务站')
  if(rolesForm.roles.includes('AREA_MANAGER')&&!rolesForm.areaManagerStationIds.length)return ElMessage.warning('请选择区域经理负责的服务站')
  saving.value=true
  try{
    await api.put(`/users/${rolesUser.value.id}/roles`,{
      roles:rolesForm.roles,
      primaryRole:rolesForm.primaryRole,
      stationManagerStationIds:rolesForm.stationManagerStationIds,
      areaManagerStationIds:rolesForm.areaManagerStationIds
    })
    rolesDialog.value=false
    ElMessage.success('角色与主身份已更新，该账号原有登录状态将失效')
    await load()
  }finally{saving.value=false}
}

async function changeDisplayName(row:UserRow){
  const {value}=await ElMessageBox.prompt(
    '姓名会同步显示在平台各业务模块中。',
    '修改姓名',
    {
      inputValue:row.display_name,
      inputPattern:/^\S(?:.*\S)?$/,
      inputErrorMessage:'请输入有效姓名',
      confirmButtonText:'保存',
      cancelButtonText:'取消'
    }
  )
  const displayName=value.trim()
  if(displayName===row.display_name)return
  await api.put(`/users/${row.id}/display-name`,{displayName})
  ElMessage.success('姓名已更新')
  if(row.id===auth.user?.id)await auth.refresh()
  await load()
}

async function changeUsername(row:UserRow){
  const {value}=await ElMessageBox.prompt(
    '仅支持字母、数字、点、下划线和连字符。修改后原登录状态会失效。',
    '修改用户名',
    {
      inputValue:row.username,
      inputPattern:/^[A-Za-z0-9._-]{2,64}$/,
      inputErrorMessage:'请输入 2–64 位合法用户名',
      confirmButtonText:'保存',
      cancelButtonText:'取消'
    }
  )
  const username=value.trim()
  if(username===row.username)return
  await api.put(`/users/${row.id}/username`,{username})
  ElMessage.success('用户名已更新')
  await load()
}

function stationIds(row:UserRow,role:Role){
  const value=role==='AREA_MANAGER'?row.area_manager_station_ids:row.station_manager_station_ids
  return String(value||'').split(',').filter(Boolean).map(value=>Number(value))
}

function openScope(row:UserRow){
  scopeUser.value=row
  scopeForm.role=rowRoles(row).includes('STATION_MANAGER')?'STATION_MANAGER':'AREA_MANAGER'
  scopeForm.stationIds=stationIds(row,scopeForm.role)
  scopeDialog.value=true
}

async function saveScope(){
  if(!scopeUser.value)return
  if(!scopeForm.stationIds.length){
    ElMessage.warning('请至少选择一个服务站')
    return
  }
  saving.value=true
  try{
    await api.put(`/users/${scopeUser.value.id}/stations`,{role:scopeForm.role,stationIds:scopeForm.stationIds})
    ElMessage.success('服务站范围已更新')
    scopeDialog.value=false
    await load()
  }finally{
    saving.value=false
  }
}

async function openClassScope(row:UserRow){
  classScopeUser.value=row
  classScopeIds.value=String(row.class_scope_ids||'').split(',').filter(Boolean).map(value=>Number(value))
  classScopeDialog.value=true
  if(!classDictionary.value.length){
    try{classDictionary.value=(await loadDictionaryValues('CLASS')).filter(item=>item.enabled!==false)}catch{classDictionary.value=[]}
  }
}

async function saveClassScope(clear=false){
  if(!classScopeUser.value)return
  const ids=clear?[]:classScopeIds.value
  classScopeSaving.value=true
  try{
    await api.put(`/users/${classScopeUser.value.id}/class-scope`,{classIds:ids})
    ElMessage.success(ids.length?'带班班级已更新':'带班班级已清空')
    classScopeDialog.value=false
    await load()
  }finally{
    classScopeSaving.value=false
  }
}

async function handleMore(command:string,row:UserRow){
  if(command==='displayName')await changeDisplayName(row)
  if(command==='username')await changeUsername(row)
  if(command==='scope')openScope(row)
  if(command==='classScope')await openClassScope(row)
  if(command==='toggle')await toggle(row)
  if(command==='delete')await deleteAccount(row)
}

async function deleteAccount(row:UserRow){
  if(deletingId.value!==null)return
  try{
    await ElMessageBox.prompt(
      `将永久删除 ${row.display_name}（${row.username}）${row.has_employee_profile?'的账号、员工档案及个人培养记录':'的账号'}，无法撤销。请输入账号 ${row.username} 确认。`,
      '删除账号',
      {type:'warning',confirmButtonText:'永久删除',cancelButtonText:'取消',inputValidator:value=>value===row.username||'请输入完整账号确认删除'}
    )
  }catch{return}
  deletingId.value=row.id
  try{
    await api.delete(`/users/${row.id}`)
    selectedRows.value=selectedRows.value.filter(item=>item.id!==row.id)
    ElMessage.success(row.has_employee_profile?'账号、员工档案及个人培养记录已删除':'账号已删除')
    await load()
  }finally{deletingId.value=null}
}

function canOperate(row:UserRow){
  return rowRoles(row).every(role=>role==='EMPLOYEE'?auth.can('user:employee:manage'):['ADMIN','SUPER_ADMIN'].includes(role)?superAdmin.value:canOps.value)
}
function canSetScope(row:UserRow){return canOperate(row)&&rowRoles(row).some(role=>['STATION_MANAGER','AREA_MANAGER'].includes(role))}
function canSetClassScope(row:UserRow){return canOperate(row)&&rowRoles(row).includes('TRAINING_ADMIN')}
function canChangeRole(row:UserRow){
  return superAdmin.value&&row.id!==auth.user?.id
}
function canChangeUsername(row:UserRow){
  return superAdmin.value&&!rowRoles(row).includes('SUPER_ADMIN')
}
function needsEmployeeRoleRepair(row:UserRow){
  return superAdmin.value&&row.id!==auth.user?.id&&row.has_employee_profile&&!rowRoles(row).includes('EMPLOYEE')
}
function hasMoreActions(row:UserRow){
  return superAdmin.value
    || canSetScope(row)
    || canSetClassScope(row)
    || (canOperate(row)&&row.id!==auth.user?.id)
}
function initials(name:string){
  return nameInitial(name)
}
function formatDate(value?:string){
  if(!value)return '-'
  return value.replace('T',' ').slice(0,16)
}

onMounted(load)
</script>

<template>
  <div class="account-page">
    <section class="hero">
      <div>

        <h1>账号管理</h1>

      </div>
      <div class="hero-actions">
        <el-button v-if="canOps" @click="$router.push('/station-responsibilities')">站长与区域经理管理</el-button>
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button v-if="canOps||superAdmin" type="primary" :icon="Plus" @click="openCreate">创建账号</el-button>
      </div>
    </section>

    <section class="metrics" aria-label="账号概览">
      <div class="metric-card">
        <div class="metric-icon total"><UserFilled/></div>
        <div><span>账号总数</span><strong>{{stats.total}}</strong></div>
      </div>
      <div class="metric-card">
        <div class="metric-icon active"><CircleCheck/></div>
        <div><span>正常启用</span><strong>{{stats.enabled}}</strong></div>
      </div>
      <div class="metric-card">
        <div class="metric-icon admin"><Lock/></div>
        <div><span>管理角色</span><strong>{{stats.admin}}</strong></div>
      </div>
      <div class="metric-card">
        <div class="metric-icon pending"><Key/></div>
        <div><span>待修改密码</span><strong>{{stats.pending}}</strong></div>
      </div>
    </section>

    <section class="content-card">
      <div class="card-heading">
        <div>
          <h2>账号列表</h2>
          <span>共 {{filteredRows.length}} 个{{hasFilters?'符合条件的':''}}账号</span>
        </div>
        <div class="filters">
          <el-input
            v-model="filters.keyword"
            class="search-input"
            clearable
            :prefix-icon="Search"
            placeholder="搜索姓名、工号、用户名或人员归属"
          />
          <el-select v-model="filters.role" clearable filterable placeholder="全部角色">
            <el-option v-for="(label,role) in roleLabels" :key="role" :label="label" :value="role"/>
          </el-select>
          <el-select v-model="filters.enabled" clearable filterable placeholder="全部状态">
            <el-option label="正常启用" value="enabled"/>
            <el-option label="已停用" value="disabled"/>
          </el-select>
          <el-select v-model="filters.batchId" clearable filterable placeholder="全部批次"><el-option v-for="item in batchOptions" :key="item.id" :value="item.id" :label="item.label"/></el-select>
          <el-select v-model="filters.businessUnitId" clearable filterable placeholder="全部板块"><el-option v-for="item in businessUnitOptions" :key="item.id" :value="item.id" :label="item.label"/></el-select>
          <el-select v-model="filters.classId" clearable filterable placeholder="全部班级"><el-option v-for="item in classOptions" :key="item.id" :value="item.id" :label="item.label"/></el-select>
          <el-select v-model="filters.linked" clearable filterable placeholder="全部关联状态"><el-option label="已关联人员台账" value="linked"/><el-option label="未关联人员台账" value="unlinked"/></el-select>
          <el-button v-if="hasFilters" @click="resetFilters">重置</el-button>
        </div>
      </div>

      <div v-if="selectedRows.length" class="account-selection-bar">
        <span>已选择 <strong>{{selectedRows.length}}</strong> 个账号</span>
        <el-button size="small" text @click="selectFilteredAccounts">全选当前筛选</el-button>
        <el-button size="small" type="primary" @click="openAccountBulk('enabled')">批量启停</el-button>
        <el-button v-if="superAdmin" size="small" @click="openAccountBulk('role')">批量授予或撤销身份</el-button>
        <el-button v-if="canOps||superAdmin" size="small" @click="openAccountBulk('stationIds')">批量设服务站</el-button>
        <el-button size="small" text @click="clearAccountSelection">取消选择</el-button>
      </div>

      <el-table
        v-loading="loading"
        :data="pagedRows"
        row-key="id"
        @selection-change="(selection:UserRow[])=>selectedRows=selection"
        class="account-table"
        :header-cell-style="{background:'#f7f7f7',color:'#858585',fontWeight:'600'}"
      >
        <el-table-column type="selection" width="56" fixed="left" reserve-selection class-name="selection-column" label-class-name="selection-column-header"/>
        <el-table-column label="账号" min-width="220">
          <template #default="{row}">
            <div class="account-cell">
              <el-avatar
                :size="38"
                :src="avatarUrl(row.avatar_token)"
                :class="['user-avatar',`role-${row.role.toLowerCase()}`]"
              >{{initials(row.display_name)}}</el-avatar>
              <div class="account-copy">
                <div class="name-line">
                  <strong>{{row.display_name}}</strong>
                  <span v-if="row.id===auth.user?.id" class="self-badge">当前账号</span>
                </div>
                <span class="username">@{{row.username}}</span>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="工号" min-width="145"><template #default="{row}">{{row.employee_no||'—'}}</template></el-table-column>
        <el-table-column label="批次" min-width="100"><template #default="{row}">{{row.batch_name||(row.has_employee_profile?'未设置':'未关联台账')}}</template></el-table-column>
        <el-table-column label="板块" min-width="120"><template #default="{row}">{{row.business_unit_name||'—'}}</template></el-table-column>
        <el-table-column label="班级" min-width="110"><template #default="{row}">{{row.class_name||'—'}}</template></el-table-column>
        <el-table-column label="角色" min-width="210">
          <template #default="{row}">
            <div class="role-cell">
              <el-tooltip :content="`主身份：${roleLabel(primaryRoleOf(row))}；全部角色：${roleSummary(row)}`" placement="top">
                <div class="role-badges">
                  <span
                    v-for="role in rowRoles(row)"
                    :key="role"
                    :class="['role-badge',`role-${role.toLowerCase()}`,{'is-primary':role===primaryRoleOf(row)}]"
                  >{{roleLabel(role)}}</span>
                </div>
              </el-tooltip>
              <el-button v-if="needsEmployeeRoleRepair(row)" link type="warning" @click="openRoles(row,true)">补员工角色</el-button>
              <el-button v-else-if="canChangeRole(row)" link type="primary" @click="openRoles(row)">调整</el-button>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="服务站范围" min-width="190">
          <template #default="{row}">
            <div v-if="row.station_manager_station_names||row.area_manager_station_names">
              <div v-if="row.station_manager_station_names">站长：{{row.station_manager_station_names}}</div>
              <div v-if="row.area_manager_station_names">区域经理：{{row.area_manager_station_names}}</div>
            </div>
            <span v-else class="empty-value">—</span>
          </template>
        </el-table-column>

        <el-table-column label="带班班级" min-width="160">
          <template #default="{row}">
            <span v-if="row.class_scope_names">{{row.class_scope_names}}</span>
            <span v-else-if="rowRoles(row).includes('TRAINING_ADMIN')" class="empty-value">未绑定</span>
            <span v-else class="empty-value">—</span>
          </template>
        </el-table-column>

        <el-table-column label="安全状态" min-width="145">
          <template #default="{row}">
            <div class="security-cell">
              <span :class="['status-dot',row.enabled?'is-enabled':'is-disabled']"></span>
              <div>
                <strong>{{row.enabled?'正常启用':'已停用'}}</strong>
                <span v-if="row.must_change_password">待修改初始密码</span>
                <span v-else>账号状态正常</span>
              </div>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="创建时间" min-width="150">
          <template #default="{row}"><span class="date-text">{{formatDate(row.created_at)}}</span></template>
        </el-table-column>

        <el-table-column label="操作" fixed="right" width="180" align="right">
          <template #default="{row}">
            <div class="row-actions">
              <el-button v-if="canOperate(row)" link type="primary" :icon="Key" @click="resetPassword(row)">重置密码</el-button>
              <el-dropdown v-if="hasMoreActions(row)" trigger="click" @command="(command:string)=>handleMore(command,row)">
                <el-button class="more-button" text :icon="MoreFilled" aria-label="更多操作"/>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item v-if="superAdmin" command="displayName" :icon="EditPen">修改姓名</el-dropdown-item>
                    <el-dropdown-item v-if="canChangeUsername(row)" command="username" :icon="UserIcon">修改用户名</el-dropdown-item>
                    <el-dropdown-item
                      v-if="canSetScope(row)"
                      command="scope"
                      :icon="Location"
                    >服务站范围</el-dropdown-item>
                    <el-dropdown-item
                      v-if="canSetClassScope(row)"
                      command="classScope"
                      :icon="School"
                    >带班班级</el-dropdown-item>
                    <el-dropdown-item
                      v-if="canOperate(row)&&row.id!==auth.user?.id"
                      command="toggle"
                      :icon="row.enabled?CircleClose:CircleCheck"
                      :class="{'danger-item':row.enabled}"
                      divided
                    >{{row.enabled?'停用账号':'启用账号'}}</el-dropdown-item>
                    <el-dropdown-item v-if="superAdmin&&row.id!==auth.user?.id" command="delete" :icon="Delete" :disabled="deletingId!==null" class="danger-item" divided>删除账号</el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>

        <template #empty>
          <div class="empty-state">
            <el-icon><Search/></el-icon>
            <strong>{{hasFilters?'没有找到匹配账号':'暂无账号数据'}}</strong>
            <span>{{hasFilters?'请尝试调整搜索词或筛选条件':'创建账号后将在这里统一管理'}}</span>
            <el-button v-if="hasFilters" type="primary" plain @click="resetFilters">清除筛选</el-button>
          </div>
        </template>
      </el-table>

      <div v-if="filteredRows.length" class="pagination-bar">
        <span>显示 {{(page-1)*pageSize+1}}–{{Math.min(page*pageSize,filteredRows.length)}} 条，共 {{filteredRows.length}} 条</span>
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="pageSize"
          :page-sizes="[10,20,50]"
          :total="filteredRows.length"
          layout="sizes, prev, pager, next"
          background
        />
      </div>
    </section>

    <el-dialog v-model="rolesDialog" class="account-dialog" title="角色与主身份" width="560px" destroy-on-close>
      <div class="bulk-account-tip">{{rolesUser?.display_name}}（@{{rolesUser?.username}}）可同时拥有多个角色；登录时默认使用主身份。</div>
      <el-form label-position="top">
        <el-form-item label="角色（可多选）" required>
          <el-checkbox-group v-model="rolesForm.roles" class="role-checks">
            <el-checkbox v-for="role in assignableRoles(rolesUser)" :key="role" :label="role">{{roleLabels[role]}}</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item label="主身份" required>
          <el-select v-model="rolesForm.primaryRole" class="full-width" filterable placeholder="请选择主身份">
            <el-option v-for="role in rolesForm.roles" :key="role" :label="roleLabels[role]" :value="role"/>
          </el-select>
          <div class="field-help">主身份决定登录默认身份，并同步为账号列表展示的主角色。</div>
        </el-form-item>
        <el-form-item v-if="rolesForm.roles.includes('STATION_MANAGER')" label="站长负责服务站" required>
          <el-select v-model="rolesForm.stationManagerStationIds" class="full-width" multiple filterable placeholder="请选择站长负责的服务站">
            <el-option v-for="station in stations" :key="station.id" :label="station.name" :value="station.id"/>
          </el-select>
        </el-form-item>
        <el-form-item v-if="rolesForm.roles.includes('AREA_MANAGER')" label="区域经理负责服务站" required>
          <el-select v-model="rolesForm.areaManagerStationIds" class="full-width" multiple filterable placeholder="请选择区域经理负责的服务站">
            <el-option v-for="station in stations" :key="station.id" :label="station.name" :value="station.id"/>
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rolesDialog=false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveRoles">保存</el-button>
      </template>
    </el-dialog>
    <el-dialog v-model="accountBulkOpen" class="account-dialog" :title="accountBulkAction==='enabled'?'批量启停账号':accountBulkAction==='role'?'批量授予或撤销身份':'批量设置服务站范围'" width="560px" destroy-on-close>
      <div class="bulk-account-tip">已选择 {{selectedRows.length}} 个账号；执行前会重新校验权限和账号安全约束。</div>
      <el-form label-position="top">
        <el-form-item v-if="accountBulkAction==='enabled'" label="目标状态">
          <el-radio-group v-model="accountBulkEnabled"><el-radio :label="true">启用</el-radio><el-radio :label="false">停用</el-radio></el-radio-group>
        </el-form-item>
        <el-form-item v-if="accountBulkAction==='role'" label="调整方式">
          <el-radio-group v-model="accountBulkRoleAction"><el-radio label="GRANT">授予身份</el-radio><el-radio label="REVOKE">撤销身份</el-radio></el-radio-group>
          <div class="field-help">仅调整指定身份；授予已有身份、撤销未有身份均不变。保留其他身份及其服务站范围。</div>
          <div class="field-help">授予身份保留原主身份；撤销主身份时，按现有身份顺序选用第一个剩余身份作为登录默认身份。</div>
        </el-form-item>
        <el-form-item v-if="accountBulkAction==='role'" label="目标身份">
          <el-select v-model="accountBulkRole" class="full-width" filterable placeholder="请选择角色"><el-option v-for="role in changeRoles" :key="role" :label="roleLabels[role]" :value="role"/></el-select>
        </el-form-item>
        <el-form-item v-if="accountBulkAction==='stationIds'" label="调整哪个身份的范围">
          <el-select v-model="accountBulkScopeRole" class="full-width" filterable><el-option label="站长" value="STATION_MANAGER"/><el-option label="区域经理" value="AREA_MANAGER"/></el-select>
        </el-form-item>
        <el-form-item v-if="accountBulkAction==='stationIds'||(accountBulkAction==='role'&&accountBulkRoleAction==='GRANT'&&['STATION_MANAGER','AREA_MANAGER'].includes(accountBulkRole||''))" :label="accountBulkAction==='role'?'新增身份的服务站范围（已有身份保持不变）':'负责服务站'">
          <el-select v-model="accountBulkStations" class="full-width" multiple filterable placeholder="请选择服务站"><el-option v-for="station in stations" :key="station.id" :label="station.name" :value="station.id"/></el-select>
        </el-form-item>
        <el-checkbox v-if="accountBulkAction==='enabled'" v-model="accountBulkSyncEmployee">同步关联员工人员状态</el-checkbox>
      </el-form>
      <el-alert v-if="accountBulkPreview" class="bulk-preview" type="info" :closable="false">预览：匹配 {{accountBulkPreview.matched}} 个账号，预计更新 {{accountBulkPreview.changed}} 个，未变化 {{accountBulkPreview.unchanged}} 个。</el-alert>
      <template #footer>
        <el-button @click="accountBulkOpen=false">取消</el-button>
        <el-button v-if="!accountBulkPreview" type="primary" :loading="accountBulkPreviewing" @click="previewAccountBulk">预览修改</el-button>
        <el-button v-else type="primary" :loading="accountBulkSaving" @click="executeAccountBulk">确认执行</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="dialog" class="account-dialog" title="创建账号" width="560px" destroy-on-close>
      <div class="dialog-intro">
        <div class="intro-icon"><UserFilled/></div>
        <div><strong>新增平台账号</strong><span>用户名按工号填写，初始密码为工号后六位，首次登录必须修改</span></div>
      </div>
      <el-form ref="formRef" :model="form" :rules="formRules" label-position="top">
        <div class="form-row">
          <el-form-item label="姓名" prop="displayName">
            <el-input v-model="form.displayName" maxlength="40" placeholder="请输入账号使用人姓名"/>
          </el-form-item>
          <el-form-item label="用户名" prop="username">
            <el-input v-model="form.username" maxlength="64" placeholder="请输入工号或登录账号"/>
          </el-form-item>
        </div>
        <el-form-item label="账号角色" prop="role">
          <el-select v-model="form.role" class="full-width" filterable>
            <el-option v-for="role in createRoles" :key="role" :value="role" :label="roleLabels[role]">
              <div class="role-option">
                <strong>{{roleLabels[role]}}</strong>
                <span>{{roleDescriptions[role]}}</span>
              </div>
            </el-option>
          </el-select>
          <div class="field-help">{{roleDescriptions[form.role]}}</div>
        </el-form-item>
        <el-form-item v-if="['STATION_MANAGER','AREA_MANAGER'].includes(form.role)" label="负责服务站" prop="stationIds">
          <el-select
            v-model="form.stationIds"
            class="full-width"
            multiple
            filterable
            placeholder="请选择负责的服务站"
          >
            <el-option v-for="station in stations" :key="station.id" :label="station.name" :value="station.id"/>
          </el-select>
          <div class="field-help">该账号仅能管理所选服务站范围内的数据</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog=false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="create">创建账号</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="scopeDialog" class="account-dialog" title="设置服务站范围" width="520px">
      <div class="scope-user">
        <el-avatar :size="36">{{initials(scopeUser?.display_name||'')}}</el-avatar>
        <div><strong>{{scopeUser?.display_name}}</strong><span>@{{scopeUser?.username}}</span></div>
      </div>
      <label class="dialog-field-label">负责服务站</label>
      <el-select v-model="scopeForm.role" class="full-width" filterable style="margin-bottom:12px" aria-label="选择身份">
        <el-option v-if="scopeUser&&rowRoles(scopeUser).includes('STATION_MANAGER')" label="站长负责范围" value="STATION_MANAGER"/>
        <el-option v-if="scopeUser&&rowRoles(scopeUser).includes('AREA_MANAGER')" label="区域经理负责范围" value="AREA_MANAGER"/>
      </el-select>
      <el-select
        v-model="scopeForm.stationIds"
        class="full-width"
        multiple
        filterable
        placeholder="请至少选择一个服务站"
      >
        <el-option v-for="station in stations" :key="station.id" :label="station.name" :value="station.id"/>
      </el-select>

      <template #footer>
        <el-button @click="scopeDialog=false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveScope">保存设置</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="classScopeDialog" class="account-dialog" title="设置带班班级" width="520px">
      <div class="scope-user">
        <el-avatar :size="36">{{initials(classScopeUser?.display_name||'')}}</el-avatar>
        <div><strong>{{classScopeUser?.display_name}}</strong><span>@{{classScopeUser?.username}} · 培训管理员</span></div>
      </div>
      <label class="dialog-field-label">带班班级</label>
      <el-select
        v-model="classScopeIds"
        class="full-width"
        multiple
        filterable
        clearable
        placeholder="选择该培训管理员负责的班级，可多选"
      >
        <el-option v-for="item in classDictionary" :key="item.id" :label="item.label" :value="item.id"/>
      </el-select>
      <p class="evaluation-muted" style="margin-top:8px">班主任评价按员工所在班级自动指派给这里的培训管理员，同一班级多位老师提交后取平均分。</p>
      <template #footer>
        <el-button @click="classScopeDialog=false">取消</el-button>
        <el-button :disabled="classScopeSaving||!classScopeIds.length" @click="saveClassScope(true)">清空绑定</el-button>
        <el-button type="primary" :loading="classScopeSaving" @click="saveClassScope(false)">保存设置</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="passwordDialog" class="password-dialog" :title="passwordResult.title" width="480px" :close-on-click-modal="false">
      <div class="success-mark"><el-icon><Check/></el-icon></div>
      <p class="password-description">{{passwordResult.description}}</p>
      <div class="temporary-password">
        <div>
          <span>临时密码</span>
          <code>{{passwordResult.password}}</code>
        </div>
        <el-button :icon="CopyDocument" @click="copyTemporaryPassword">复制</el-button>
      </div>
      <div class="security-notice"><el-icon><Lock/></el-icon><span>为保障账号安全，请勿通过公开群聊发送此密码。</span></div>
      <template #footer>
        <el-button type="primary" @click="passwordDialog=false">我已妥善保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.account-page{padding:28px 30px 40px;min-height:100%;background:var(--app-page-bg);color:#1f1f1f}
.hero{display:flex;align-items:flex-end;justify-content:space-between;gap:24px;margin:0 auto 22px;max-width:1500px}
.eyebrow{margin-bottom:7px;color:var(--app-primary);font-size:14px;font-weight:700;letter-spacing:.12em}
.hero h1{margin:0;color:#1f1f1f;font-size:34px;line-height:1.25;letter-spacing:-.02em}
.hero p{margin:8px 0 0;color:#727272;font-size:16px}
.hero-actions{display:flex;gap:10px;flex-shrink:0}
.hero-actions :deep(.el-button){height:38px;padding:0 17px;border-radius:9px}
.metrics{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:14px;max-width:1500px;margin:0 auto 18px}
.metric-card{display:flex;align-items:center;gap:13px;padding:17px 18px;background:#fff;border:1px solid #ebebeb;border-radius:12px;box-shadow:0 1px 2px rgba(0,0,0,.02)}
.metric-icon{display:flex;align-items:center;justify-content:center;width:42px;height:42px;border-radius:11px}
.metric-icon :deep(svg){width:20px;height:20px}
.metric-icon.total{color:var(--app-primary);background:var(--app-page-bg)}
.metric-icon.active{color:#14815e;background:#eaf8f2}
.metric-icon.admin{color:var(--app-primary);background:var(--app-page-bg)}
.metric-icon.pending{color:#b46912;background:#fff5e6}
.metric-card>div:last-child{display:flex;flex-direction:column;gap:3px}
.metric-card span{color:#868686;font-size:14px}
.metric-card strong{color:#1f1f1f;font-size:22px;line-height:1.1}
.content-card{max-width:1500px;margin:0 auto;background:#fff;border:1px solid #e9e9e9;border-radius:14px;box-shadow:0 5px 18px rgba(0,0,0,.04);overflow:hidden}
.account-selection-bar{display:flex;align-items:center;gap:8px;flex-wrap:wrap;padding:9px 20px;background:var(--app-page-bg);border-top:1px solid var(--app-primary-border);border-bottom:1px solid var(--app-primary-border);color:#535353;font-size:14px}.account-selection-bar strong{color:var(--app-primary)}.bulk-account-tip{margin-bottom:14px;color:#6f6f6f;font-size:14px}.bulk-preview{margin-top:14px}
.card-heading{display:flex;align-items:flex-end;justify-content:space-between;gap:20px;padding:20px 20px 16px}
.card-heading>div:first-child{display:flex;align-items:baseline;gap:10px;flex-shrink:0}
.card-heading h2{margin:0;color:#282828;font-size:20px}
.card-heading span{color:#959595;font-size:14px}
.filters{display:flex;align-items:center;justify-content:flex-end;flex-wrap:wrap;gap:9px;min-width:0;flex:1;max-width:1050px}
.filters .search-input{width:280px}
.filters :deep(.el-select){width:138px}
.filters :deep(.el-input__wrapper){min-height:36px;border-radius:8px;box-shadow:0 0 0 1px #e4e4e4 inset}
.account-table{width:100%;border-top:1px solid #f0f0f0}
.account-table :deep(th.el-table__cell){height:45px;padding:0}
.account-table :deep(td.el-table__cell){padding:13px 0;border-bottom-color:#f0f0f0}
.account-table :deep(.selection-column .cell),.account-table :deep(.selection-column-header .cell),.account-table :deep(.table-column--selection .cell){height:100%;padding:0;display:flex;align-items:center;justify-content:center}
.account-table :deep(.selection-column .el-checkbox),.account-table :deep(.selection-column-header .el-checkbox),.account-table :deep(.table-column--selection .el-checkbox){width:100%;min-height:32px;margin:0;display:flex;align-items:center;justify-content:center}
.account-table :deep(.selection-column .el-checkbox__input),.account-table :deep(.selection-column-header .el-checkbox__input),.account-table :deep(.table-column--selection .el-checkbox__input){width:32px;height:32px;display:flex;align-items:center;justify-content:center}
.account-table :deep(.selection-column .el-checkbox__inner),.account-table :deep(.selection-column-header .el-checkbox__inner),.account-table :deep(.table-column--selection .el-checkbox__inner){width:18px;height:18px}
.account-table :deep(.el-table__row:hover>td.el-table__cell){background:var(--app-page-bg)}
.account-cell{display:flex;align-items:center;gap:11px;min-width:0}
.user-avatar{flex:0 0 auto;border:1px solid rgba(217,0,27,.08);color:var(--app-primary);background:var(--app-page-bg);font-size:14px;font-weight:700}
.user-avatar :deep(img){object-fit:cover}
.user-avatar.role-mentor,.role-badge.role-mentor{color:#28715b;background:#eaf8f2}
.user-avatar.role-station_manager,.role-badge.role-station_manager{color:#9a5e13;background:#fff3df}
.user-avatar.role-training_admin,.role-badge.role-training_admin{color:var(--app-primary);background:var(--app-page-bg)}
.user-avatar.role-admin,.user-avatar.role-super_admin,.role-badge.role-admin,.role-badge.role-super_admin{color:#b04444;background:#fff0f0}
.account-copy{display:flex;flex-direction:column;gap:3px;min-width:0}
.name-line{display:flex;align-items:center;gap:7px;min-width:0}
.name-line strong{overflow:hidden;color:#313131;font-size:16px;text-overflow:ellipsis;white-space:nowrap}
.username{overflow:hidden;color:#959595;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:14px;text-overflow:ellipsis;white-space:nowrap}
.self-badge{padding:2px 6px;border-radius:4px;color:var(--app-primary);background:var(--app-page-bg);font-size:14px;white-space:nowrap}
.role-badge{display:inline-flex;align-items:center;padding:5px 9px;border-radius:6px;color:var(--app-primary);background:var(--app-page-bg);font-size:14px;font-weight:600}
.role-badge.role-employee{color:#5f5f5f;background:#f3f3f3}
.role-badge.is-primary{box-shadow:inset 0 0 0 1px currentColor}
.role-cell{display:flex;align-items:center;gap:10px;flex-wrap:wrap}
.role-badges{display:flex;flex-wrap:wrap;gap:6px}
.role-checks{display:flex;flex-wrap:wrap;gap:4px 18px}
.station-cell{display:flex;align-items:center;gap:6px;min-width:0;color:#5f5f5f}
.station-cell .el-icon{flex:0 0 auto;color:#989898}
.station-cell span{overflow:hidden;max-width:220px;text-overflow:ellipsis;white-space:nowrap;font-size:14px}
.empty-value,.date-text{color:#a3a3a3;font-size:14px}
.security-cell{display:flex;align-items:flex-start;gap:9px}
.status-dot{width:8px;height:8px;margin-top:5px;border-radius:50%;box-shadow:0 0 0 3px #e9f8f2}
.status-dot.is-enabled{background:#20a77a}
.status-dot.is-disabled{background:#b2b2b2;box-shadow:0 0 0 3px #f2f2f2}
.security-cell>div{display:flex;flex-direction:column;gap:2px}
.security-cell strong{color:#3f3f3f;font-size:14px;font-weight:600}
.security-cell span:last-child{color:#a3a3a3;font-size:14px}
.row-actions{display:flex;align-items:center;justify-content:flex-end;gap:2px}
.row-actions :deep(.el-button){min-height:36px;padding:8px 6px;font-size:14px}
.more-button{width:40px!important;height:40px!important;padding:0!important;color:#727272}
.pagination-bar{display:flex;align-items:center;justify-content:space-between;gap:20px;padding:16px 20px;border-top:1px solid #f0f0f0}
.pagination-bar>span{color:#959595;font-size:14px}
.empty-state{display:flex;flex-direction:column;align-items:center;gap:8px;padding:42px 0;color:#9f9f9f}
.empty-state .el-icon{font-size:32px;color:#bebebe}
.empty-state strong{color:#616161;font-size:16px}
.empty-state span{font-size:14px}
.dialog-intro{display:flex;align-items:center;gap:11px;margin:-4px 0 20px;padding:13px 14px;border-radius:10px;background:var(--app-page-bg)}
.intro-icon{display:flex;align-items:center;justify-content:center;width:36px;height:36px;border-radius:9px;color:var(--app-primary);background:var(--app-page-bg)}
.intro-icon :deep(svg){width:18px}
.dialog-intro>div:last-child{display:flex;flex-direction:column;gap:2px}
.dialog-intro strong{color:#323232;font-size:14px}
.dialog-intro span{color:#8f8f8f;font-size:14px}
.form-row{display:grid;grid-template-columns:1fr 1fr;gap:14px}
.full-width{width:100%}
.field-help{margin-top:6px;color:#9c9c9c;font-size:14px;line-height:1.5}
.role-option{display:flex;align-items:center;justify-content:space-between;gap:24px;width:100%}
.role-option span{color:#a3a3a3;font-size:14px}
.scope-user{display:flex;align-items:center;gap:10px;margin-bottom:20px;padding:12px;border:1px solid #ececec;border-radius:9px;background:#fbfbfb}
.scope-user>div{display:flex;flex-direction:column}
.scope-user strong{font-size:14px}
.scope-user span{color:#979797;font-size:14px}
.dialog-field-label{display:block;margin-bottom:8px;color:#474747;font-size:14px;font-weight:600}
.scope-tip{margin:8px 0 0;color:#9c9c9c;font-size:14px}
.success-mark{display:flex;align-items:center;justify-content:center;width:46px;height:46px;margin:0 auto 12px;border-radius:50%;color:#16805d;background:#e9f8f2}
.success-mark .el-icon{font-size:22px}
.password-description{max-width:390px;margin:0 auto 18px;color:#717171;font-size:14px;line-height:1.7;text-align:center}
.temporary-password{display:flex;align-items:center;gap:12px;padding:12px 14px;border:1px solid #e2e2e2;border-radius:10px;background:var(--app-page-bg)}
.temporary-password>div{display:flex;flex:1;flex-direction:column;gap:5px;min-width:0}
.temporary-password span{color:#949494;font-size:14px}
.temporary-password code{overflow:hidden;color:#2a2a2a;font-size:20px;font-weight:700;letter-spacing:.06em;text-overflow:ellipsis;white-space:nowrap}
.security-notice{display:flex;align-items:flex-start;gap:7px;margin-top:12px;color:#a26a25;font-size:14px;line-height:1.5}
.security-notice .el-icon{flex:0 0 auto;margin-top:2px}
:deep(.account-dialog .el-dialog),:deep(.password-dialog .el-dialog){border-radius:14px}
:deep(.account-dialog .el-dialog__header),:deep(.password-dialog .el-dialog__header){padding-bottom:13px;border-bottom:1px solid #f1f1f1}
:deep(.account-dialog .el-dialog__title),:deep(.password-dialog .el-dialog__title){color:#313131;font-size:16px;font-weight:700}
:deep(.account-dialog .el-dialog__footer),:deep(.password-dialog .el-dialog__footer){padding-top:14px;border-top:1px solid #f1f1f1}
:deep(.account-dialog .el-form-item__label){color:#474747;font-size:14px;font-weight:600}
:deep(.account-dialog .el-input__wrapper),:deep(.account-dialog .el-select__wrapper){min-height:38px;border-radius:8px}
:global(.danger-item){color:#d14343!important}

@media(max-width:1100px){
  .metrics{grid-template-columns:repeat(2,minmax(0,1fr))}
  .card-heading{align-items:flex-start;flex-direction:column}
  .filters{justify-content:flex-start;width:100%;flex-wrap:wrap}
  .filters .search-input{flex:1;min-width:240px}
}
@media(max-width:700px){
  .account-page{padding:18px 12px 80px}
  .hero{align-items:flex-start;flex-direction:column}
  .hero-actions{width:100%}
  .hero-actions .el-button{flex:1}
  .hero h1{font-size:30px}
  .metrics{grid-template-columns:repeat(2,minmax(0,1fr));gap:9px}
  .metric-card{padding:13px 12px}
  .metric-icon{width:36px;height:36px}
  .metric-card strong{font-size:20px}
  .card-heading{padding:16px 14px}
  .filters{display:grid;grid-template-columns:1fr 1fr}
  .filters .search-input{grid-column:1/-1;width:100%;min-width:0}
  .filters :deep(.el-select){width:100%}
  .pagination-bar{align-items:flex-start;flex-direction:column;padding:14px}
  .pagination-bar :deep(.el-pagination__sizes){display:none}
  .form-row{grid-template-columns:1fr;gap:0}
  :deep(.account-dialog),:deep(.password-dialog){width:calc(100% - 24px)!important}
}
</style>
