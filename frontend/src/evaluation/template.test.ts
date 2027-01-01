import {describe,expect,it} from 'vitest'
import {emptyTemplate} from './model'
import {defaultDueAt,dueAtText,normalizeDueAt,schemesOfPeriod,templatePayload,visibleTemplateFields} from './template'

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

  it('模板提交只含维度权重与四维子权重，不再携带考试场次/任务成果明细',()=>{
    const payload=templatePayload('MONTH',emptyTemplate())
    expect(payload).not.toHaveProperty('examSourceWeights')
    expect(payload).not.toHaveProperty('taskSourceWeights')
    expect(Object.keys(payload)).not.toContain('examSourceWeights')
    expect(Object.keys(payload)).not.toContain('taskSourceWeights')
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

  it('整场截止时间是具体年月日时分，留空按本周期最后一天兜底',()=>{
    expect(dueAtText(null)).toBe('未设置（按本周期最后一天 23:59:59）')
    expect(dueAtText(undefined)).toBe('未设置（按本周期最后一天 23:59:59）')
    expect(dueAtText('')).toBe('未设置（按本周期最后一天 23:59:59）')
    expect(dueAtText('2027-12-20T18:30:00')).toBe('2027-12-20 18:30:00')
    // 后端 Timestamp 序列化出的 ISO 串要能被日期时间选择器原样回填。
    expect(normalizeDueAt('2027-12-20T18:30:00.000+08:00')).toBe('2027-12-20 18:30:00')
    expect(normalizeDueAt('2027-12-20T18:30:00')).toBe('2027-12-20 18:30:00')
    expect(normalizeDueAt(null)).toBe('')
    // 默认值预填该周期最后一天 23:59:59：月度=当月最后一天，季度=季末月最后一天（含闰年 2 月）。
    expect(defaultDueAt(2027,12,'MONTH')).toBe('2027-12-31T23:59:59')
    expect(defaultDueAt(2027,11,'MONTH')).toBe('2027-11-30T23:59:59')
    expect(defaultDueAt(2028,2,'MONTH')).toBe('2028-02-29T23:59:59')
    expect(defaultDueAt(2027,10,'QUARTER')).toBe('2027-12-31T23:59:59')
    expect(defaultDueAt(2027,4,'QUARTER')).toBe('2027-06-30T23:59:59')
    // 模板本身不保存截止时间：只在应用模板时作为方案参数提交。
    expect(Object.keys(emptyTemplate())).not.toContain('qualitativeDueDay')
    expect(Object.keys(emptyTemplate())).not.toContain('dueAt')
    expect(Object.keys(emptyTemplate())).not.toContain('dueDay')
  })
})
