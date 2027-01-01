import {describe,expect,it} from 'vitest'
import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'

/**
 * 画像「综合评价」需要同时看月度与季度：同一接口按 type 切换，季度等级来自季度结算表，
 * 未发布显示「未发布」而不是空白，九维分与定性明细沿用同一套快照口径。
 */
const panel = readFileSync(fileURLToPath(new URL('./PortraitEvaluationPanel.vue', import.meta.url)), 'utf-8')

describe('画像综合评价的月度 / 季度切换', () => {
  it('默认月度，提供季度切换并把 type 传给同一个画像评价接口', () => {
    expect(panel).toContain("ref<'MONTH'|'QUARTER'>('MONTH')")
    expect(panel).toContain('aria-label="评价周期"')
    expect(panel).toContain('value="QUARTER"')
    expect(panel).toContain('type:period.value')
    expect(panel).toContain("'evaluations'")
  })

  it('季度行展示综合分、等级与季度快照的九维明细', () => {
    expect(panel).toContain('performanceGrade')
    expect(panel).toContain('quarterSnapshot')
    expect(panel).toContain('qualitativeBreakdownText')
    expect(panel).toContain('季度答辩')
  })

  it('未发布显示未发布文案，未出等级显示待发布而不是空白', () => {
    expect(panel).toContain("'未发布'")
    expect(panel).toContain('待发布')
    expect(panel).toContain("'暂无季度评价记录'")
  })
})
