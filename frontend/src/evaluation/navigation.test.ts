import {describe,expect,it} from 'vitest'
import {defensePeriod,evaluationLegacyTarget,evaluationPeriod,resultsTab,withPeriod} from './navigation'

describe('评价旧路由兼容', () => {
  it('月度与季度旧地址跳到评价打分并带周期', () => {
    expect(evaluationLegacyTarget('/evaluation/monthly',{month:'2026-12'})).toEqual({path:'/evaluation/run/scoring',query:{month:'2026-12',period:'month'}})
    expect(evaluationLegacyTarget('/evaluation/quarter',{employeeId:'7'})).toEqual({path:'/evaluation/run/scoring',query:{employeeId:'7',period:'quarter'}})
  })

  it('季度答辩与历史导入旧地址跳到合并页并保留参数', () => {
    expect(evaluationLegacyTarget('/evaluation/defenses/quarter',{})).toEqual({path:'/evaluation/run/defenses',query:{period:'quarter'}})
    expect(evaluationLegacyTarget('/evaluation/defenses/quarter',{month:'2026-12'})).toEqual({path:'/evaluation/run/defenses',query:{month:'2026-12',period:'quarter'}})
    expect(evaluationLegacyTarget('/evaluation/results/history-imports',{})).toEqual({path:'/evaluation/results',query:{tab:'import'}})
  })

  it('四类活动重排前的旧入口全部保留重定向', () => {
    expect(evaluationLegacyTarget('/evaluation/workbench',{month:'2026-12'})).toEqual({path:'/evaluation/run',query:{month:'2026-12'}})
    expect(evaluationLegacyTarget('/evaluation/templates',{})).toEqual({path:'/evaluation/config/templates',query:{}})
    expect(evaluationLegacyTarget('/evaluation/adjustments',{})).toEqual({path:'/evaluation/run/adjustments',query:{}})
    expect(evaluationLegacyTarget('/evaluation/assignments',{})).toEqual({path:'/evaluation/run/assignments',query:{}})
    expect(evaluationLegacyTarget('/evaluation/defenses',{})).toEqual({path:'/evaluation/run/defenses',query:{period:'month'}})
    expect(evaluationLegacyTarget('/evaluation/revisions',{})).toEqual({path:'/evaluation/results/revisions',query:{}})
  })

  it('非旧地址不做重定向', () => {
    expect(evaluationLegacyTarget('/evaluation/results',{})).toBeUndefined()
    expect(evaluationLegacyTarget('/evaluation/run',{})).toBeUndefined()
    expect(evaluationLegacyTarget('/evaluation',{period:'month'})).toBeUndefined()
    expect(evaluationLegacyTarget('/dashboard',{})).toBeUndefined()
  })
})

describe('评价与答辩的周期切换', () => {
  it('默认季度，只有 period=month 才显示月度', () => {
    expect(evaluationPeriod({})).toBe('quarter')
    expect(evaluationPeriod({period:'month'})).toBe('month')
    expect(evaluationPeriod({period:'quarter'})).toBe('quarter')
    expect(defensePeriod({})).toBe('quarter')
    expect(defensePeriod({period:'month'})).toBe('month')
  })

  it('切换周期时保留其他筛选条件', () => {
    expect(withPeriod({month:'2026-12',employeeId:'3'},'quarter')).toEqual({month:'2026-12',employeeId:'3',period:'quarter'})
    expect(withPeriod({period:'quarter'},'month')).toEqual({period:'month'})
  })

  it('结果中心默认结果页签，带 tab=import 时进入历史导入', () => {
    expect(resultsTab({})).toBe('list')
    expect(resultsTab({tab:'import'})).toBe('import')
    expect(resultsTab({tab:'other'})).toBe('list')
  })
})
