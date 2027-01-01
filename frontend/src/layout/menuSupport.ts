import type {Component} from 'vue'

/** 侧边栏菜单项；group 用于在二级菜单内插入不可点击的分组标题。 */
export interface MenuItem{to?:string;label:string;icon?:Component;permission?:string;children?:MenuItem[];group?:string}

export type MenuPermission=(permission:string)=>boolean

/** 综合评价二级分组：配置 → 执行 → 结果 → 我的。 */
export const EVALUATION_GROUP_CONFIG='配置'
export const EVALUATION_GROUP_RUN='执行'
export const EVALUATION_GROUP_RESULT='结果'
export const EVALUATION_GROUP_MINE='我的'

/** 只做打分的角色：区域经理、站长、技能导师，菜单收敛为打分相关入口。 */
const EVALUATOR_ROLES=['AREA_MANAGER','STATION_MANAGER','MENTOR']

/**
 * 综合评价菜单：一个入口只承担一类活动。
 * 配置＝搭一次（模板、加减分类别）；执行＝每期处理（本期任务、打分、加减分、例外、答辩）；
 * 结果＝回看（结果中心、加减分明细、修订重开）；我的＝个人待办。
 * 评分人由发布方案时自动预填，因此「评分人例外」只给管理角色。
 */
export function evaluationMenuItems(can:MenuPermission,employee:boolean,role?:string):MenuItem[]{
  if(employee)return [
    {to:'/evaluation/results',label:'我的评价'},
    {to:'/evaluation/my-adjustments',label:'我的加分申报'}
  ]
  // 评分人（区域经理 / 站长 / 技能导师）只保留打分入口，不暴露配置、任务、加减分、答辩等管理项。
  // 「评价打分」是按人检索的打分工作台（可选批次/班级找人、月度与季度切换）；
  // 「我的评分（待办）」只列分配给我、带截止与逾期状态的任务清单（定性评价可原地打分，其余跳到打分页）。
  // 两者共用同一批评分任务与提交接口，但一个是“按人找”、一个是“按待办处理”，因此都保留。
  if(EVALUATOR_ROLES.includes(role||''))return [
    {to:'/evaluation/run/scoring',label:'评价打分',group:EVALUATION_GROUP_RUN},
    {to:'/evaluation/my-tasks',label:'我的评分（待办）',group:EVALUATION_GROUP_MINE},
    // 站长需要随时核对本站得分：只给只读结果中心，数据仍按站点范围过滤。
    ...(role==='STATION_MANAGER'?[{to:'/evaluation/results',label:'结果中心（本站只读）',group:EVALUATION_GROUP_RESULT}]:[])
  ]
  const children:MenuItem[]=[]
  if(can('evaluation:view'))children.push(
    {to:'/evaluation/config/templates',label:'评价模板与方案',group:EVALUATION_GROUP_CONFIG}
  )
  if(can('evaluation:manage'))children.push(
    {to:'/evaluation/config/adjustment-categories',label:'加减分类别与规则',group:EVALUATION_GROUP_CONFIG},
    {to:'/evaluation/config/qualitative-tags',label:'定性评价标签',group:EVALUATION_GROUP_CONFIG},
    {to:'/evaluation/config/performance-ratios',label:'绩效等级比例',group:EVALUATION_GROUP_CONFIG}
  )
  if(can('evaluation:view'))children.push(
    {to:'/evaluation/run',label:'本期任务',group:EVALUATION_GROUP_RUN},
    {to:'/evaluation/run/scoring',label:'评价打分',group:EVALUATION_GROUP_RUN}
  )
  if(can('evaluation:manage'))children.push(
    {to:'/evaluation/run/adjustments',label:'加减分任务',group:EVALUATION_GROUP_RUN},
    {to:'/evaluation/run/assignments',label:'评分人例外',group:EVALUATION_GROUP_RUN},
    {to:'/evaluation/run/defenses',label:'答辩',group:EVALUATION_GROUP_RUN}
  )
  if(can('evaluation:view'))children.push(
    {to:'/evaluation/results',label:'结果中心',group:EVALUATION_GROUP_RESULT}
  )
  // 加减分明细的数据接口要求 evaluation:manage，菜单必须同档，否则点进去 403。
  if(can('evaluation:manage'))children.push(
    {to:'/evaluation/results/adjustments',label:'加减分明细',group:EVALUATION_GROUP_RESULT},
    {to:'/evaluation/results/revisions',label:'修订与重开',group:EVALUATION_GROUP_RESULT}
  )
  if(can('evaluation:submit'))children.push({to:'/evaluation/my-tasks',label:'我的评分（待办）',group:EVALUATION_GROUP_MINE})
  return children
}

/** 收集菜单里所有可跳转路径，用于前缀匹配当前高亮项。 */
export function menuPaths(menus:MenuItem[]):string[]{
  return menus.flatMap(item=>item.children?.length?menuPaths(item.children):item.to?[item.to]:[])
}

/** 深层页面（如答辩详情）也应命中父级菜单：取前缀匹配里最长的一条。 */
export function activeMenuPath(paths:string[],current:string):string|undefined{
  return paths
    .filter(path=>current===path||current.startsWith(path+'/'))
    .sort((a,b)=>b.length-a.length)[0]
}

/** 当前路径所属的一级分组，用于让侧边栏保持展开。 */
export function openedMenuGroups(menus:MenuItem[],current:string):string[]{
  return menus
    .filter(item=>item.children?.length&&activeMenuPath(menuPaths(item.children),current))
    .map(item=>item.label)
}

/** 相邻同组只渲染一次分组标题。 */
export function showsGroupTitle(children:MenuItem[],index:number):boolean{
  const group=children[index]?.group
  if(!group)return false
  return index===0||children[index-1]?.group!==group
}
