import type {EvaluationPeriod} from './navigation'
import type {ComponentCode,ScoreComponent} from './model'

/** 月度与季度共用同一套评分面板：这里集中处理周期字段、请求参数与详情归一化。 */
export interface QuarterInput{year:number;quarter:number}

export function quarterKey(input:QuarterInput){return `${input.year}-Q${input.quarter}`}

export function quarterFromDate(date=new Date()):QuarterInput{return {year:date.getFullYear(),quarter:Math.floor(date.getMonth()/3)+1}}

export function parseQuarterKey(key:string):QuarterInput{
  const match=/^(\d{4})-Q([1-4])$/.exec(key)
  if(!match)return quarterFromDate()
  return {year:Number(match[1]),quarter:Number(match[2])}
}

export function periodLabel(period:EvaluationPeriod){return period==='quarter'?'季度':'月度'}

export function periodKey(period:EvaluationPeriod,month:string,quarter:QuarterInput){return period==='quarter'?quarterKey(quarter):month}

export function periodQuery(period:EvaluationPeriod,month:string,quarter:QuarterInput){
  return period==='quarter'?{period:'QUARTER' as const,quarter:quarterKey(quarter)}:{period:'MONTH' as const,month}
}

export function candidatesRequest(period:EvaluationPeriod,month:string,quarter:QuarterInput){
  return {url:'/evaluation/period/candidates',params:periodQuery(period,month,quarter)}
}

export function detailRequest(period:EvaluationPeriod,employeeId:number,month:string,quarter:QuarterInput){
  return {url:'/evaluation/period/detail',params:{employeeId,...periodQuery(period,month,quarter)}}
}

export function submitRequest(period:EvaluationPeriod,component:ComponentCode,employeeId:number,month:string,quarter:QuarterInput,scopeId:number|null,score:number,comment:string){
  return {
    url:`/evaluation/period/components/${component}`,
    body:{employeeId,...periodQuery(period,month,quarter),scopeId:scopeId||null,score,comment}
  }
}

export function adjustmentRequest(period:EvaluationPeriod,employeeId:number,month:string,quarter:QuarterInput,type:string,points:number,reason:string){
  return {
    url:'/evaluation/period/adjustments',
    body:{employeeId,...periodQuery(period,month,quarter),type,points,reason}
  }
}

export function generateRequest(period:EvaluationPeriod,month:string,quarter:QuarterInput){
  return period==='quarter'
    ?{url:'/evaluation/summaries/generate-quarter',params:{year:quarter.year,quarter:quarter.quarter}}
    :{url:'/evaluation/summaries/generate-month',params:{month}}
}

/** 两种周期的详情归一成同一份评分项视图，模板与点击路径不需要区分周期。 */
export function panelComponents(detail:Record<string,any>|undefined|null):ScoreComponent[]{
  const components=(detail?.components||[]) as ScoreComponent[]
  return components.map(component=>({
    ...component,
    effectiveScore:component.effectiveScore??component.sourceScore??null,
    aggregationMode:component.aggregationMode||'AUTO_BY_DAYS'
  }))
}

export function entryCanEvaluate(component:ScoreComponent,entry:Record<string,any>|undefined|null){
  if(entry?.canEvaluate===true)return true
  if(component.code==='TRAINING'&&component.canEvaluate===true&&!entry)return true
  return false
}

export function manualEntryKey(component:ComponentCode,scopeId?:number|null){return `${component}:${scopeId||0}`}

export function componentReady(row:ScoreComponent){return row.enabled&&row.status!=='PENDING'}

export function progressText(detail:Record<string,any>|undefined|null){
  const rows=panelComponents(detail).filter(x=>x.enabled)
  return {completed:rows.filter(componentReady).length,enabled:rows.length}
}
