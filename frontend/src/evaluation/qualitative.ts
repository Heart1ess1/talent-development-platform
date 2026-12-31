import {componentLabels} from './model'

/** 定性评价内部的四个子维度，顺序即页面展示顺序，与后端 dimension_code 一一对应。 */
export interface QualitativeDimensionDefinition{code:string;label:string;description:string}
export const qualitativeDimensionDefinitions:QualitativeDimensionDefinition[]=[
  {code:'PROFESSIONAL',label:'专业技术',description:'专业理论与实操能力'},
  {code:'SITE_SERVICE',label:'现场服务',description:'现场规范、服务意识与协作'},
  {code:'INNOVATION',label:'改善创新',description:'改善提案与创新实践'},
  {code:'HSE',label:'健康与安全管理',description:'安全规范、隐患整改与健康管理'}
]

/**
 * 定性评价的五类推送角色。
 * componentCode 是该角色对应的既有八维：同一批评分人不能既走既有维度又走定性评价，否则会重复打分。
 */
export interface QualitativePushRole{code:string;label:string;componentCode:string;enabledKey:string}
export const qualitativePushRoles:QualitativePushRole[]=[
  {code:'STATION_MANAGER',label:'站长',componentCode:'STATION',enabledKey:'stationEnabled'},
  {code:'AREA_MANAGER',label:'区域经理',componentCode:'AREA_MANAGER',enabledKey:'areaManagerEnabled'},
  {code:'SKILL_MENTOR',label:'技能导师',componentCode:'SKILL_MENTOR',enabledKey:'skillMentorEnabled'},
  {code:'TECH_MANAGER',label:'技管导师',componentCode:'TECH_MANAGER',enabledKey:'techManagerEnabled'},
  {code:'TRAINING_ADMIN',label:'培训管理员',componentCode:'CLASS_TEACHER',enabledKey:'classTeacherEnabled'}
]

export function qualitativePushRole(code:string){return qualitativePushRoles.find(x=>x.code===code)}
export function qualitativeComponentLabel(code:string){return (componentLabels as Record<string,string>)[code]||code}

/** 四维子权重合计（保留 2 位，避免浮点噪声）。 */
export function qualitativeDimensionTotal(rows:Array<{weight:number|string}>|undefined|null){
  return Number((rows||[]).reduce((sum:number,row:{weight:number|string})=>sum+Number(row.weight||0),0).toFixed(2))
}

/** 新建模板默认打开定性配置时的四维均分，仍要求用户确认后才能保存。 */
export function defaultQualitativeDimensions(){
  return qualitativeDimensionDefinitions.map(item=>({dimensionCode:item.code,label:item.label,weight:25}))
}

export function qualitativeRoleSelected(editor:any,roleCode:string){
  return (editor?.qualitativeRoles||[]).some((x:any)=>x.roleCode===roleCode)
}

/** 已勾选角色 ⊆ 模板配置（保存与回显都用这一份口径）。 */
export function qualitativeRoleLabels(editor:any){
  return (editor?.qualitativeRoles||[]).map((x:any)=>qualitativePushRole(x.roleCode)?.label||x.roleCode)
}

/** 冲突矩阵：定性启用且勾了该角色，同时该角色对应的既有维度启用。 */
export function qualitativeConflicts(editor:any){
  if(!editor?.qualitativeEnabled)return [] as Array<{roleCode:string;roleLabel:string;componentCode:string;componentLabel:string}>
  return qualitativePushRoles
    .filter(role=>qualitativeRoleSelected(editor,role.code)&&Boolean(editor[role.enabledKey]))
    .map(role=>({roleCode:role.code,roleLabel:role.label,componentCode:role.componentCode,componentLabel:qualitativeComponentLabel(role.componentCode)}))
}

/** 方向一：勾了定性该角色 → 对应的八维行置灰（保存前提示，后端仍会拦截）。 */
export function componentBlockedByRole(editor:any,componentCode:string){
  return qualitativeConflicts(editor).some(x=>x.componentCode===componentCode)
}

/** 方向二：启用了某个八维维度 → 定性里对应角色勾选框置灰。 */
export function roleBlockedByComponent(editor:any,roleCode:string){
  const role=qualitativePushRole(roleCode)
  return Boolean(role&&editor?.[role.enabledKey])
}

/** 前端保存前提示；不替代后端校验，文案与后端保持一致。未启用定性评价时一律返回 null。 */
export function qualitativeValidationError(editor:any){  if(!editor?.qualitativeEnabled)return null
  const rows:Array<{weight:number|string}>=(editor.qualitativeDimensions||[]).filter((x:any)=>x&&x.dimensionCode)
  if(rows.length!==qualitativeDimensionDefinitions.length)return '请完整配置定性评价四项子权重：专业技术、现场服务、改善创新、健康与安全管理'
  if(rows.some(row=>Number(row.weight||0)<=0))return '定性评价各子项权重必须大于0'
  const total=qualitativeDimensionTotal(rows)
  if(total!==100)return `定性评价四项子权重合计必须为100%，当前 ${total}%`
  if(!(editor.qualitativeRoles||[]).length)return '定性评价至少需要勾选一个推送角色，否则该维度没有评分人'
  const conflicts=qualitativeConflicts(editor)
  if(conflicts.length)return `无法保存：定性评价勾选的推送角色与模板中同一批评分人的既有维度同时启用，同一名员工会被重复打分。请二选一：① 关闭对应的既有维度；② 在定性评价中取消勾选对应角色。当前冲突：${conflicts.map(x=>`${x.roleLabel} → ${x.componentLabel}`).join('；')}。`
  const dueDay=editor.qualitativeDueDay
  if(dueDay!==null&&dueDay!==undefined&&(Number(dueDay)<1||Number(dueDay)>28))return '定性评价截止日必须为 1~28 之间的整数'
  const k=editor.qualitativeAdjustK
  if(k!==null&&k!==undefined&&(Number(k)<0||Number(k)>1))return '定性评价调整系数 k 必须在 0~1 之间'
  return null
}

/** 评分页取数：月度与季度共用同一接口，靠 period 区分（task_type 不同，明细互不覆盖）。 */
export function qualitativeTaskRequest(period:'MONTH'|'QUARTER',taskId:number){
  return {url:'/evaluation/qualitative/task',params:{taskId,period}}
}

/** 四维加权总分预览：任一维没填返回 null，与后端"四项必须齐全"一致。 */
export function qualitativeTotal(rows:Array<{score:number|null|undefined;weight:number|string}>|undefined|null){
  let total=0
  for(const row of rows||[]){
    const score=Number(row.score)
    if(row.score===null||row.score===undefined||!Number.isFinite(score))return null
    total+=score*Number(row.weight||0)/100
  }
  return rows&&rows.length?Number(total.toFixed(2)):null
}

export function qualitativeScoreBody(period:'MONTH'|'QUARTER',taskId:number,scores:Array<{dimensionCode:string;score:number}>,comment?:string|null){
  const text=(comment||'').trim()
  return {taskId,period,scores,comment:text?text:null}
}

/** 定性维度的算分明细（方案 §6.3）：raw → 板块均值 → k 平衡 → 归一进综合分。非定性维度返回 null。 */
export interface QualitativeBreakdown{
  rawScore:number|null
  classAverage:number|null
  balancedScore:number|null
  adjustK:number|null
  sampleCount:number
  businessUnitName:string
  submittedCount:number
  requiredCount:number
  pendingCount:number
}

function qualitativeNumber(value:unknown){
  if(value===null||value===undefined||value==='')return null
  const number=Number(value)
  return Number.isFinite(number)?number:null
}

export function qualitativeBreakdown(item:any):QualitativeBreakdown|null{
  if(!item||item.code!=='QUALITATIVE')return null
  const submittedCount=Number(item.submittedCount||0),requiredCount=Number(item.requiredCount||0)
  const pending=item.pendingCount===null||item.pendingCount===undefined?Math.max(requiredCount-submittedCount,0):Number(item.pendingCount)
  return {
    rawScore:qualitativeNumber(item.rawScore),
    classAverage:qualitativeNumber(item.classAverage),
    balancedScore:qualitativeNumber(item.balancedScore??item.effectiveScore??item.sourceScore),
    adjustK:qualitativeNumber(item.adjustK),
    sampleCount:Number(item.sampleCount||0),
    businessUnitName:item.businessUnitName||'未分配板块',
    submittedCount,requiredCount,pendingCount:Math.max(pending,0)
  }
}

/** 一句话解释分数怎么来的：板块分组 + raw + 板块均值 + k + 平衡后得分 + 样本数。 */
export function qualitativeBreakdownText(item:any){
  const value=qualitativeBreakdown(item)
  if(!value)return ''
  const score=(input:number|null)=>input===null?'—':input.toFixed(2)
  const k=value.adjustK===null?'—':value.adjustK.toFixed(2)
  return `板块 ${value.businessUnitName} · 个人 raw ${score(value.rawScore)} · 板块均值 ${score(value.classAverage)} · k ${k} · 平衡后 ${score(value.balancedScore)}（样本 ${value.sampleCount} 人）`
}

/** 截止前的打分进度：已打 N / 应评 M，以及还没打分的评分人数。 */
export function qualitativeProgress(item:any){
  const value=qualitativeBreakdown(item)
  if(!value)return null
  return {...value,text:`已打 ${value.submittedCount} / 应评 ${value.requiredCount}`+(value.pendingCount?` · ${value.pendingCount} 人未打分`:'')}
}

/** 定性明细接口：all 角色只拿到聚合口径，各评分人四维明细由后端按管理端权限裁剪。 */
export function qualitativeDetailRequest(period:'MONTH'|'QUARTER',employeeId:number,key:{month?:string;quarter?:string}){
  const params:Record<string,unknown>={employeeId,period}
  if(period==='QUARTER')params.quarter=key.quarter
  else params.month=key.month
  return {url:'/evaluation/qualitative/detail',params}
}

/**
 * 画像标签：正/反向各最多 5 个、正反不互斥、非必填，且完全不影响分数（方案 §7）。
 * 谁能打由模板里该角色的 tag_enabled 决定，后端在提交时二次校验。
 */
export const qualitativeTagLimit=5
export type QualitativeTagKind='POSITIVE'|'NEGATIVE'
export interface QualitativeTag{tagItemId:number;tagKind:QualitativeTagKind;label:string}
export interface QualitativeTagSource{tagItemId:number;label:string;reviewerName?:string|null}

export function qualitativeTagsOfKind(tags:Array<Partial<QualitativeTag>>|undefined|null,kind:QualitativeTagKind){
  return (tags||[]).filter(x=>x.tagKind===kind&&x.tagItemId!=null).map(x=>Number(x.tagItemId))
}

/** 提交体：tags 为空数组表示清空该评分人的标签；标签不影响四维得分。 */
export function qualitativeTagBody(period:'MONTH'|'QUARTER',taskId:number,positive:number[],negative:number[]){
  const tags=[...positive.map(tagItemId=>({tagKind:'POSITIVE',tagItemId})),...negative.map(tagItemId=>({tagKind:'NEGATIVE',tagItemId}))]
  return {taskId,period,tags}
}

/** 标签维护：培训管理员走 evaluation:manage 的专用接口，不放开 master:manage。 */
export function qualitativeTagCatalogRequest(includeDisabled=true){
  return {url:'/evaluation/qualitative/tags',params:{includeDisabled}}
}

/** 画像「综合评价」页的定性评价与标签（按周期倒序，员工本人只看已发布周期）。 */
export function qualitativePortraitRequest(employeeId:number,limit=6){
  return {url:'/evaluation/qualitative/portrait',params:{employeeId,limit}}
}

/** 一行说明某个周期的定性得分怎么来的：板块、raw、板块均值、k、平衡后、样本数。 */
export function qualitativePortraitText(item:any){
  if(!item)return ''
  const number=(value:unknown)=>{
    if(value===null||value===undefined||value==='')return null
    const parsed=Number(value)
    return Number.isFinite(parsed)?parsed:null
  }
  const text=(value:number|null)=>value===null?'—':value.toFixed(2)
  const k=number(item.adjustK)
  return `板块 ${item.businessUnitName||'未分配板块'} · 个人 raw ${text(number(item.rawScore))} · 板块均值 ${text(number(item.classAverage))} · k ${k===null?'—':k.toFixed(2)} · 平衡后 ${text(number(item.finalScore))}（样本 ${Number(item.sampleCount||0)} 人）`
}

/** 四个子维度均分，按固定顺序展示，缺项显示 —。 */
export function qualitativeDimensionText(dimensions:Array<{dimensionCode:string;score:number|string|null}>|undefined|null){
  return qualitativeDimensionDefinitions.map(definition=>{
    const row=(dimensions||[]).find(x=>x.dimensionCode===definition.code)
    const value=row&&row.score!==null&&row.score!==undefined&&row.score!==''?Number(row.score):null
    return `${definition.label} ${value===null||!Number.isFinite(value)?'—':value.toFixed(2)}`
  })
}

/** 同一标签被多人打时按标签合并，来源评分人去重后用、连接，用于画像展示。 */
export function qualitativeTagSummary(tags:Array<QualitativeTagSource>|undefined|null){
  const merged=new Map<number,{tagItemId:number;label:string;reviewers:string[]}>()
  for(const tag of tags||[]){
    const current=merged.get(Number(tag.tagItemId))||{tagItemId:Number(tag.tagItemId),label:tag.label,reviewers:[]}
    const reviewer=(tag.reviewerName||'').trim()
    if(reviewer&&!current.reviewers.includes(reviewer))current.reviewers.push(reviewer)
    merged.set(current.tagItemId,current)
  }
  return [...merged.values()].map(item=>({...item,text:item.reviewers.length?`${item.label}（${item.reviewers.join('、')}）`:item.label}))
}
