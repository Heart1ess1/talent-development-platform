export type ActionTagType='primary'|'success'|'warning'|'info'|'danger'

/** 通用待办状态文案，PENDING 等语义仅适用于请假待办，其余类型请勿直接复用 */
const COMMON_STATUS:Record<string,{label:string;type:ActionTagType}>={
  PENDING:{label:'待返回／销假',type:'primary'},
  OVERDUE:{label:'已逾期',type:'danger'},
  RETURNED:{label:'需修改',type:'danger'},
  NOT_SUBMITTED:{label:'待提交',type:'primary'},
  PENDING_REVIEW:{label:'待审核',type:'warning'},
  IN_PROGRESS:{label:'进行中',type:'primary'},
  UPCOMING:{label:'即将开始',type:'warning'},
  READY:{label:'可参加',type:'primary'}
}

/** 各待办类型的专属状态覆盖，未命中的状态回落到通用文案 */
const TYPE_STATUS:Record<string,Record<string,{label:string;type:ActionTagType}>>={
  DAILY_PRACTICE:{
    PENDING:{label:'待开始',type:'warning'},
    IN_PROGRESS:{label:'作答中',type:'primary'}
  }
}

function resolve(type:string|undefined,status:string|undefined){return TYPE_STATUS[type||'']?.[status||'']??COMMON_STATUS[status||'']}

export function actionStatusLabel(type:string|undefined,status:string|undefined){return resolve(type,status)?.label??(status||'')}

export function actionStatusType(type:string|undefined,status:string|undefined):ActionTagType{return resolve(type,status)?.type??'primary'}
