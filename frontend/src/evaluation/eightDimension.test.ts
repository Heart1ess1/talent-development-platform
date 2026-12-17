import {describe,expect,it} from 'vitest'
import {componentDefinitions,componentLabels,componentStatusLabels,definitionsOf,emptyTemplate,legacyComponentDefinitions,scoreText} from './model'
import {detailComponents,detailDimensionText} from './detail'
import {panelComponents,progressText} from './panel'

const eightTemplate:any={dimension_version:2,period_type:'MONTH',exam_enabled:true,exam_weight:20,exam_max_score:100,task_enabled:true,task_weight:30,task_max_score:100,station_enabled:true,station_weight:15,station_max_score:100,station_aggregation_mode:'AUTO_BY_DAYS',skill_mentor_enabled:true,skill_mentor_weight:10,skill_mentor_max_score:100,tech_manager_enabled:true,tech_manager_weight:10,tech_manager_max_score:100,area_manager_enabled:true,area_manager_weight:15,area_manager_max_score:100,class_teacher_enabled:true,class_teacher_weight:5,class_teacher_max_score:100,defense_enabled:false,defense_weight:0,defense_max_score:100,mentor_enabled:false,mentor_weight:0,mentor_max_score:100,training_enabled:false,training_weight:0,training_max_score:100}

describe('八维评分口径',()=>{
  it('八维定义按业务顺序展示，旧六维定义保持独立',()=>{
    expect(componentDefinitions.map(x=>x.code)).toEqual(['EXAM','TASK','STATION','SKILL_MENTOR','TECH_MANAGER','AREA_MANAGER','CLASS_TEACHER','DEFENSE'])
    expect(legacyComponentDefinitions.map(x=>x.code)).toEqual(['EXAM','TASK','MENTOR','STATION','DEFENSE','TRAINING'])
    expect(definitionsOf(2)).toBe(componentDefinitions)
    expect(definitionsOf(1)).toBe(legacyComponentDefinitions)
    expect(componentLabels.SKILL_MENTOR).toBe('技能导师评价')
    expect(componentLabels.CLASS_TEACHER).toBe('班主任评价')
  })

  it('八维模板详情只显示八维启用项并标注各评分人来源',()=>{
    const rows=detailComponents(eightTemplate)
    expect(rows.map(x=>x.code)).toEqual(['EXAM','TASK','STATION','SKILL_MENTOR','TECH_MANAGER','AREA_MANAGER','CLASS_TEACHER'])
    expect(rows.find(x=>x.code==='SKILL_MENTOR')?.aggregation).toBe('员工档案指定评分人')
    expect(rows.find(x=>x.code==='TECH_MANAGER')?.aggregation).toBe('员工档案指定评分人')
    expect(rows.find(x=>x.code==='AREA_MANAGER')?.aggregation).toBe('按在站站点区域经理平均')
    expect(rows.find(x=>x.code==='CLASS_TEACHER')?.aggregation).toBe('指派规则待定（暂不计分）')
    expect(detailDimensionText(eightTemplate)).toBe('八维（新）')
  })

  it('旧六维模板保持原口径，不会出现八维新增项',()=>{
    const legacy:any={...eightTemplate,dimension_version:1,mentor_enabled:true,mentor_weight:15,training_enabled:true,training_weight:20}
    expect(detailComponents(legacy).map(x=>x.code)).toEqual(['EXAM','TASK','MENTOR','STATION','TRAINING'])
    expect(detailDimensionText(legacy)).toBe('六维（旧口径）')
  })

  it('班主任评价待指派不计入完成度',()=>{
    const detail:any={components:[
      {code:'EXAM',enabled:true,weight:100,status:'AUTOMATIC',sourceScore:90,effectiveScore:90,fullScore:100,sourceType:'AUTO',overrideScore:null,weightedScore:90},
      {code:'CLASS_TEACHER',enabled:true,weight:5,status:'DEFERRED',sourceScore:null,effectiveScore:null,fullScore:100,sourceType:'MANUAL',overrideScore:null,weightedScore:null,deferred:true}
    ]}
    const rows=panelComponents(detail)
    expect(rows.find(x=>x.code==='CLASS_TEACHER')?.status).toBe('DEFERRED')
    expect(progressText(detail)).toEqual({completed:2,enabled:2})
    expect(componentStatusLabels.DEFERRED).toBe('待指派')
  })

  it('八维默认模板启用项权重合计100%（不含班主任预留权重）',()=>{
    const value=emptyTemplate()
    expect(value.dimensionVersion).toBe(2)
    expect(value.examWeight+value.taskWeight+value.stationWeight+value.skillMentorWeight+value.techManagerWeight+value.areaManagerWeight+value.defenseWeight).toBe(100)
    expect(value.mentorEnabled).toBe(false)
    expect(value.trainingEnabled).toBe(false)
    expect(value.classTeacherEnabled).toBe(false)
    expect(scoreText(0)).toBe('0.00')
  })
})
