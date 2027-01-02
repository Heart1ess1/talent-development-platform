import {describe,expect,it} from 'vitest'
import {detailCapText,detailComponents,detailEffectiveText,detailPeriodLabel,schemeDetailRows,schemeQualitativeDetail,templateDetailRows} from './detail'

const quarterTemplate:any={period_type:'QUARTER',status:'ACTIVE',applied_count:2,quarter_bonus_cap:8,quarter_deduction_cap:6,bonus_cap:10,deduction_cap:10,creator_name:'张三',updater_name:'李四',updated_at:'2026-12-01 10:00:00',exam_enabled:true,exam_weight:30,exam_max_score:100,task_enabled:true,task_weight:20,task_max_score:100,station_enabled:true,station_weight:15,station_max_score:100,station_aggregation_mode:'PRIMARY_STATION',skill_mentor_enabled:true,skill_mentor_weight:15,skill_mentor_max_score:100,tech_manager_enabled:true,tech_manager_weight:10,tech_manager_max_score:100,area_manager_enabled:false,area_manager_weight:0,area_manager_max_score:100,class_teacher_enabled:false,class_teacher_weight:0,class_teacher_max_score:100,defense_enabled:true,defense_weight:10,defense_max_score:100}

describe('评价详情格式化',()=>{
  it('区分月度与季度周期',()=>{
    expect(detailPeriodLabel(quarterTemplate)).toBe('季度')
    expect(detailPeriodLabel({period_type:'MONTH'})).toBe('月度')
    expect(detailEffectiveText({period_type:'QUARTER',effective_quarter:'2026-Q1'})).toBe('2026-Q1')
    expect(detailEffectiveText({period_type:'MONTH',effective_month:'2026-04-01'})).toBe('2026-04')
  })

  it('季度模板展示季度加扣分上限',()=>{
    expect(detailCapText(quarterTemplate)).toBe('加分 8 分 / 扣分 6 分')
    expect(detailCapText({period_type:'MONTH',bonus_cap:10,deduction_cap:5})).toBe('加分 10 分 / 扣分 5 分')
  })

  it('只列出启用的评分项并带权重与满分',()=>{
    const rows=detailComponents(quarterTemplate)
    expect(rows.map(x=>x.code)).toEqual(['EXAM','TASK','STATION','SKILL_MENTOR','TECH_MANAGER','DEFENSE'])
    expect(rows.find(x=>x.code==='EXAM')).toMatchObject({weight:30,maxScore:100})
    expect(rows.find(x=>x.code==='STATION')?.aggregation).toBe('主站计分')
  })

  it('模板详情包含周期与应用次数，不再展示模板侧加扣分上限',()=>{
    const labels=templateDetailRows(quarterTemplate).map(x=>x.label)
    expect(labels).toEqual(expect.arrayContaining(['周期类型','状态','已应用方案','更新人']))
    // 加减分上限属于本场方案配置，模板不再承载。
    expect(labels).not.toContain('加扣分上限')
  })

  it('方案详情包含加扣分上限、生效周期、版本、发布人与发布时间',()=>{
    const rows=schemeDetailRows({...quarterTemplate,effective_quarter:'2026-Q1',version:3,status:'PUBLISHED',template_name:'季度模板',batch_name:'2026届',publisher_name:'王五',published_at:'2026-01-02 09:30:00'})
    expect(rows).toEqual(expect.arrayContaining([
      {label:'生效周期',value:'2026-Q1'},
      {label:'版本',value:'V3'},
      {label:'状态',value:'当前生效'},
      {label:'加扣分上限',value:'加分 8 分 / 扣分 6 分'},
      {label:'发布人',value:'王五'},
      {label:'发布时间',value:'2026-01-02 09:30:00'}
    ]))
  })

  it('方案详情头部展示整场截止时间',()=>{
    const rows=schemeDetailRows({...quarterTemplate,status:'PUBLISHED',due_at:'2026-03-31T23:59:59'})
    expect(rows).toEqual(expect.arrayContaining([{label:'整场截止时间',value:'2026-03-31 23:59:59'}]))
  })

  it('方案详情只读展示定性四维子权重、k、推送角色与标签能力',()=>{
    const detail=schemeQualitativeDetail({...quarterTemplate,qualitative_enabled:true,qualitative_weight:20,qualitative_adjust_k:0.8,due_at:'2026-03-31T23:59:59',
      qualitativeDimensions:[
        {dimensionCode:'PROFESSIONAL',label:'专业技术',weight:30},
        {dimensionCode:'SITE_SERVICE',label:'现场服务',weight:30},
        {dimensionCode:'INNOVATION',label:'改善创新',weight:20},
        {dimensionCode:'HSE',label:'健康与安全管理',weight:20}
      ],
      qualitativeRoles:[{roleCode:'STATION_MANAGER',tagEnabled:false},{roleCode:'TECH_MANAGER',tagEnabled:true}]})
    expect(detail.enabled).toBe(true)
    expect(detail.configured).toBe(true)
    expect(detail.adjustK).toBe(0.8)
    expect(detail.dimensionTotal).toBe(100)
    expect(detail.dimensions.map(x=>x.label)).toEqual(['专业技术','现场服务','改善创新','健康与安全管理'])
    expect(detail.roles).toEqual([{code:'STATION_MANAGER',label:'站长',tagEnabled:false},{code:'TECH_MANAGER',label:'技管导师',tagEnabled:true}])
    expect(detail.dueAt).toBe('2026-03-31 23:59:59')
    expect(detail.hint).toBe('')
  })

  it('模板启用了定性评价但方案侧没配子权重时给出明确提示',()=>{
    const detail=schemeQualitativeDetail({...quarterTemplate,qualitative_enabled:true,qualitative_weight:20,qualitativeDimensions:[],qualitativeRoles:[]})
    expect(detail.configured).toBe(false)
    expect(detail.hint).toContain('没有配置四维子权重或推送角色')
    expect(schemeQualitativeDetail({...quarterTemplate,qualitative_enabled:false}).enabled).toBe(false)
  })
})
