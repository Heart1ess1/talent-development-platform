import {describe,expect,it} from 'vitest'
import {emptyTemplate} from './model'
import {dueDayText,schemesOfPeriod,templatePayload,visibleTemplateFields} from './template'

describe('模板配置按周期严格分开',()=>{
  it('月度模板提交不包含季度专属字段',()=>{
    const payload=templatePayload('MONTH',emptyTemplate())
    expect(payload.periodType).toBe('MONTH')
    expect(payload).toHaveProperty('bonusCap')
    expect(payload).toHaveProperty('deductionCap')
    expect(payload).not.toHaveProperty('quarterBonusCap')
    expect(payload).not.toHaveProperty('quarterDeductionCap')
    expect(payload).not.toHaveProperty('quarterMonth1Weight')
    expect(payload).not.toHaveProperty('quarterMonth2Weight')
    expect(payload).not.toHaveProperty('quarterMonth3Weight')
  })

  it('季度模板提交不包含月度专属字段',()=>{
    const payload=templatePayload('QUARTER',emptyTemplate())
    expect(payload.periodType).toBe('QUARTER')
    expect(payload).toHaveProperty('quarterBonusCap')
    expect(payload).toHaveProperty('quarterDeductionCap')
    expect(payload).not.toHaveProperty('bonusCap')
    expect(payload).not.toHaveProperty('deductionCap')
  })

  it('表单可见字段不跨周期混显',()=>{
    const month=visibleTemplateFields('MONTH')
    expect(month).toContain('monthCaps')
    expect(month).toContain('stationAggregationMode')
    expect(month).not.toContain('quarterCaps')
    expect(month).not.toContain('quarterMonthWeights')
    const quarter=visibleTemplateFields('QUARTER')
    expect(quarter).toContain('quarterCaps')
    expect(quarter).toContain('quarterMonthWeights')
    expect(quarter).not.toContain('monthCaps')
    expect(quarter).not.toContain('stationAggregationMode')
  })

  it('模板列表与方案列表按当前周期过滤',()=>{
    const schemes=[{id:1,period_type:'MONTH'},{id:2,period_type:'QUARTER'},{id:3}]
    expect(schemesOfPeriod(schemes,'MONTH').map(x=>x.id)).toEqual([1,3])
    expect(schemesOfPeriod(schemes,'QUARTER').map(x=>x.id)).toEqual([2])
  })

  it('整场截止日只描述方案，留空按周期末兜底',()=>{
    expect(dueDayText('MONTH',null)).toBe('月末（默认）')
    expect(dueDayText('QUARTER',undefined)).toBe('季末月末（默认）')
    expect(dueDayText('MONTH',10)).toBe('当月第 10 日')
    expect(dueDayText('QUARTER',28)).toBe('季末月第 28 日')
    expect(dueDayText('MONTH','')).toBe('月末（默认）')
    // 模板本身不保存截止日：截止日只在应用模板时作为方案参数提交。
    expect(Object.keys(emptyTemplate())).not.toContain('qualitativeDueDay')
    expect(Object.keys(emptyTemplate())).not.toContain('dueDay')
  })
})
