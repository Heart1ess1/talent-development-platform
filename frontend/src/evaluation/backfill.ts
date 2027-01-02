import {qualitativePushRole} from './qualitative'

/** 补推缺失评分人：GET 为 dry-run 预览（不写库），POST 为按预览结果执行。 */
export function reviewerBackfillRequest(schemeId:number,dryRun:boolean){
  return dryRun?{url:`/evaluation/schemes/${schemeId}/reviewer-backfill`,method:'get' as const}
    :{url:`/evaluation/schemes/${schemeId}/reviewer-backfill`,method:'post' as const}
}

export interface BackfillRoleRow{
  role:string
  label:string
  addedCount:number
  skippedCount:number
  reviewerCount:number
  reviewerNames:string[]
}

/** 预览按角色分组：角色码转中文，列出本次将新增的评分人名单（后端已按当前档案解析）。 */
export function backfillRoleRows(result:any):BackfillRoleRow[]{
  return (result?.roles||[]).map((row:any)=>({
    role:String(row.role||''),
    label:qualitativePushRole(row.role)?.label||String(row.role||''),
    addedCount:Number(row.addedCount||0),
    skippedCount:Number(row.skippedCount||0),
    reviewerCount:Number(row.reviewerCount||0),
    reviewerNames:(row.reviewers||[]).map((x:any)=>x.displayName||x.reviewerName||'').filter((x:string)=>Boolean(x))
  }))
}

/** 预览/执行结果的一句话汇总：新增多少条、涉及多少位评分人、跳过多少条已有分配。 */
export function backfillResultText(result:any){
  if(!result)return ''
  const added=Number(result.addedCount||0),reviewers=Number(result.reviewerCount||0),skipped=Number(result.skippedCount||0)
  return `新增 ${added} 条评分人（涉及 ${reviewers} 人），跳过 ${skipped} 条已有分配`
}

/** 是否有可补推的内容：新增 0 时前端禁用执行按钮，避免空跑。 */
export function backfillHasChanges(result:any){return Number(result?.addedCount||0)>0}
