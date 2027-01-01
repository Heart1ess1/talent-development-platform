import {describe, expect, it} from 'vitest'
import {adjustmentOuterStats, groupAdjustmentClaims, type AdjustmentClaimRow} from './adjustment'

const claim = (id: number, employee: number, status: string, points?: number): AdjustmentClaimRow => ({
  id, employee_id: employee, employee_no: `E${employee}`, employee_name: `员工${employee}`,
  category_name: '突出贡献', content: `申报 ${id}`, status, awarded_points: points ?? null
})

describe('加减分明细的两套口径', () => {
  it('一人多条申报只评一条时该员工仍算待评，行内是项数', () => {
    const groups = groupAdjustmentClaims([claim(1, 7, 'APPROVED', 3), claim(2, 7, 'SUBMITTED')])

    expect(groups).toHaveLength(1)
    expect(groups[0]).toMatchObject({employeeId: 7, claimCount: 2, reviewedCount: 1, pendingCount: 1, reviewed: false, awardedPoints: 3})
  })

  it('全部申报评完后该员工转为已评', () => {
    const groups = groupAdjustmentClaims([claim(1, 7, 'APPROVED', 3), claim(2, 7, 'REJECTED')])

    expect(groups[0]).toMatchObject({claimCount: 2, reviewedCount: 2, pendingCount: 0, reviewed: true})
  })

  it('按员工分组且待评员工排在前面', () => {
    const groups = groupAdjustmentClaims([claim(1, 9, 'APPROVED', 2), claim(2, 8, 'SUBMITTED'), claim(3, 9, 'SUBMITTED')])

    expect(groups.map(group => group.employeeId)).toEqual([8, 9])
    expect(groups[1]).toMatchObject({claimCount: 2, pendingCount: 1, reviewed: false})
  })

  it('外层按人数汇总：申报人数与待评人数取接口的人数字段', () => {
    const totals = adjustmentOuterStats([
      {participant_count: 12, claim_employee_count: 5, pending_employee_count: 3},
      {participant_count: 8, claim_employee_count: 2, pending_employee_count: 0}
    ])

    expect(totals).toEqual({tasks: 2, participants: 20, claimants: 7, pendingEmployees: 3})
  })
})
