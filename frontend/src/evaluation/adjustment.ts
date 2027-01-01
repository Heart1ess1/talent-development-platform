/**
 * 加减分明细的两套口径：外层按「人数」，员工行内按「项数」。
 * 一条申报只要不是 SUBMITTED 就算已评；员工只有全部申报都评完才归为「已评」，否则算「待评」。
 */
export interface AdjustmentClaimRow {
  id: number
  employee_id: number
  employee_no: string
  employee_name: string
  category_id?: number
  category_name?: string
  content?: string
  source?: string
  status: string
  awarded_points?: number | null
  suggested_points?: number | null
  updated_at?: string
}

export interface EmployeeAdjustmentGroup {
  employeeId: number
  employeeNo: string
  employeeName: string
  /** 该员工的申报项数 */
  claimCount: number
  /** 已评项数（非 SUBMITTED） */
  reviewedCount: number
  /** 待评项数（SUBMITTED） */
  pendingCount: number
  awardedPoints: number
  reviewed: boolean
  claims: AdjustmentClaimRow[]
}

/** 按员工聚合申报：行内是项数口径，`reviewed` 表示该员工是否已全部评完。 */
export function groupAdjustmentClaims(claims: AdjustmentClaimRow[]): EmployeeAdjustmentGroup[] {
  const groups = new Map<number, EmployeeAdjustmentGroup>()
  for (const claim of claims) {
    const key = Number(claim.employee_id)
    let group = groups.get(key)
    if (!group) {
      group = {employeeId: key, employeeNo: claim.employee_no, employeeName: claim.employee_name, claimCount: 0, reviewedCount: 0, pendingCount: 0, awardedPoints: 0, reviewed: false, claims: []}
      groups.set(key, group)
    }
    group.claims.push(claim)
    group.claimCount += 1
    if (claim.status === 'SUBMITTED') group.pendingCount += 1
    else group.reviewedCount += 1
    if (claim.status === 'APPROVED') group.awardedPoints += Number(claim.awarded_points || 0)
  }
  const rows = [...groups.values()]
  for (const group of rows) {
    group.reviewed = group.pendingCount === 0
    group.awardedPoints = Number(group.awardedPoints.toFixed(2))
  }
  // 待评员工排在前面，其余按工号排序，便于先处理没评完的人。
  return rows.sort((a, b) => Number(a.reviewed) - Number(b.reviewed) || a.employeeNo.localeCompare(b.employeeNo))
}

/**
 * 人数/项数字段缺失时画「-」，不要用 0 兜底：接口没返回该字段（例如后端未升级）时，
 * 静默画 0 会被误读成「业务上确实为零」（如 12 人参与、0 人申报）。
 */
export function countText(value: unknown) {
  if (value === null || value === undefined || value === '') return '-'
  const number = Number(value)
  return Number.isFinite(number) ? String(number) : '-'
}

/** 人数文案：有值才带「人」，缺失一律「-」。 */
export function peopleText(value: unknown) {
  const text = countText(value)
  return text === '-' ? '-' : `${text} 人`
}

/** 外层汇总：人数口径。申报人数=有申报的员工数，待评人数=还有未评完申报的员工数；全部缺失时返回 null 而不是 0。 */
export function adjustmentOuterStats(tasks: any[]) {
  const sum = (key: string) => {
    const values = tasks
      .map(row => row?.[key])
      .filter((value: unknown) => value !== null && value !== undefined && value !== '')
      .map((value: unknown) => Number(value))
      .filter((value: number) => Number.isFinite(value))
    return values.length ? values.reduce((total, value) => total + value, 0) : null
  }
  return {
    tasks: tasks.length,
    participants: sum('participant_count'),
    claimants: sum('claim_employee_count'),
    pendingEmployees: sum('pending_employee_count')
  }
}
