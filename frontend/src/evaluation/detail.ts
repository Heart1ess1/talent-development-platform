import {componentDefinitions,monthText,schemeStatus} from './model'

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
    {label:'加扣分上限',value:detailCapText(row)},
    {label:'创建人',value:row?.creator_name||'—'},
    {label:'更新人',value:row?.updater_name||'—'},
    {label:'更新时间',value:row?.updated_at||'—'}
  ]
}

export function schemeDetailRows(row:any):DetailRow[]{
  return [
    {label:'周期类型',value:detailPeriodLabel(row)},
    {label:'评分维度',value:dimensionText(row)},
    {label:'生效周期',value:detailEffectiveText(row)},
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
