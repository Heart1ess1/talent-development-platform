import {describe,expect,it} from 'vitest'
import {assignRequest,assignmentGenerateRequest,exceptionDescriptions,exceptionLabels,exceptionsRequest,isException,reviewerNames,scopeText} from './assignments'

describe('调整评分人只处理例外',()=>{
  it('按周期请求例外清单，默认只看例外',()=>{
    expect(exceptionsRequest('MONTH','2026-12','2026-Q4',false)).toEqual({
      url:'/evaluation/assignments/exceptions',
      params:{period:'MONTH',includeAll:false,month:'2026-12',quarter:undefined}
    })
    expect(exceptionsRequest('QUARTER','2026-12','2026-Q4',true).params).toEqual({
      period:'QUARTER',includeAll:true,month:undefined,quarter:'2026-Q4'
    })
  })

  it('自动指派成功的任务不算例外，未分配与失效才算',()=>{
    expect(isException({exceptionType:'UNASSIGNED'})).toBe(true)
    expect(isException({exceptionType:'CONFLICT'})).toBe(true)
    expect(isException({exceptionType:'ASSIGNED'})).toBe(false)
    expect(exceptionLabels.UNASSIGNED).toBe('未匹配到评分人')
    expect(exceptionDescriptions.CONFLICT).toContain('停用')
  })

  it('补人换人在月度与季度走各自端点，补人可追加',()=>{
    expect(assignRequest('MONTH',[1],[2,3],'ADD')).toEqual({url:'/evaluation/assignments/reviewers',body:{taskIds:[1],reviewerIds:[2,3],mode:'ADD'}})
    expect(assignRequest('QUARTER',[1],[2],'REPLACE')).toEqual({url:'/evaluation/assignments/quarter/reviewers',body:{taskIds:[1],reviewerIds:[2],mode:'REPLACE'}})
    expect(assignmentGenerateRequest('QUARTER','2026-12','2026-Q4')).toEqual({url:'/evaluation/assignments/generate-quarter',body:{quarter:'2026-Q4'}})
  })

  it('评分人列表标记失效账号，未分配时明确提示',()=>{
    expect(reviewerNames({reviewers:[]})).toBe('未分配')
    expect(reviewerNames({reviewers:[{reviewerName:'导师甲',eligible:true},{reviewerName:'导师乙',eligible:false}]})).toBe('导师甲、导师乙（失效）')
    expect(scopeText({component_type:'STATION',scope_name:'一号站'})).toBe('一号站')
    expect(scopeText({component_type:'SKILL_MENTOR'})).toBe('—')
  })
})
