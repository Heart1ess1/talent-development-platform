import type {LocationQuery} from 'vue-router'

/** 评价与答辩共用一套页面，周期由 query.period 决定。 */
export type EvaluationPeriod='month'|'quarter'

interface LegacyRule{path:string;period?:EvaluationPeriod;tab?:string}

/**
 * 评价模块按「配置 → 执行 → 结果 → 我的」四类活动重排后保留的旧地址。
 * 旧链接、书签与消息里的地址都必须继续可用，统一在这里登记映射，路由表只负责调用。
 * 详情类深层路径（如 /evaluation/results/history-imports）不单独做页面。
 */
const LEGACY_EVALUATION_ROUTES:Record<string,LegacyRule>={
  '/evaluation/workbench':{path:'/evaluation/run'},
  '/evaluation/templates':{path:'/evaluation/config/templates'},
  '/evaluation/adjustments':{path:'/evaluation/run/adjustments'},
  '/evaluation/assignments':{path:'/evaluation/run/assignments'},
  '/evaluation/defenses':{path:'/evaluation/run/defenses',period:'month'},
  '/evaluation/revisions':{path:'/evaluation/results/revisions'},
  '/evaluation/monthly':{path:'/evaluation/run/scoring',period:'month'},
  '/evaluation/quarter':{path:'/evaluation/run/scoring',period:'quarter'},
  '/evaluation/defenses/quarter':{path:'/evaluation/run/defenses',period:'quarter'},
  '/evaluation/results/history-imports':{path:'/evaluation/results',tab:'import'}
}

/** 评价与答辩默认进入季度；只有显式带 period=month 时才显示月度。 */
export function evaluationPeriod(query:LocationQuery):EvaluationPeriod{
  return query.period==='month'?'month':'quarter'
}

export function defensePeriod(query:LocationQuery):EvaluationPeriod{
  return query.period==='month'?'month':'quarter'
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
