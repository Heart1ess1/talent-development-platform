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

/** 维度版本：1=旧六维，2=新八维；历史模板/方案没有该字段时按六维处理。 */
export function dimensionVersionOf(row:Record<string,any>|undefined|null):1|2{return Number(row?.dimension_version)>=2?2:1}

export function schemesOfPeriod(schemes:Array<Record<string,any>>,period:TemplatePeriod){
  return schemes.filter(row=>periodOfRow(row)===period)
}

export function templatesOfPeriod(templates:Array<Record<string,any>>,period:TemplatePeriod){
  return templates.filter(row=>periodOfRow(row)===period)
}

/** 编辑器表单可见字段：用于保证月度不渲染季度字段、季度不渲染月度字段。 */
export function visibleTemplateFields(period:TemplatePeriod){
  const shared=['name','description','periodType','exam','task','mentor','station','training','defense','sourceWeights']
  return period==='QUARTER'?[...shared,'quarterCaps','quarterMonthWeights']:[...shared,'monthCaps','stationAggregationMode']
}

export function periodTypeOf(period:TemplatePeriod):EvaluationPeriod{return period==='QUARTER'?'quarter':'month'}
