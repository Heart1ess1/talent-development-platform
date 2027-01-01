import type {EvaluationPeriod} from './navigation'

/** 模板配置按周期严格分开：月度只提交月度字段，季度只提交季度字段。 */
export type TemplatePeriod='MONTH'|'QUARTER'

const QUARTER_ONLY_KEYS=['quarterMonth1Weight','quarterMonth2Weight','quarterMonth3Weight','quarterBonusCap','quarterDeductionCap'] as const
const MONTH_ONLY_KEYS=['bonusCap','deductionCap'] as const

export function templatePayload(period:TemplatePeriod,editor:Record<string,any>){
  const payload:Record<string,any>={...editor,periodType:period}
  const omitted:readonly string[]=period==='QUARTER'?MONTH_ONLY_KEYS:QUARTER_ONLY_KEYS
  for(const key of omitted)delete payload[key]
  return payload
}

export function periodOfRow(row:Record<string,any>|undefined|null):TemplatePeriod{return row?.period_type==='QUARTER'?'QUARTER':'MONTH'}

export function schemesOfPeriod(schemes:Array<Record<string,any>>,period:TemplatePeriod){
  return schemes.filter(row=>periodOfRow(row)===period)
}

export function templatesOfPeriod(templates:Array<Record<string,any>>,period:TemplatePeriod){
  return templates.filter(row=>periodOfRow(row)===period)
}

/** 编辑器表单可见字段：用于保证月度不渲染季度字段、季度不渲染月度字段（考试场次/任务成果只在生成方案时选）。 */
export function visibleTemplateFields(period:TemplatePeriod){
  const shared=['name','description','periodType','exam','task','station','skillMentor','techManager','areaManager','classTeacher','defense']
  return period==='QUARTER'?[...shared,'quarterCaps','quarterMonthWeights']:[...shared,'monthCaps','stationAggregationMode']
}

export function periodTypeOf(period:TemplatePeriod):EvaluationPeriod{return period==='QUARTER'?'quarter':'month'}

/**
 * 方案「整场截止时间」：具体年月日时分，留空时按本周期最后一天 23:59:59 兜底。
 * 截止时间只挂在方案上，模板不保存默认值，应用模板时才填。
 */
export function dueAtText(dueAt:unknown){
  const text=normalizeDueAt(dueAt)
  return text||'未设置（按本周期最后一天 23:59:59）'
}

/** 统一成日期时间选择器可回填的 `YYYY-MM-DD HH:mm:ss`：兼容后端 Timestamp 序列化出的 ISO 串。 */
export function normalizeDueAt(value:unknown){
  if(value===null||value===undefined||value==='')return ''
  const text=String(value).trim().replace('T',' ').replace(/\.\d+/,'')
  return text.length>=19?text.slice(0,19):text
}

/**
 * 应用模板时的默认截止时刻：该周期最后一天 23:59:59（月度=当月最后一天，季度=季末月最后一天），
 * 直接确认即可；月份按 1~12 传入，季度传的是该季度首月。
 */
export function defaultDueAt(year:number,month:number,period:'MONTH'|'QUARTER'){
  const lastMonth=period==='QUARTER'?month+2:month
  const day=new Date(Date.UTC(year,lastMonth,0)).getUTCDate()
  const monthText=String(lastMonth).padStart(2,'0')
  return `${year}-${monthText}-${String(day).padStart(2,'0')}T23:59:59`
}
