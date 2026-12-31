import {describe,expect,it} from 'vitest'
import {componentDefinitions,componentLabels,componentStatusLabels,emptyTemplate,scoreText} from './model'
import {detailComponents} from './detail'
import {panelComponents} from './panel'
import {templatePayload} from './template'

const eightTemplate:any={period_type:'MONTH',exam_enabled:true,exam_weight:20,exam_max_score:100,task_enabled:true,task_weight:30,task_max_score:100,station_enabled:true,station_weight:15,station_max_score:100,skill_mentor_enabled:true,skill_mentor_weight:10,skill_mentor_max_score:100,tech_manager_enabled:true,tech_manager_weight:10,tech_manager_max_score:100,area_manager_enabled:true,area_manager_weight:15,area_manager_max_score:100,class_teacher_enabled:false,class_teacher_weight:0,class_teacher_max_score:100,defense_enabled:false,defense_weight:0,defense_max_score:100}

describe('评价维度基线八维，定性评价为可选第九维',()=>{
  it('维度定义按业务顺序展示，定性评价在班主任与答辩之间',()=>{
    expect(componentDefinitions.map(x=>x.code)).toEqual(['EXAM','TASK','STATION','SKILL_MENTOR','TECH_MANAGER','AREA_MANAGER','CLASS_TEACHER','QUALITATIVE','DEFENSE'])
    expect(componentLabels.CLASS_TEACHER).toBe('班主任评价')
    expect(componentLabels.STATION).toBe('站长评价')
    expect(componentLabels.QUALITATIVE).toBe('定性评价')
  })

  it('模板默认八维且启用项权重合计100%，班主任与定性评价默认不启用',()=>{
    const value=emptyTemplate()
    expect(Object.keys(value)).not.toContain('dimensionVersion')
    expect(Object.keys(value)).not.toContain('mentorEnabled')
    expect(Object.keys(value)).not.toContain('trainingEnabled')
    expect(value.classTeacherEnabled).toBe(false)
    expect(value.classTeacherWeight).toBe(0)
    expect(value.qualitativeEnabled).toBe(false)
    expect(value.qualitativeWeight).toBe(0)
    expect(value.qualitativeAdjustK).toBe(1)
    expect(Object.keys(value)).not.toContain('qualitativeDueDay')
    expect(value.qualitativeDimensions).toEqual([])
    expect(value.qualitativeRoles).toEqual([])
    const total=value.examWeight+value.taskWeight+value.stationWeight+value.skillMentorWeight+value.techManagerWeight+value.areaManagerWeight+value.classTeacherWeight+value.qualitativeWeight+value.defenseWeight
    expect(total).toBe(100)
  })

  it('只读详情按八维展示启用项与聚合方式，不含旧六维字段',()=>{
    const row={...eightTemplate,class_teacher_enabled:true,class_teacher_weight:0}
    const rows=detailComponents(row)
    expect(rows.map(x=>x.code)).toEqual(['EXAM','TASK','STATION','SKILL_MENTOR','TECH_MANAGER','AREA_MANAGER','CLASS_TEACHER'])
    expect(rows.find(x=>x.code==='SKILL_MENTOR')?.aggregation).toBe('员工档案指定评分人')
    expect(rows.find(x=>x.code==='CLASS_TEACHER')?.aggregation).toBe('按带班班级培训管理员平均')
    const legacy={...row,mentor_enabled:true,mentor_weight:20,training_enabled:true,training_weight:20}
    expect(detailComponents(legacy).map(x=>x.code)).not.toContain('MENTOR')
    expect(detailComponents(legacy).map(x=>x.code)).not.toContain('TRAINING')
  })

  it('班主任评价是人工评分项，不再有待指派状态',()=>{
    const detail:any={period:'MONTH',periodKey:'2026-12',components:[{code:'CLASS_TEACHER',enabled:true,weight:10,fullScore:100,sourceType:'MANUAL',sourceScore:null,effectiveScore:null,weightedScore:null,status:'PENDING',breakdown:[{evaluatorId:9,evaluatorName:'培训管理员甲',score:null,comment:null,status:'PENDING',canEvaluate:true}],submittedCount:0,requiredCount:1}]}
    const rows=panelComponents(detail)
    expect(rows[0]?.status).toBe('PENDING')
    expect(rows[0]?.sourceType).toBe('MANUAL')
    expect(componentStatusLabels.DEFERRED).toBeUndefined()
    expect(componentStatusLabels.PENDING).toBe('待评分')
  })

  it('模板提交参数包含八维字段、定性评价字段与周期字段',()=>{
    const payload=templatePayload('MONTH',emptyTemplate())
    expect(payload.periodType).toBe('MONTH')
    expect(Object.keys(payload)).not.toContain('dimensionVersion')
    expect(Object.keys(payload)).not.toContain('quarterBonusCap')
    expect(Object.keys(payload)).toEqual(expect.arrayContaining(['skillMentorEnabled','techManagerEnabled','areaManagerEnabled','classTeacherEnabled','qualitativeEnabled','qualitativeDimensions','qualitativeRoles']))
  })

  it('零分与空成绩保持不同',()=>{expect(scoreText(0)).toBe('0.00');expect(scoreText(null)).toBe('—')})
})
