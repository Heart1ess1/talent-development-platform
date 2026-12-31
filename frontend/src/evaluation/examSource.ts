/** 考试来源：exam_plan（在线考试计划）与 legacy_exam（历史导入考试）id 会撞号，统一用“来源:id”作标识。 */
export type ExamSourceKind='PLAN'|'LEGACY'
export type ExamMonthBucket='1-3'|'4-6'|'7-9'|'10-12'

export const EXAM_MONTH_BUCKETS:ExamMonthBucket[]=['1-3','4-6','7-9','10-12']

export interface ExamSourceOption{
  sourceCode?:string
  sourceKind?:ExamSourceKind
  sourceId?:number|null
  id?:number|null
  name:string
  score_month?:string|null
  monthBucket?:string|null
}

/** score_month 归档到 1-3、4-6、7-9、10-12 四档；没有考试月份返回 null。 */
export function examMonthBucket(scoreMonth:unknown):ExamMonthBucket|null{
  const month=Number(String(scoreMonth??'').slice(5,7))
  if(!Number.isInteger(month)||month<1||month>12)return null
  return EXAM_MONTH_BUCKETS[Math.floor((month-1)/3)]??null
}

export function examMonthBucketLabel(bucket:string){
  const [from,to]=bucket.split('-')
  return to?`${from}-${to}月`:bucket
}

/** 旧模板与旧接口只有纯数字 id，一律按在线考试计划（PLAN）解析，与后端口径一致。 */
export function examSourceCode(row:any):string{
  const code=row?.sourceCode
  if(typeof code==='string'&&code.includes(':'))return code
  const id=row?.sourceId??row?.id
  return id===null||id===undefined?'':`PLAN:${id}`
}

export function examSourceKind(code:unknown):ExamSourceKind{
  return typeof code==='string'&&code.startsWith('LEGACY:')?'LEGACY':'PLAN'
}

export function examOptionLabel(option:ExamSourceOption){
  const month=String(option.score_month??'').slice(0,7)
  return `${option.name}${month?`（${month}）`:''}${examSourceKind(option.sourceCode)==='LEGACY'?' · 历史导入':''}`
}

/** 月份分段过滤只影响可选列表；未选档位时返回全部考试。 */
export function filterExamOptions<T extends ExamSourceOption>(options:T[],buckets:readonly string[]):T[]{
  if(!buckets.length)return options
  const picked=new Set(buckets)
  return options.filter(option=>{
    const bucket=option.monthBucket??examMonthBucket(option.score_month)
    return bucket!==null&&bucket!==undefined&&picked.has(bucket)
  })
}
