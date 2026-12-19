/** 调整评分人页面只处理例外：这里集中定义请求与展示口径，避免月度/季度出现两套逻辑。 */
export type AssignmentPeriod='MONTH'|'QUARTER'

export const exceptionLabels:Record<string,string>={UNASSIGNED:'未匹配到评分人',CONFLICT:'评分人已失效',ASSIGNED:'自动指派已完成'}
export const exceptionDescriptions:Record<string,string>={
  UNASSIGNED:'系统按导师、技能导师、站点负责人、培训管理员都匹配不到评分人',
  CONFLICT:'已匹配的评分人账号停用或角色已变更，无法继续评分',
  ASSIGNED:'自动指派成功，无需人工处理'
}

export function exceptionsRequest(period:AssignmentPeriod,month:string,quarter:string,includeAll:boolean){
  return {url:'/evaluation/assignments/exceptions',params:{period,includeAll,month:period==='MONTH'?month:undefined,quarter:period==='QUARTER'?quarter:undefined}}
}

export function assignRequest(period:AssignmentPeriod,taskIds:number[],reviewerIds:number[],mode:'REPLACE'|'ADD'){
  return period==='QUARTER'
    ?{url:'/evaluation/assignments/quarter/reviewers',body:{taskIds,reviewerIds,mode}}
    :{url:'/evaluation/assignments/reviewers',body:{taskIds,reviewerIds,mode}}
}

export function assignmentGenerateRequest(period:AssignmentPeriod,month:string,quarter:string){
  return period==='QUARTER'
    ?{url:'/evaluation/assignments/generate-quarter',body:{quarter}}
    :{url:'/evaluation/assignments/generate',body:{month}}
}

export function isException(row:Record<string,any>|undefined|null){return Boolean(row)&&row?.exceptionType!=='ASSIGNED'}

export function reviewerNames(row:Record<string,any>|undefined|null){
  const reviewers=(row?.reviewers||[]) as Array<Record<string,any>>
  if(!reviewers.length)return '未分配'
  return reviewers.map(x=>`${x.reviewerName}${x.eligible===false?'（失效）':''}`).join('、')
}

export function reviewerOptionsUrl(component:string){return {url:'/evaluation/assignments/reviewers',params:{component}}}

export function scopeText(row:Record<string,any>|undefined|null){
  if(!row)return '—'
  if(row.scope_name)return String(row.scope_name)
  return row.component_type==='STATION'?'站点范围待确认':'—'
}
