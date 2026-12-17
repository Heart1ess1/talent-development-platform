export type ComponentCode='EXAM'|'TASK'|'MENTOR'|'STATION'|'TRAINING'|'DEFENSE'|'SKILL_MENTOR'|'TECH_MANAGER'|'AREA_MANAGER'|'CLASS_TEACHER'

export interface ComponentDefinition{
  code:ComponentCode
  label:string
  shortLabel:string
  description:string
  enabled:string
  weight:string
  maxScore:string
  /** 班主任评价等暂不计分维度：只保留配置位与权重展示。 */
  deferred?:boolean
}

export interface ScoreComponent{
  code:ComponentCode
  enabled:boolean
  weight:number
  fullScore:number
  sourceType:'AUTO'|'MANUAL'
  sourceScore:number|null
  overrideScore:number|null
  effectiveScore:number|null
  weightedScore:number|null
  status:string
  comment?:string
  evaluatorName?:string
  overrideReason?:string
  overrideBy?:string
  breakdown?:any[]
  submittedCount?:number
  requiredCount?:number
  partialScore?:number|null
  missingReason?:string
  recordedButDisabled?:boolean
  canEvaluate?:boolean
  deferred?:boolean
  aggregationMode?:'AUTO_BY_DAYS'|'PRIMARY_STATION'|'MANUAL'
}

/** 旧六维：dimension_version=1 的历史模板/方案继续沿用，保证已发布口径不变。 */
export const legacyComponentDefinitions:ComponentDefinition[]=[
  {code:'EXAM',label:'考试成绩',shortLabel:'考试',description:'自动汇总当月已发布考试成绩',enabled:'examEnabled',weight:'examWeight',maxScore:'examMaxScore'},
  {code:'TASK',label:'任务成果',shortLabel:'任务',description:'自动汇总当月任务审核得分',enabled:'taskEnabled',weight:'taskWeight',maxScore:'taskMaxScore'},
  {code:'MENTOR',label:'导师评价',shortLabel:'导师',description:'技术导师与技能导师分别评分后自动取平均',enabled:'mentorEnabled',weight:'mentorWeight',maxScore:'mentorMaxScore'},
  {code:'STATION',label:'站点评价',shortLabel:'站点',description:'支持按当月各站实际在站天数加权',enabled:'stationEnabled',weight:'stationWeight',maxScore:'stationMaxScore'},
  {code:'DEFENSE',label:'答辩成绩',shortLabel:'答辩',description:'取当月已发布答辩任务成绩',enabled:'defenseEnabled',weight:'defenseWeight',maxScore:'defenseMaxScore'},
  {code:'TRAINING',label:'培训评价',shortLabel:'培训方',description:'培训管理员评价学习与综合表现',enabled:'trainingEnabled',weight:'trainingWeight',maxScore:'trainingMaxScore'}
]

/** 新八维：考试成绩、任务成果、站长评价、技能导师评价、技管老师评价、区域经理评价、班主任评价、答辩成绩。 */
export const componentDefinitions:ComponentDefinition[]=[
  {code:'EXAM',label:'考试成绩',shortLabel:'考试',description:'自动汇总当月已发布考试成绩',enabled:'examEnabled',weight:'examWeight',maxScore:'examMaxScore'},
  {code:'TASK',label:'任务成果',shortLabel:'任务',description:'自动汇总当月任务审核得分',enabled:'taskEnabled',weight:'taskWeight',maxScore:'taskMaxScore'},
  {code:'STATION',label:'站长评价',shortLabel:'站长',description:'各在站站点的站长/站点负责人评分，支持按在站天数加权',enabled:'stationEnabled',weight:'stationWeight',maxScore:'stationMaxScore'},
  {code:'SKILL_MENTOR',label:'技能导师评价',shortLabel:'技能导师',description:'员工档案中的技能导师单独评分',enabled:'skillMentorEnabled',weight:'skillMentorWeight',maxScore:'skillMentorMaxScore'},
  {code:'TECH_MANAGER',label:'技管老师评价',shortLabel:'技管老师',description:'员工档案中的技管老师单独评分',enabled:'techManagerEnabled',weight:'techManagerWeight',maxScore:'techManagerMaxScore'},
  {code:'AREA_MANAGER',label:'区域经理评价',shortLabel:'区域经理',description:'按员工在站站点的区域经理平均',enabled:'areaManagerEnabled',weight:'areaManagerWeight',maxScore:'areaManagerMaxScore'},
  {code:'CLASS_TEACHER',label:'班主任评价',shortLabel:'班主任',description:'指派规则待定，暂不生成评分任务、不计入综合分',enabled:'classTeacherEnabled',weight:'classTeacherWeight',maxScore:'classTeacherMaxScore',deferred:true},
  {code:'DEFENSE',label:'答辩成绩',shortLabel:'答辩',description:'取当期已发布答辩任务成绩',enabled:'defenseEnabled',weight:'defenseWeight',maxScore:'defenseMaxScore'}
]
/** 兼容旧引用：需要固定六维定义时使用 legacyComponentDefinitions；新模板默认八维。 */
export const monthlyComponentDefinitions=legacyComponentDefinitions

export function definitionsOf(version?:number|null){return Number(version)>=2?componentDefinitions:legacyComponentDefinitions}
export function deferredComponent(code?:string|null){return code==='CLASS_TEACHER'}

export const componentLabels=Object.fromEntries([...legacyComponentDefinitions,...componentDefinitions].map(x=>[x.code,x.label])) as Record<ComponentCode,string>
export const componentStatusLabels:Record<string,string>={DISABLED:'未启用',PENDING:'待评分',AUTOMATIC:'已自动取分',OVERRIDDEN:'已人工核定',SUBMITTED:'已提交',DEFERRED:'待指派'}

export function emptyTemplate(){return {
  periodType:'MONTH' as 'MONTH'|'QUARTER',
  dimensionVersion:2 as 1|2,
  name:'',description:'',
  examEnabled:true,examWeight:20,examMaxScore:100,
  taskEnabled:true,taskWeight:30,taskMaxScore:100,
  stationEnabled:true,stationWeight:15,stationMaxScore:100,stationAggregationMode:'AUTO_BY_DAYS',
  skillMentorEnabled:true,skillMentorWeight:10,skillMentorMaxScore:100,
  techManagerEnabled:true,techManagerWeight:10,techManagerMaxScore:100,
  areaManagerEnabled:true,areaManagerWeight:15,areaManagerMaxScore:100,
  classTeacherEnabled:false,classTeacherWeight:0,classTeacherMaxScore:100,
  defenseEnabled:false,defenseWeight:0,defenseMaxScore:100,
  mentorEnabled:false,mentorWeight:0,mentorMaxScore:100,
  trainingEnabled:false,trainingWeight:0,trainingMaxScore:100,
  quarterMonth1Weight:33.33,quarterMonth2Weight:33.33,quarterMonth3Weight:33.34,
  bonusCap:10,deductionCap:10,quarterBonusCap:10,quarterDeductionCap:10,
  examSourceWeights:[] as Array<{sourceId:number|null;weight:number}>,
  taskSourceWeights:[] as Array<{sourceId:number|null;weight:number}>
}}

export function periodTypeText(value:unknown){return value==='QUARTER'?'季度模板':'月度模板'}
export function quarterStartMonth(quarter:string){const year=Number(quarter.slice(0,4)),no=Number(quarter.slice(6));return `${year}-${String((no-1)*3+1).padStart(2,'0')}`}
export function quarterOfMonth(month:string){return `${month.slice(0,4)}-Q${Math.floor((Number(month.slice(5,7))-1)/3)+1}`}

export function scoreText(value:unknown){return value===null||value===undefined?'—':Number(value).toFixed(2)}
export function monthText(value:unknown){return value?String(value).slice(0,7):'—'}
export function schemeStatus(value:string){return ({DRAFT:'草稿',PUBLISHED:'当前生效',RETIRED:'历史版本'} as Record<string,string>)[value]||value}
