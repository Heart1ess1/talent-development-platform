import {afterEach,beforeEach,describe,expect,it,vi} from 'vitest'
import {createPinia,setActivePinia} from 'pinia'
import {MAX_TIMER_DELAY,parseExpiry} from '@/utils/holidayTheme'

vi.mock('@/api',()=>({api:{get:vi.fn(),put:vi.fn()}}))

const attributes:Record<string,string>={}
vi.stubGlobal('document',{documentElement:{setAttribute:(key:string,value:string)=>{attributes[key]=value}}})
vi.stubGlobal('localStorage',{getItem:()=>null,setItem:()=>{}})
vi.stubGlobal('window',{
  get setTimeout(){return globalThis.setTimeout},
  get clearTimeout(){return globalThis.clearTimeout}
})

import {useThemeStore} from './theme'

describe('theme store 到期定时器',()=>{
  const start=new Date('2026-12-20T00:00:00+08:00').getTime()

  beforeEach(()=>{
    vi.useFakeTimers()
    vi.setSystemTime(start)
    setActivePinia(createPinia())
  })
  afterEach(()=>{vi.useRealTimers()})

  it('失效时间超过 setTimeout 上限时先重排定时器，不提前回退经典',()=>{
    const store=useThemeStore()
    store.theme='CHRISTMAS'
    store.requestedTheme='CHRISTMAS'
    store.expiresAt='2027-02-01T00:00:00+08:00'
    store.applyDocument()
    expect(parseExpiry(store.expiresAt)!-start).toBeGreaterThan(MAX_TIMER_DELAY)

    vi.advanceTimersByTime(MAX_TIMER_DELAY)
    expect(store.theme).toBe('CHRISTMAS')
    expect(attributes['data-holiday-theme']).toBe('christmas')

    vi.advanceTimersByTime(parseExpiry(store.expiresAt)!-Date.now())
    expect(store.theme).toBe('CLASSIC')
    expect(store.expired).toBe(true)
    expect(attributes['data-holiday-theme']).toBe('classic')
  })

  it('失效时间在上限内时到点直接回退经典',()=>{
    const store=useThemeStore()
    store.theme='CHRISTMAS'
    store.requestedTheme='CHRISTMAS'
    store.expiresAt='2026-12-21T00:00:00+08:00'
    store.scheduleExpiry()
    expect(store.theme).toBe('CHRISTMAS')
    vi.advanceTimersByTime(24*60*60*1000)
    expect(store.theme).toBe('CLASSIC')
    expect(attributes['data-holiday-theme']).toBe('classic')
  })
})
