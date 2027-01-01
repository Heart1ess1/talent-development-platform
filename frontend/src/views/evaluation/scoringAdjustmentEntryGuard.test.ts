import {describe, expect, it} from 'vitest'
import {readFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'

/**
 * 回归守卫：直接加减分登记已从「评价打分」页移除（统一走 执行 → 加减分任务 的行内入口与「直接登记」页），
 * 打分页不应再出现该入口与弹窗状态。
 */
const source = readFileSync(fileURLToPath(new URL('./EvaluationScoringPanel.vue', import.meta.url)), 'utf-8')

describe('评价打分页不再承载加减分登记', () => {
  it('没有加减分登记页签与登记按钮', () => {
    expect(source).not.toContain('加减分登记')
    expect(source).not.toContain('addAdjustment')
    expect(source).not.toContain('adjustmentRequest')
  })

  it('没有只为该入口存在的表单状态与面板样式', () => {
    expect(source).not.toContain('adjustment-panel')
    expect(source).not.toMatch(/const adjustment\s*=\s*reactive/)
  })
})
