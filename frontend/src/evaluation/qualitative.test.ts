import {describe,expect,it} from 'vitest'
import {componentBlockedByRole,qualitativeBreakdown,qualitativeBreakdownText,qualitativeConflicts,qualitativeDetailRequest,qualitativeDimensionDefinitions,qualitativeDimensionText,qualitativeDimensionTotal,qualitativePortraitRequest,qualitativePortraitText,qualitativeProgress,qualitativePushRoles,qualitativeScoreBody,qualitativeTagBody,qualitativeTagCatalogRequest,qualitativeTagLimit,qualitativeTagsOfKind,qualitativeTagSummary,qualitativeTaskRequest,qualitativeTotal,qualitativeValidationError,roleBlockedByComponent,type QualitativeTag} from './qualitative'
import {emptyTemplate} from './model'

function editor(patch:any={}){
  return {
    ...emptyTemplate(),
    qualitativeEnabled:true,
    qualitativeWeight:20,
    stationEnabled:false,areaManagerEnabled:false,skillMentorEnabled:false,techManagerEnabled:false,classTeacherEnabled:false,
    qualitativeDimensions:[
      {dimensionCode:'PROFESSIONAL',label:'专业技术',weight:25},
      {dimensionCode:'SITE_SERVICE',label:'现场服务',weight:25},
      {dimensionCode:'INNOVATION',label:'改善创新',weight:25},
      {dimensionCode:'HSE',label:'健康与安全管理',weight:25}
    ],
    qualitativeRoles:[{roleCode:'STATION_MANAGER',tagEnabled:false}],
    qualitativeDueDay:10,
    qualitativeAdjustK:1,
    ...patch
  }
}

describe('定性评价模板配置',()=>{
  it('四维与五角色的口径与后端一致',()=>{
    expect(qualitativeDimensionDefinitions.map(x=>x.code)).toEqual(['PROFESSIONAL','SITE_SERVICE','INNOVATION','HSE'])
    expect(qualitativePushRoles.map(x=>x.code)).toEqual(['STATION_MANAGER','AREA_MANAGER','SKILL_MENTOR','TECH_MANAGER','TRAINING_ADMIN'])
    expect(qualitativePushRoles.find(x=>x.code==='TRAINING_ADMIN')?.componentCode).toBe('CLASS_TEACHER')
  })

  it('子权重合计按两位小数计算，能区分99/100/101',()=>{
    expect(qualitativeDimensionTotal([{weight:24},{weight:25},{weight:25},{weight:25}])).toBe(99)
    expect(qualitativeDimensionTotal([{weight:25},{weight:25},{weight:25},{weight:25}])).toBe(100)
    expect(qualitativeDimensionTotal([{weight:33.33},{weight:33.33},{weight:33.33},{weight:0.01}])).toBe(100)
    expect(qualitativeDimensionTotal([{weight:26},{weight:25},{weight:25},{weight:25}])).toBe(101)
  })

  it('未勾选定性评价时一律不校验，也不置灰',()=>{
    const disabled=editor({qualitativeEnabled:false,qualitativeDimensions:[],qualitativeRoles:[],stationEnabled:true,qualitativeDueDay:31,qualitativeAdjustK:9})
    expect(qualitativeValidationError(disabled)).toBeNull()
    expect(qualitativeConflicts(disabled)).toEqual([])
    expect(componentBlockedByRole(disabled,'STATION')).toBe(false)
  })

  it('内层子权重缺失、为0、合计99或101都会被拦下',()=>{
    expect(qualitativeValidationError(editor({qualitativeDimensions:[]}))).toContain('请完整配置定性评价四项子权重')
    expect(qualitativeValidationError(editor({qualitativeDimensions:[{dimensionCode:'PROFESSIONAL',weight:0},{dimensionCode:'SITE_SERVICE',weight:25},{dimensionCode:'INNOVATION',weight:25},{dimensionCode:'HSE',weight:50}]}))).toContain('必须大于0')
    const ninetyNine=editor({qualitativeDimensions:[{dimensionCode:'PROFESSIONAL',weight:24},{dimensionCode:'SITE_SERVICE',weight:25},{dimensionCode:'INNOVATION',weight:25},{dimensionCode:'HSE',weight:25}]})
    expect(qualitativeValidationError(ninetyNine)).toBe('定性评价四项子权重合计必须为100%，当前 99%')
    const hundredOne=editor({qualitativeDimensions:[{dimensionCode:'PROFESSIONAL',weight:26},{dimensionCode:'SITE_SERVICE',weight:25},{dimensionCode:'INNOVATION',weight:25},{dimensionCode:'HSE',weight:25}]})
    expect(qualitativeValidationError(hundredOne)).toBe('定性评价四项子权重合计必须为100%，当前 101%')
  })

  it('至少需要一个推送角色',()=>{
    expect(qualitativeValidationError(editor({qualitativeRoles:[]}))).toContain('至少需要勾选一个推送角色')
  })

  it('角色与同一批评分人的既有维度同时启用时报冲突且一次列全',()=>{
    const value=editor({stationEnabled:true,classTeacherEnabled:true,qualitativeRoles:[{roleCode:'STATION_MANAGER',tagEnabled:false},{roleCode:'AREA_MANAGER',tagEnabled:true},{roleCode:'TRAINING_ADMIN',tagEnabled:false}]})
    expect(qualitativeConflicts(value).map(x=>`${x.roleLabel} → ${x.componentLabel}`)).toEqual(['站长 → 站长评价','培训管理员 → 班主任评价'])
    const message=qualitativeValidationError(value)||''
    expect(message).toContain('无法保存')
    expect(message).toContain('站长 → 站长评价')
    expect(message).toContain('培训管理员 → 班主任评价')
  })

  it('合法交叉组合不误拦',()=>{
    // 站长评价启用，但定性只勾区域经理。
    expect(qualitativeValidationError(editor({stationEnabled:true,qualitativeRoles:[{roleCode:'AREA_MANAGER',tagEnabled:false}]}))).toBeNull()
    // 定性勾站长，但站长评价关闭。
    expect(qualitativeValidationError(editor({stationEnabled:false}))).toBeNull()
    // 定性勾站长，启用的是区域经理维度。
    expect(qualitativeValidationError(editor({stationEnabled:false,areaManagerEnabled:true}))).toBeNull()
  })

  it('冲突置灰双向联动',()=>{
    const conflict=editor({stationEnabled:true})
    expect(componentBlockedByRole(conflict,'STATION')).toBe(true)
    expect(componentBlockedByRole(conflict,'AREA_MANAGER')).toBe(false)
    expect(roleBlockedByComponent(conflict,'STATION_MANAGER')).toBe(true)
    expect(roleBlockedByComponent(conflict,'TECH_MANAGER')).toBe(false)
    expect(componentBlockedByRole(editor({stationEnabled:false}),'STATION')).toBe(false)
  })

  it('截止日与调整系数在范围内才通过',()=>{
    expect(qualitativeValidationError(editor({qualitativeDueDay:1}))).toBeNull()
    expect(qualitativeValidationError(editor({qualitativeDueDay:28}))).toBeNull()
    expect(qualitativeValidationError(editor({qualitativeDueDay:0}))).toContain('1~28')
    expect(qualitativeValidationError(editor({qualitativeDueDay:29}))).toContain('1~28')
    expect(qualitativeValidationError(editor({qualitativeAdjustK:0}))).toBeNull()
    expect(qualitativeValidationError(editor({qualitativeAdjustK:1}))).toBeNull()
    expect(qualitativeValidationError(editor({qualitativeAdjustK:-0.1}))).toContain('0~1')
    expect(qualitativeValidationError(editor({qualitativeAdjustK:1.1}))).toContain('0~1')
  })

  it('打分页请求按周期区分，四维总分按子权重加权',()=>{
    expect(qualitativeTaskRequest('MONTH',7)).toEqual({url:'/evaluation/qualitative/task',params:{taskId:7,period:'MONTH'}})
    expect(qualitativeTaskRequest('QUARTER',7).params.period).toBe('QUARTER')
    const rows=[{score:90,weight:30},{score:80,weight:30},{score:70,weight:20},{score:60,weight:20}]
    // 27 + 24 + 14 + 12 = 77
    expect(qualitativeTotal(rows)).toBe(77)
    expect(qualitativeTotal([...rows.slice(0,3),{score:null,weight:20}])).toBeNull()
    expect(qualitativeTotal([])).toBeNull()
  })

  it('提交体只带四项得分，空评语按 null 传',()=>{
    const body=qualitativeScoreBody('QUARTER',9,[{dimensionCode:'PROFESSIONAL',score:88}],'  ')
    expect(body).toEqual({taskId:9,period:'QUARTER',scores:[{dimensionCode:'PROFESSIONAL',score:88}],comment:null})
    expect(qualitativeScoreBody('MONTH',9,[],' 表现稳定 ').comment).toBe('表现稳定')
  })

  it('算分明细展示 raw / 板块均值 / k / 平衡后得分与样本数',()=>{
    const item={code:'QUALITATIVE',rawScore:'85.00',classAverage:'87.50',sampleCount:2,adjustK:'0.30',balancedScore:'86.75',businessUnitName:'机动车',submittedCount:2,requiredCount:3}
    expect(qualitativeBreakdownText(item)).toBe('板块 机动车 · 个人 raw 85.00 · 板块均值 87.50 · k 0.30 · 平衡后 86.75（样本 2 人）')
    expect(qualitativeBreakdown(item)?.balancedScore).toBe(86.75)
    expect(qualitativeBreakdown(item)?.pendingCount).toBe(1)
    // 非定性维度不展示这套口径
    expect(qualitativeBreakdown({code:'EXAM'})).toBeNull()
    expect(qualitativeBreakdownText({code:'EXAM'})).toBe('')
    // 还没有人打分：raw 与板块均值留空，进度仍显示应评人数
    expect(qualitativeBreakdownText({code:'QUALITATIVE',businessUnitName:null,submittedCount:0,requiredCount:2})).toBe('板块 未分配板块 · 个人 raw — · 板块均值 — · k — · 平衡后 —（样本 0 人）')
  })

  it('打分进度文案为已打 N / 应评 M 与未打分人数',()=>{
    expect(qualitativeProgress({code:'QUALITATIVE',submittedCount:2,requiredCount:3})?.text).toBe('已打 2 / 应评 3 · 1 人未打分')
    expect(qualitativeProgress({code:'QUALITATIVE',submittedCount:3,requiredCount:3})?.text).toBe('已打 3 / 应评 3')
    expect(qualitativeProgress({code:'QUALITATIVE',submittedCount:0,requiredCount:0})?.text).toBe('已打 0 / 应评 0')
    expect(qualitativeProgress({code:'EXAM'})).toBeNull()
  })

  it('明细请求按周期带月或季度',()=>{
    expect(qualitativeDetailRequest('MONTH',7,{month:'2027-12'})).toEqual({url:'/evaluation/qualitative/detail',params:{employeeId:7,period:'MONTH',month:'2027-12'}})
    expect(qualitativeDetailRequest('QUARTER',7,{month:'2027-12',quarter:'2027-Q4'}).params).toEqual({employeeId:7,period:'QUARTER',quarter:'2027-Q4'})
  })

  it('标签按方向分开取，正反互不互斥且各上限5',()=>{
    const tags:QualitativeTag[]=[{tagItemId:1,tagKind:'POSITIVE',label:'主动担当'},{tagItemId:2,tagKind:'NEGATIVE',label:'安全待加强'},{tagItemId:3,tagKind:'POSITIVE',label:'服务意识强'}]
    expect(qualitativeTagsOfKind(tags,'POSITIVE')).toEqual([1,3])
    expect(qualitativeTagsOfKind(tags,'NEGATIVE')).toEqual([2])
    expect(qualitativeTagsOfKind(null,'POSITIVE')).toEqual([])
    expect(qualitativeTagLimit).toBe(5)
  })

  it('标签提交体带方向，空数组表示清空，且不带任何分数',()=>{
    expect(qualitativeTagBody('MONTH',9,[1,3],[2])).toEqual({taskId:9,period:'MONTH',tags:[{tagKind:'POSITIVE',tagItemId:1},{tagKind:'POSITIVE',tagItemId:3},{tagKind:'NEGATIVE',tagItemId:2}]})
    expect(qualitativeTagBody('QUARTER',9,[],[]).tags).toEqual([])
    expect(Object.keys(qualitativeTagBody('MONTH',9,[1],[]))).not.toContain('scores')
  })

  it('标签维护与画像请求走 evaluation 侧接口',()=>{
    expect(qualitativeTagCatalogRequest()).toEqual({url:'/evaluation/qualitative/tags',params:{includeDisabled:true}})
    expect(qualitativePortraitRequest(7)).toEqual({url:'/evaluation/qualitative/portrait',params:{employeeId:7,limit:6}})
  })

  it('画像区块把同一标签的多个来源合并，保留评分人',()=>{
    const merged=qualitativeTagSummary([{tagItemId:1,label:'主动担当',reviewerName:'张站长'},{tagItemId:1,label:'主动担当',reviewerName:'李导师'},{tagItemId:2,label:'服务意识强',reviewerName:'张站长'}])
    expect(merged.map(x=>x.text)).toEqual(['主动担当（张站长、李导师）','服务意识强（张站长）'])
    expect(qualitativeTagSummary(null)).toEqual([])
  })

  it('画像一行说明与四维均分按固定顺序展示',()=>{
    expect(qualitativePortraitText({businessUnitName:'机动车',rawScore:'85.00',classAverage:'87.50',adjustK:'0.30',finalScore:'86.75',sampleCount:2}))
      .toBe('板块 机动车 · 个人 raw 85.00 · 板块均值 87.50 · k 0.30 · 平衡后 86.75（样本 2 人）')
    const dimensions=[{dimensionCode:'HSE',score:'88.00'},{dimensionCode:'PROFESSIONAL',score:'90'}]
    expect(qualitativeDimensionText(dimensions)).toEqual(['专业技术 90.00','现场服务 —','改善创新 —','健康与安全管理 88.00'])
  })
})
