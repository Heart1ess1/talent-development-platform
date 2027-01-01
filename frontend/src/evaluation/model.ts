export type ComponentCode='EXAM'|'TASK'|'STATION'|'SKILL_MENTOR'|'TECH_MANAGER'|'AREA_MANAGER'|'CLASS_TEACHER'|'QUALITATIVE'|'DEFENSE'

export interface ComponentDefinition{
  code:ComponentCode
  label:string
  shortLabel:string
  description:string
  enabled:string
  weight:string
  maxScore:string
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
  aggregationMode?:'AUTO_BY_DAYS'|'PRIMARY_STATION'|'MANUAL'
  /** 定性评价（第九维）的算分口径：只放聚合值，不放其他评分人的个人打分明细。 */
  rawScore?:number|null
  classAverage?:number|null
  balancedScore?:number|null
  adjustK?:number|null
  sampleCount?:number
  businessUnitId?:number|null
  businessUnitName?:string
  pendingCount?:number
}

/** 评价模块基线为八维；定性评价（QUALITATIVE）是可选第九维，只有模板勾选 qualitative_enabled 时才参与综合权重与分级。 */
export const componentDefinitions:ComponentDefinition[]=[
  {code:'EXAM',label:'考试成绩',shortLabel:'考试',description:'自动汇总当期已发布考试成绩',enabled:'examEnabled',weight:'examWeight',maxScore:'examMaxScore'},
  {code:'TASK',label:'任务成果',shortLabel:'任务',description:'自动汇总当期任务审核得分',enabled:'taskEnabled',weight:'taskWeight',maxScore:'taskMaxScore'},
  {code:'STATION',label:'站长评价',shortLabel:'站长',description:'各在站站点的站长/站点负责人评分，支持按在站天数加权',enabled:'stationEnabled',weight:'stationWeight',maxScore:'stationMaxScore'},
  {code:'SKILL_MENTOR',label:'技能导师评价',shortLabel:'技能导师',description:'员工档案中的技能导师单独评分',enabled:'skillMentorEnabled',weight:'skillMentorWeight',maxScore:'skillMentorMaxScore'},
  {code:'TECH_MANAGER',label:'技管老师评价',shortLabel:'技管老师',description:'员工档案中的技管老师单独评分',enabled:'techManagerEnabled',weight:'techManagerWeight',maxScore:'techManagerMaxScore'},
  {code:'AREA_MANAGER',label:'区域经理评价',shortLabel:'区域经理',description:'按员工在站站点的区域经理平均',enabled:'areaManagerEnabled',weight:'areaManagerWeight',maxScore:'areaManagerMaxScore'},
  {code:'CLASS_TEACHER',label:'班主任评价',shortLabel:'班主任',description:'员工所在班级绑定的培训管理员评分，多人取平均',enabled:'classTeacherEnabled',weight:'classTeacherWeight',maxScore:'classTeacherMaxScore'},
  {code:'QUALITATIVE',label:'定性评价',shortLabel:'定性',description:'四个子项打分后按板块均值修正，可选配推送角色',enabled:'qualitativeEnabled',weight:'qualitativeWeight',maxScore:'qualitativeMaxScore'},
  {code:'DEFENSE',label:'答辩成绩',shortLabel:'答辩',description:'取当期已发布答辩场次成绩',enabled:'defenseEnabled',weight:'defenseWeight',maxScore:'defenseMaxScore'}
]

export const componentLabels=Object.fromEntries(componentDefinitions.map(x=>[x.code,x.label])) as Record<ComponentCode,string>
export const componentStatusLabels:Record<string,string>={DISABLED:'未启用',PENDING:'待评分',AUTOMATIC:'已自动取分',OVERRIDDEN:'已人工核定',SUBMITTED:'已提交'}

export function emptyTemplate(){return {
  periodType:'MONTH' as 'MONTH'|'QUARTER',
  name:'',description:'',
  examEnabled:true,examWeight:20,examMaxScore:100,
  taskEnabled:true,taskWeight:30,taskMaxScore:100,
  stationEnabled:true,stationWeight:15,stationMaxScore:100,stationAggregationMode:'AUTO_BY_DAYS',
  skillMentorEnabled:true,skillMentorWeight:10,skillMentorMaxScore:100,
  techManagerEnabled:true,techManagerWeight:10,techManagerMaxScore:100,
  areaManagerEnabled:true,areaManagerWeight:15,areaManagerMaxScore:100,
  classTeacherEnabled:false,classTeacherWeight:0,classTeacherMaxScore:100,
  defenseEnabled:false,defenseWeight:0,defenseMaxScore:100,
  qualitativeEnabled:false,qualitativeWeight:0,qualitativeMaxScore:100,qualitativeAdjustK:1 as number|null,
  qualitativeDimensions:[] as Array<{dimensionCode:string;label:string;weight:number}>,
  qualitativeRoles:[] as Array<{roleCode:string;tagEnabled:boolean}>,
  quarterMonth1Weight:33.33,quarterMonth2Weight:33.33,quarterMonth3Weight:33.34,
  bonusCap:10,deductionCap:10,quarterBonusCap:10,quarterDeductionCap:10,
  examSourceWeights:[] as Array<{sourceCode:string|null;weight:number}>,
  taskSourceWeights:[] as Array<{sourceId:number|null;weight:number}>
}}

export function periodTypeText(value:unknown){return value==='QUARTER'?'季度模板':'月度模板'}
export function quarterStartMonth(quarter:string){const year=Number(quarter.slice(0,4)),no=Number(quarter.slice(6));return `${year}-${String((no-1)*3+1).padStart(2,'0')}`}
export function quarterOfMonth(month:string){return `${month.slice(0,4)}-Q${Math.floor((Number(month.slice(5,7))-1)/3)+1}`}

export function scoreText(value:unknown){return value===null||value===undefined?'—':Number(value).toFixed(2)}
/** 明细来源按 0 分计入时的展示文案：直接沿用后端 note（缺考/未提交），保证考试与任务同一措辞。 */
export function absentLabel(row:{note?:unknown}|null|undefined){
  const note=row?.note?String(row.note):'';
  return note?note.replace(/，按\s*0\s*分计入/,'（按 0 分计入）'):'缺考（按 0 分计入）'
}
export function monthText(value:unknown){return value?String(value).slice(0,7):'—'}
export function schemeStatus(value:string){return ({DRAFT:'草稿',PUBLISHED:'当前生效',RETIRED:'历史版本'} as Record<string,string>)[value]||value}
