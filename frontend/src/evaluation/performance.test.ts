import {describe,expect,it} from 'vitest'
import {filterPerformanceMembers,performanceBase,performanceGradeText,performancePeriodText,performanceQuery,validPerformanceRatios,type PerformanceMember} from './performance'

describe('monthly performance form and result presentation',()=>{
  it('requires explicit percentages, exact total and two decimal places',()=>{
    expect(validPerformanceRatios([undefined,undefined,undefined])).toBe(false)
    expect(validPerformanceRatios([33.33,33.33,33.34])).toBe(true)
    expect(validPerformanceRatios([0,0,100])).toBe(true)
    for(const v of [[20,70,9.99],[-1,100,1],[20.001,69.999,10],[NaN,70,30]])expect(validPerformanceRatios(v)).toBe(false)
  })
  it('filters display rows without changing the grading cohort',()=>{
    const rows=[{employee_id:1,employee_no:'001',employee_name:'张三',participating:true,final_score:0,grade:'B'},{employee_id:2,employee_no:'002',employee_name:'李四',participating:false,final_score:null}] as PerformanceMember[]
    expect(filterPerformanceMembers(rows,'001','B')).toHaveLength(1)
    expect(filterPerformanceMembers(rows,'','EXCLUDED')).toHaveLength(1)
    expect(rows).toHaveLength(2)
    expect(performanceGradeText({performance_pending:true})).toBe('未划分')
    expect(performanceGradeText({performance_grade:'A',performance_pending:true})).toBe('A')
  })
})

describe('绩效划分月度/季度共用同一套面板',()=>{
  it('月度与季度使用各自的独立接口与周期参数',()=>{
    expect(performanceBase('month')).toBe('/evaluation/performance')
    expect(performanceBase('quarter')).toBe('/evaluation/quarter/performance')
    expect(performanceQuery('month','2026-12',undefined)).toEqual({month:'2026-12'})
    expect(performanceQuery('quarter',undefined,'2026-Q4')).toEqual({quarter:'2026-Q4'})
  })

  it('周期文案与比例校验规则一致',()=>{
    expect(performancePeriodText('month')).toBe('月度')
    expect(performancePeriodText('quarter')).toBe('季度')
    expect(validPerformanceRatios([20,70,10])).toBe(true)
    expect(validPerformanceRatios([50,50,0])).toBe(true)
    expect(validPerformanceRatios([20,70,20])).toBe(false)
    expect(validPerformanceRatios([20,-1,81])).toBe(false)
    expect(validPerformanceRatios([33.333,33.333,33.334])).toBe(false)
  })
})
