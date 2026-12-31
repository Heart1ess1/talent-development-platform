import {describe,expect,it} from 'vitest'
import {EXAM_MONTH_BUCKETS,examMonthBucket,examMonthBucketLabel,examOptionLabel,examSourceCode,examSourceKind,filterExamOptions} from './examSource'

describe('考试来源与月份归档',()=>{
  it('按 score_month 归入四档，边界月份不串档',()=>{
    expect(examMonthBucket('2026-01-01')).toBe('1-3')
    expect(examMonthBucket('2026-03-31')).toBe('1-3')
    expect(examMonthBucket('2026-04-01')).toBe('4-6')
    expect(examMonthBucket('2026-06-30')).toBe('4-6')
    expect(examMonthBucket('2026-07-01')).toBe('7-9')
    expect(examMonthBucket('2026-09-30')).toBe('7-9')
    expect(examMonthBucket('2026-10-01')).toBe('10-12')
    expect(examMonthBucket('2026-12-31')).toBe('10-12')
    expect(EXAM_MONTH_BUCKETS).toEqual(['1-3','4-6','7-9','10-12'])
  })

  it('缺少或非法考试月份不归档',()=>{
    expect(examMonthBucket(null)).toBeNull()
    expect(examMonthBucket(undefined)).toBeNull()
    expect(examMonthBucket('')).toBeNull()
    expect(examMonthBucket('2026-13-01')).toBeNull()
    expect(examMonthBucket('不是日期')).toBeNull()
  })

  it('月份档位展示为中文月份区间',()=>{
    expect(examMonthBucketLabel('1-3')).toBe('1-3月')
    expect(examMonthBucketLabel('10-12')).toBe('10-12月')
  })

  it('旧数据只有数字 id 时按在线考试计划解析，不回退成历史导入考试',()=>{
    expect(examSourceCode({sourceId:16})).toBe('PLAN:16')
    expect(examSourceCode({id:16})).toBe('PLAN:16')
    expect(examSourceCode({sourceCode:'LEGACY:16',sourceId:16})).toBe('LEGACY:16')
    expect(examSourceCode({sourceCode:'PLAN:16'})).toBe('PLAN:16')
    expect(examSourceCode({})).toBe('')
    expect(examSourceKind('LEGACY:16')).toBe('LEGACY')
    expect(examSourceKind('PLAN:16')).toBe('PLAN')
    expect(examSourceKind(16)).toBe('PLAN')
  })

  it('未选月份档位时返回全部考试',()=>{
    const options=[{sourceCode:'PLAN:1',name:'一月考试',score_month:'2026-01-01'},{sourceCode:'LEGACY:2',name:'七月考试',score_month:'2026-07-01'}]
    expect(filterExamOptions(options,[])).toHaveLength(2)
  })

  it('多选档位叠加过滤，接口给的 monthBucket 优先于 score_month',()=>{
    const options=[
      {sourceCode:'PLAN:1',name:'一月考试',score_month:'2026-01-01'},
      {sourceCode:'LEGACY:2',name:'四月考试',score_month:'2026-04-01'},
      {sourceCode:'PLAN:3',name:'七月考试',score_month:'2026-07-01'},
      {sourceCode:'LEGACY:4',name:'十二月考试',score_month:'2026-12-01',monthBucket:'10-12'}
    ]
    expect(filterExamOptions(options,['1-3']).map(x=>x.sourceCode)).toEqual(['PLAN:1'])
    expect(filterExamOptions(options,['1-3','7-9']).map(x=>x.sourceCode)).toEqual(['PLAN:1','PLAN:3'])
    expect(filterExamOptions(options,['10-12']).map(x=>x.sourceCode)).toEqual(['LEGACY:4'])
    expect(filterExamOptions(options,['4-6','10-12']).map(x=>x.sourceCode)).toEqual(['LEGACY:2','LEGACY:4'])
  })

  it('缺少考试月份的考试不会出现在已筛选列表里',()=>{
    const options=[{sourceCode:'PLAN:1',name:'无月份考试'}]
    expect(filterExamOptions(options,['4-6'])).toHaveLength(0)
  })

  it('下拉文案区分历史导入考试',()=>{
    expect(examOptionLabel({name:'售后上岗资质证考试（图纸默写）',score_month:'2024-06-01',sourceCode:'LEGACY:16'})).toBe('售后上岗资质证考试（图纸默写）（2024-06） · 历史导入')
    expect(examOptionLabel({name:'测试2',score_month:'2026-09-01',sourceCode:'PLAN:17'})).toBe('测试2（2026-09）')
  })
})
