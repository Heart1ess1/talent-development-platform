import {describe,expect,it} from 'vitest'
import {backfillHasChanges,backfillResultText,backfillRoleRows,reviewerBackfillRequest} from './backfill'

describe('补推缺失评分人',()=>{
  it('预览走 GET、执行走 POST，同一个方案端点',()=>{
    expect(reviewerBackfillRequest(9,true)).toEqual({url:'/evaluation/schemes/9/reviewer-backfill',method:'get'})
    expect(reviewerBackfillRequest(9,false)).toEqual({url:'/evaluation/schemes/9/reviewer-backfill',method:'post'})
  })

  it('预览按角色分组并转成中文角色名',()=>{
    const rows=backfillRoleRows({roles:[
      {role:'STATION_MANAGER',addedCount:3,skippedCount:1,reviewerCount:2,reviewers:[{reviewerId:1,displayName:'张站长'},{reviewerId:2,displayName:'李站长'}]},
      {role:'TECH_MANAGER',addedCount:0,skippedCount:2,reviewerCount:0,reviewers:[]}
    ]})
    expect(rows.map(x=>x.label)).toEqual(['站长','技管导师'])
    expect(rows.find(x=>x.role==='STATION_MANAGER')).toMatchObject({addedCount:3,skippedCount:1,reviewerCount:2,reviewerNames:['张站长','李站长']})
    expect(rows.find(x=>x.role==='TECH_MANAGER')?.reviewerNames).toEqual([])
  })

  it('结果文案给出新增、涉及人数与跳过数，新增 0 时禁用执行',()=>{
    expect(backfillResultText({addedCount:99,reviewerCount:41,skippedCount:4})).toBe('新增 99 条评分人（涉及 41 人），跳过 4 条已有分配')
    expect(backfillHasChanges({addedCount:1})).toBe(true)
    expect(backfillHasChanges({addedCount:0})).toBe(false)
    expect(backfillResultText(null)).toBe('')
  })
})
