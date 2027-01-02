import {componentDefinitions,monthText,schemeStatus} from './model'
import {dueAtText} from './template'
import {qualitativeDimensionDefinitions,qualitativePushRole} from './qualitative'

export interface DetailRow{label:string;value:string;hint?:string}
export interface DetailComponent{code:string;label:string;weight:number;maxScore:number;aggregation:string}

function truthy(value:unknown){return value===true||value===1||value==='1'}

export function detailPeriodLabel(row:any){return row?.period_type==='QUARTER'?'季度':'月度'}

export function detailEffectiveText(row:any){
  if(row?.period_type==='QUARTER')return row?.effective_quarter||'—'
  return row?.effective_month?monthText(row.effective_month):'—'
}

export function detailCapText(row:any){
  const quarterly=row?.period_type==='QUARTER'
  const bonus=quarterly?row?.quarter_bonus_cap:row?.bonus_cap
  const deduction=quarterly?row?.quarter_deduction_cap:row?.deduction_cap
  return `加分 ${bonus??'—'} 分 / 扣分 ${deduction??'—'} 分`
}

function aggregationOf(row:any,code:string){
  if(code==='STATION')return row?.station_aggregation_mode==='PRIMARY_STATION'?'主站计分':'按在站天数'
  if(code==='SKILL_MENTOR'||code==='TECH_MANAGER')return '员工档案指定评分人'
  if(code==='AREA_MANAGER')return '按在站站点区域经理平均'
  if(code==='CLASS_TEACHER')return '按带班班级培训管理员平均'
  if(code==='QUALITATIVE')return '四维打分后按板块均值修正'
  return ''
}

/** 口径文案：基线八维，勾选定性评价时为九维。 */
function dimensionText(row:any){return truthy(row?.qualitative_enabled)?'八维 + 定性评价':'八维'}

export function detailComponents(row:any):DetailComponent[]{
  return componentDefinitions.filter(item=>truthy(row?.[`${item.code.toLowerCase()}_enabled`])).map(item=>{
    const prefix=item.code.toLowerCase()
    return {code:item.code,label:item.label,weight:Number(row[`${prefix}_weight`]||0),maxScore:Number(row[`${prefix}_max_score`]||100),aggregation:aggregationOf(row,item.code)}
  })
}

export function templateDetailRows(row:any):DetailRow[]{
  return [
    {label:'周期类型',value:detailPeriodLabel(row)},
    {label:'评分维度',value:dimensionText(row)},
    {label:'状态',value:row?.status==='ACTIVE'?'可用':'停用'},
    {label:'已应用方案',value:`${row?.applied_count||0} 次`},
    {label:'创建人',value:row?.creator_name||'—'},
    {label:'更新人',value:row?.updater_name||'—'},
    {label:'更新时间',value:row?.updated_at||'—'}
  ]
}

export function schemeDetailRows(row:any):DetailRow[]{
  return [
    {label:'方案名称',value:row?.name||'未命名方案'},
    {label:'周期类型',value:detailPeriodLabel(row)},
    {label:'评分维度',value:dimensionText(row)},
    {label:'生效周期',value:detailEffectiveText(row)},
    {label:'整场截止时间',value:dueAtText(row?.due_at)},
    {label:'版本',value:`V${row?.version??'—'}`},
    {label:'状态',value:schemeStatus(String(row?.status||''))},
    {label:'加扣分上限',value:detailCapText(row)},
    {label:'来源模板',value:row?.template_name||'历史手工方案'},
    {label:'培养批次',value:row?.batch_name||'—'},
    {label:'创建人',value:row?.creator_name||'—'},
    {label:'发布人',value:row?.publisher_name||'—'},
    {label:'发布时间',value:row?.published_at||'—'}
  ]
}

export interface QualitativeDimensionDetail{code:string;label:string;weight:number}
export interface QualitativeRoleDetail{code:string;label:string;tagEnabled:boolean}
export interface SchemeQualitativeDetail{
  enabled:boolean
  weight:number
  adjustK:number|null
  dueAt:string
  dimensions:QualitativeDimensionDetail[]
  dimensionTotal:number
  roles:QualitativeRoleDetail[]
  configured:boolean
  hint:string
}

/** 方案详情里的只读定性评价设置：四维子权重、调整系数 k、推送角色与标签能力、整场截止时间。 */
export function schemeQualitativeDetail(row:any):SchemeQualitativeDetail{
  const source=(row?.qualitativeDimensions||[]) as Array<{dimensionCode:string;label?:string;weight:number|string}>
  const dimensions:QualitativeDimensionDetail[]=source.length?qualitativeDimensionDefinitions.map(definition=>{
    const found=source.find(x=>x.dimensionCode===definition.code)
    return {code:definition.code,label:found?.label||definition.label,weight:Number(found?.weight||0)}
  }):[]
  const roles:QualitativeRoleDetail[]=(row?.qualitativeRoles||[]).map((x:any)=>({code:x.roleCode,label:qualitativePushRole(x.roleCode)?.label||x.roleCode,tagEnabled:Boolean(x.tagEnabled)}))
  const enabled=truthy(row?.qualitative_enabled)
  const dimensionTotal=Number(dimensions.reduce((sum,item)=>sum+item.weight,0).toFixed(2))
  const configured=dimensions.length>0&&dimensions.every(item=>item.weight>0)&&roles.length>0
  const hint=enabled&&!configured?'模板启用了定性评价，但该方案没有配置四维子权重或推送角色，不会产生定性评分人；请复制模板并重新生成本场方案。':''
  return {enabled,weight:Number(row?.qualitative_weight||0),adjustK:row?.qualitative_adjust_k==null?null:Number(row.qualitative_adjust_k),dueAt:dueAtText(row?.due_at),dimensions,dimensionTotal,roles,configured,hint}
}
