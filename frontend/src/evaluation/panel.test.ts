import {describe,expect,it} from 'vitest'
import {adjustmentRequest,candidatesRequest,detailRequest,generateRequest,manualEntryKey,panelComponents,parseQuarterKey,periodKey,quarterKey,submitRequest} from './panel'

const monthDetail:any={
  period:'MONTH',periodKey:'2026-12',
  components:[
    {code:'EXAM',enabled:true,weight:20,fullScore:100,sourceType:'AUTO',sourceScore:88,effectiveScore:88,weightedScore:17.6,status:'AUTOMATIC',breakdown:[{sourceId:1,name:'考试一',scorePercent:88,weight:100,contribution:88,status:'READY'}]},
    {code:'SKILL_MENTOR',enabled:true,weight:20,fullScore:100,sourceType:'MANUAL',sourceScore:90,effectiveScore:90,weightedScore:18,status:'SUBMITTED',breakdown:[{evaluatorId:3,evaluatorName:'技能导师甲',score:90,comment:'稳定',status:'SUBMITTED',canEvaluate:false}],submittedCount:1,requiredCount:1}
  ]
}

const quarterDetail:any={
  period:'QUARTER',periodKey:'2026-Q4',
  components:[
    {code:'EXAM',enabled:true,weight:20,fullScore:100,sourceType:'AUTO',sourceScore:88,weightedScore:17.6,status:'SUBMITTED',breakdown:[{sourceId:1,name:'考试一',scorePercent:88,weight:100,contribution:88,status:'READY'}]},
    {code:'SKILL_MENTOR',enabled:true,weight:20,fullScore:100,sourceType:'MANUAL',sourceScore:90,weightedScore:18,status:'SUBMITTED',breakdown:[{evaluatorId:3,evaluatorName:'技能导师甲',score:90,comment:'稳定',status:'SUBMITTED',canEvaluate:false}],submittedCount:1,requiredCount:1}
  ]
}

describe('月度与季度共用同一套评分面板',()=>{
  it('两种周期的详情归一成相同评分项结构',()=>{
    const monthRows=panelComponents(monthDetail)
    const quarterRows=panelComponents(quarterDetail)
    expect(monthRows.map(x=>x.code)).toEqual(quarterRows.map(x=>x.code))
    expect(monthRows.map(x=>[x.code,x.enabled,x.weight,x.fullScore,x.sourceScore])).toEqual(quarterRows.map(x=>[x.code,x.enabled,x.weight,x.fullScore,x.sourceScore]))
    expect(quarterRows.find(x=>x.code==='EXAM')?.effectiveScore).toBe(88)
    expect(quarterRows.find(x=>x.code==='SKILL_MENTOR')?.aggregationMode).toBe('AUTO_BY_DAYS')
  })

  it('周期字段与请求参数只在周期键上不同',()=>{
    expect(periodKey('month','2026-12',{year:2026,quarter:4})).toBe('2026-12')
    expect(periodKey('quarter','2026-12',{year:2026,quarter:4})).toBe('2026-Q4')
    expect(detailRequest('month',7,'2026-12',{year:2026,quarter:4})).toEqual({url:'/evaluation/period/detail',params:{employeeId:7,period:'MONTH',month:'2026-12'}})
    expect(detailRequest('quarter',7,'2026-12',{year:2026,quarter:4})).toEqual({url:'/evaluation/period/detail',params:{employeeId:7,period:'QUARTER',quarter:'2026-Q4'}})
    expect(candidatesRequest('month','2026-12',{year:2026,quarter:4}).url).toBe('/evaluation/period/candidates')
    expect(candidatesRequest('quarter','2026-12',{year:2026,quarter:4}).params).toEqual({period:'QUARTER',quarter:'2026-Q4'})
  })

  it('提交与加扣分走同一端点，周期键随周期变化',()=>{
    expect(submitRequest('month','SKILL_MENTOR',7,'2026-12',{year:2026,quarter:4},null,88,'不错')).toEqual({
      url:'/evaluation/period/components/SKILL_MENTOR',
      body:{employeeId:7,period:'MONTH',month:'2026-12',scopeId:null,score:88,comment:'不错'}
    })
    expect(submitRequest('quarter','STATION',7,'2026-12',{year:2026,quarter:4},9,88,'不错').body).toEqual({
      employeeId:7,period:'QUARTER',quarter:'2026-Q4',scopeId:9,score:88,comment:'不错'
    })
    expect(adjustmentRequest('quarter',7,'2026-12',{year:2026,quarter:4},'BONUS',2,'表现突出').body).toMatchObject({period:'QUARTER',quarter:'2026-Q4',type:'BONUS',points:2})
    expect(manualEntryKey('STATION',9)).toBe('STATION:9')
    expect(manualEntryKey('CLASS_TEACHER')).toBe('CLASS_TEACHER:0')
  })

  it('生成汇总按周期选择对应接口',()=>{
    expect(generateRequest('month','2026-12',{year:2026,quarter:4}).url).toBe('/evaluation/summaries/generate-month')
    expect(generateRequest('quarter','2026-12',{year:2026,quarter:4})).toEqual({url:'/evaluation/summaries/generate-quarter',params:{year:2026,quarter:4}})
  })

  it('季度键可解析与回写',()=>{
    expect(quarterKey({year:2026,quarter:4})).toBe('2026-Q4')
    expect(parseQuarterKey('2026-Q4')).toEqual({year:2026,quarter:4})
  })
})
