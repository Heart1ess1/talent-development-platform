import type {LocationQuery} from 'vue-router'

/** 评价与答辩共用一套页面，周期由 query.period 决定。 */
export type EvaluationPeriod='month'|'quarter'

interface LegacyRule{path:string;period?:EvaluationPeriod;tab?:string}

/**
 * 合并页面后保留的旧地址：都带上次级页签参数，保证旧链接正常打开。
 * 详情类深层路径（如 /evaluation/results/history-imports）不单独做页面。
 */
const LEGACY_EVALUATION_ROUTES:Record<string,LegacyRule>={
  '/evaluation/monthly':{path:'/evaluation',period:'month'},
  '/evaluation/quarter':{path:'/evaluation',period:'quarter'},
  '/evaluation/defenses/quarter':{path:'/evaluation/defenses',period:'quarter'},
  '/evaluation/results/history-imports':{path:'/evaluation/results',tab:'import'}
}

export function evaluationPeriod(query:LocationQuery):EvaluationPeriod{
  return query.period==='quarter'?'quarter':'month'
}

export function defensePeriod(query:LocationQuery):EvaluationPeriod{
  return query.period==='quarter'?'quarter':'month'
}

export function resultsTab(query:LocationQuery):'list'|'import'{
  return query.tab==='import'?'import':'list'
}

/** 切换周期时保留其他筛选条件（月份、员工、页签等）。 */
export function withPeriod(query:LocationQuery,period:EvaluationPeriod):LocationQuery{
  return {...query,period}
}

export function evaluationLegacyTarget(path:string,query:LocationQuery):{path:string;query:LocationQuery}|undefined{
  const rule=LEGACY_EVALUATION_ROUTES[path]
  if(!rule)return undefined
  const next:LocationQuery={...query}
  if(rule.period)next.period=rule.period
  if(rule.tab)next.tab=rule.tab
  return {path:rule.path,query:next}
}
