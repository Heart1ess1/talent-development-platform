import {describe,expect,it,vi} from 'vitest'

vi.mock('@/stores/auth',()=>({useAuthStore:()=>{throw new Error('用例必须显式传入 auth 替身')}}))

import {resolveAccessRedirect} from './routerAccess'

type FakeRole='EMPLOYEE'|'MENTOR'|'STATION_MANAGER'|'AREA_MANAGER'|'TRAINING_ADMIN'|'TRAINING_DIRECTOR'|'ADMIN'

function auth(role:FakeRole|null,options:{mustChangePassword?:boolean;permissions?:string[]}={}){
  const permissions=options.permissions||[]
  return {
    user:role?{role,mustChangePassword:!!options.mustChangePassword,permissions}:null,
    can:(permission:string)=>permissions.includes(permission)
  }
}

const route=(path:string)=>({path,fullPath:path,meta:{}})

describe('resolveAccessRedirect 我的培养画像',()=>{
  it('lets employees open the self portrait page',()=>{
    expect(resolveAccessRedirect(route('/my-portrait'),auth('EMPLOYEE') as any)).toBeNull()
  })

  it('redirects every non-employee role away from the self portrait page',()=>{
    expect(resolveAccessRedirect(route('/my-portrait'),auth('MENTOR') as any)).toBe('/dashboard')
    expect(resolveAccessRedirect(route('/my-portrait'),auth('STATION_MANAGER') as any)).toBe('/dashboard')
    expect(resolveAccessRedirect(route('/my-portrait'),auth('ADMIN') as any)).toBe('/dashboard')
  })

  it('keeps the login guard and the temporary password redirect ahead of it',()=>{
    expect(resolveAccessRedirect(route('/my-portrait'),auth(null) as any)).toEqual({path:'/login',query:{redirect:'/my-portrait'}})
    expect(resolveAccessRedirect(route('/my-portrait'),auth('EMPLOYEE',{mustChangePassword:true}) as any)).toBe('/profile')
  })

  it('keeps employee self-service pages reachable',()=>{
    expect(resolveAccessRedirect(route('/profile'),auth('EMPLOYEE') as any)).toBeNull()
    expect(resolveAccessRedirect(route('/dashboard'),auth('EMPLOYEE') as any)).toBeNull()
  })
})

describe('resolveAccessRedirect 员工评价入口',()=>{
  it('lets employees open their own adjustment claims page',()=>{
    expect(resolveAccessRedirect(route('/evaluation/my-adjustments'),auth('EMPLOYEE') as any)).toBeNull()
    expect(resolveAccessRedirect(route('/evaluation/results'),auth('EMPLOYEE') as any)).toBeNull()
  })

  it('still redirects employees away from management evaluation pages',()=>{
    for(const path of ['/evaluation','/evaluation/monthly','/evaluation/quarter','/evaluation/adjustments','/evaluation/templates','/evaluation/results/history-imports']){
      expect(resolveAccessRedirect(route(path),auth('EMPLOYEE') as any)).toBe('/evaluation/results')
    }
  })
})

describe('resolveAccessRedirect 区域经理评价入口',()=>{
  const areaManager=()=>auth('AREA_MANAGER',{permissions:['evaluation:view','evaluation:submit']})

  it('放行评价与我的评分（待办）',()=>{
    expect(resolveAccessRedirect(route('/evaluation'),areaManager() as any)).toBeNull()
    expect(resolveAccessRedirect(route('/evaluation/my-tasks'),areaManager() as any)).toBeNull()
  })

  it('仍拦截评价配置、结果中心与答辩等管理页',()=>{
    for(const path of ['/evaluation/templates','/evaluation/results','/evaluation/defenses','/evaluation/adjustments','/evaluation/assignments']){
      expect(resolveAccessRedirect(route(path),areaManager() as any)).toBe('/dashboard')
    }
  })

  it('没有评价权限的培训总监仍被拦截',()=>{
    expect(resolveAccessRedirect(route('/evaluation'),auth('TRAINING_DIRECTOR') as any)).toBe('/dashboard')
    expect(resolveAccessRedirect(route('/evaluation/my-tasks'),auth('TRAINING_DIRECTOR') as any)).toBe('/dashboard')
  })
})
