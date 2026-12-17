import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {describe,expect,it} from 'vitest'

const source=(relativePath:string)=>readFileSync(fileURLToPath(new URL(relativePath,import.meta.url)),'utf8')

describe('历史导入导航',()=>{
  it('历史评价导入收敛为结果中心页签，不再与结果中心并列',()=>{
    const layout=source('../layout/AppLayout.vue')
    expect(layout).toContain('evaluationMenuItems')
    expect(layout).not.toContain("to:'/evaluation/results/history-imports'")
    const results=source('../views/evaluation/EvaluationResultsView.vue')
    expect(results).toContain('label="历史评价导入"')
    expect(results).toContain("auth.can('history:import')")
  })

  it('在考试中心菜单下提供历史成绩导入入口',()=>{
    const layout=source('../layout/AppLayout.vue')
    expect(layout).toContain("to:'/exams/results/history-imports'")
    expect(layout).toContain("label:'历史成绩导入'")
  })

  it('保留历史导入旧地址并重定向到新入口',()=>{
    const router=source('../router.ts')
    expect(router).toContain("path:'evaluation/results/history-imports',redirect")
    expect(router).toContain("path:'exams/results/history-imports'")
  })
})
