import {describe, expect, it} from 'vitest'
import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'

/**
 * 两个「一键发布」入口的回归守卫：
 * 结果中心按当前筛选整批发布草稿、答辩场次按场次发布已录成绩，
 * 都要求「整批一个事务 + 失败清单逐条展示」的文案与接口路径不被改动。
 */
const results = readFileSync(fileURLToPath(new URL('./EvaluationResultsView.vue', import.meta.url)), 'utf-8')
const defense = readFileSync(fileURLToPath(new URL('./QuarterDefenseView.vue', import.meta.url)), 'utf-8')

describe('结果中心一键发布', () => {
  it('顶部按钮只在按场次浏览且有评价管理权限时出现', () => {
    expect(results).toContain('一键发布')
    expect(results).toContain('v-if="canManage&&!isEmployee&&view===\'roster\'"')
    expect(results).toContain('@click="publishRosterBatch"')
  })

  it('调用整批发布接口并与浏览/导出共用同一批筛选条件', () => {
    expect(results).toContain("'/evaluation/summaries/publish-batch'")
    expect(results).toContain('function rosterParams()')
    expect(results).toContain('...rosterParams()')
  })

  it('确认文案写明跳过已发布与整批不发布，失败按行渲染清单', () => {
    expect(results).toContain('已发布结果自动跳过，任一不可发布则整批都不发布')
    expect(results).toContain('v-for="item in batchFailure.items"')
    expect(results).toContain('整批未发布')
  })
})

describe('结果中心发布即结算等级', () => {
  it('发布确认说明成绩与等级一起生效，并给管理员「本次仅发布成绩」', () => {
    expect(results).toContain('绩效等级比例」的当前比例结算')
    expect(results).toContain('本次仅发布成绩')
    expect(results).toContain('v-if="isAdmin"')
    expect(results).toContain('scoreOnly')
  })

  it('发布成功后展示目标/实际人数与并列扩档', () => {
    expect(results).toContain('等级结算结果')
    expect(results).toContain('gradeSettlements')
    expect(results).toContain('s.row.targets')
    expect(results).toContain('已扩档')
  })
})

describe('历史期间补算等级', () => {
  it('只在结果中心把「有成绩没等级」标成历史，并提供逐期间补算入口', () => {
    expect(results).toContain('无等级（历史）')
    expect(results).toContain('/evaluation/summaries/backfill-grades')
    expect(results).toContain('补算等级（')
    expect(results).toContain('板块/班级/姓名筛选不参与补算')
  })
})

describe('绩效划分页收敛为只读', () => {
  const panel = readFileSync(fileURLToPath(new URL('../../components/MonthlyPerformancePanel.vue', import.meta.url)), 'utf-8')

  it('只保留查看、导出与重开，不再提供建组/调比例/预览/发布入口', () => {
    expect(panel).not.toContain('统一发布成绩与等级')
    expect(panel).not.toContain('/preview')
    expect(panel).not.toContain('roster/refresh')
    expect(panel).not.toContain('保存{{period')
    expect(panel).toContain('重开修订')
    expect(panel).toContain('导出本组结果')
    expect(panel).toContain('等级由结果中心发布成绩时自动结算')
  })
})

describe('答辩场次一键发布', () => {
  it('场次页提供按场次发布的入口并带确认提示', () => {
    expect(defense).toContain('一键发布本场')
    expect(defense).toContain('本场全部已录入但未发布的成绩')
    expect(defense).toContain('未录入人员不阻塞发布')
  })

  it('调用按场次发布接口并展示未录入清单与失败清单', () => {
    expect(defense).toContain('/evaluation/defenses/sessions/${selectedSession.value.id}/publish')
    expect(defense).toContain('result.notEntered')
    expect(defense).toContain('未录入：${notEntered.join')
    expect(defense).toContain('v-for="item in batchResult.items"')
    expect(defense).toContain('整场未发布')
  })
})
