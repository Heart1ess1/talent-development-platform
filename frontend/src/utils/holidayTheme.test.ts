import {describe,expect,it} from 'vitest'
import {DEFAULT_CHRISTMAS_EXPIRES_AT,MAX_TIMER_DELAY,effectiveTheme,expiryForPicker,expiryWait,formatExpiryLabel,isExpiryInFuture,parseExpiry} from './holidayTheme'

describe('holiday theme helpers',()=>{
  it('ignores expiry without a christmas request',()=>{
    expect(effectiveTheme(undefined,null)).toBe('CLASSIC')
    expect(effectiveTheme('CLASSIC',DEFAULT_CHRISTMAS_EXPIRES_AT)).toBe('CLASSIC')
  })

  it('stays on christmas until the deadline and falls back afterwards',()=>{
    const deadline=parseExpiry(DEFAULT_CHRISTMAS_EXPIRES_AT)!
    expect(effectiveTheme('CHRISTMAS',DEFAULT_CHRISTMAS_EXPIRES_AT,deadline-1000)).toBe('CHRISTMAS')
    expect(effectiveTheme('CHRISTMAS',DEFAULT_CHRISTMAS_EXPIRES_AT,deadline)).toBe('CLASSIC')
    expect(effectiveTheme('CHRISTMAS',DEFAULT_CHRISTMAS_EXPIRES_AT,deadline+1000)).toBe('CLASSIC')
  })

  it('survives missing or broken expiry values',()=>{
    expect(parseExpiry(null)).toBeNull()
    expect(parseExpiry('not-a-date')).toBeNull()
    expect(effectiveTheme('CHRISTMAS','not-a-date')).toBe('CHRISTMAS')
  })

  it('converts stored +08:00 deadlines into picker values and labels',()=>{
    expect(expiryForPicker('2026-12-25T23:59:59+08:00')).toBe('2026-12-25T23:59:59')
    expect(expiryForPicker(null)).toBe('')
    expect(formatExpiryLabel('2026-12-25T23:59:59+08:00')).toBe('2026-12-25 23:59')
  })

  it('only accepts deadlines in the future',()=>{
    expect(isExpiryInFuture('2026-12-25T23:59:59',parseExpiry('2026-12-20T00:00:00+08:00')!)).toBe(true)
    expect(isExpiryInFuture('2026-12-19T23:59:59',parseExpiry('2026-12-20T00:00:00+08:00')!)).toBe(false)
    expect(isExpiryInFuture('',Date.now())).toBe(false)
  })

  it('waits in segments beyond the setTimeout limit instead of expiring early',()=>{
    const start=parseExpiry('2026-12-20T00:00:00+08:00')!
    const deadline='2027-02-01T00:00:00+08:00'
    const wait=expiryWait(deadline,start)!
    expect(wait).toBe(parseExpiry(deadline)!-start)
    expect(wait).toBeGreaterThan(MAX_TIMER_DELAY)
    // 被 setTimeout 上限提前唤醒时剩余时间仍大于 0，调用方应继续等待而不是切回经典
    expect(expiryWait(deadline,start+MAX_TIMER_DELAY)).toBeGreaterThan(0)
  })

  it('reports the remaining wait and reaches zero only at the deadline',()=>{
    const deadline=parseExpiry('2026-12-25T23:59:59+08:00')!
    expect(expiryWait('2026-12-25T23:59:59+08:00',deadline)).toBe(0)
    expect(expiryWait('2026-12-25T23:59:59+08:00',deadline+1)).toBeLessThan(0)
    expect(expiryWait(null,deadline)).toBeNull()
  })
})
