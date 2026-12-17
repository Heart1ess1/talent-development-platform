import {describe,expect,it} from 'vitest'
import {
  EVALUATION_GROUP_CONFIG,EVALUATION_GROUP_MINE,EVALUATION_GROUP_RESULT,EVALUATION_GROUP_RUN,
  activeMenuPath,menuPaths,openedMenuGroups,evaluationMenuItems,showsGroupTitle
} from './menuSupport'

const perms=(...codes:string[])=>(permission:string)=>codes.includes(permission)

describe('综合评价菜单分组',()=>{
  it('管理员菜单按配置 / 执行 / 结果 / 我的分段，且不再有评分任务入口',()=>{
    const items=evaluationMenuItems(perms('evaluation:view','evaluation:manage','evaluation:submit'),false)
    expect(items.map(item=>item.label)).toEqual(['评价工作台','模板与方案','加减分','评价','答辩','关联修订审核','结果中心','我的评分（待办）'])
    expect(items.some(item=>item.to==='/evaluation/assignments')).toBe(false)
    expect(items.filter(item=>item.group===EVALUATION_GROUP_CONFIG).map(item=>item.label)).toEqual(['模板与方案','加减分'])
    expect(items.filter(item=>item.group===EVALUATION_GROUP_RUN).map(item=>item.label)).toEqual(['评价','答辩','关联修订审核'])
    expect(items.filter(item=>item.group===EVALUATION_GROUP_RESULT).map(item=>item.label)).toEqual(['结果中心'])
    expect(items.filter(item=>item.group===EVALUATION_GROUP_MINE).map(item=>item.label)).toEqual(['我的评分（待办）'])
  })

  it('分组标题只在同组第一项出现',()=>{
    const items=evaluationMenuItems(perms('evaluation:view','evaluation:manage'),false)
    expect(showsGroupTitle(items,0)).toBe(false)
    expect(showsGroupTitle(items,1)).toBe(true)
    expect(showsGroupTitle(items,2)).toBe(false)
    expect(showsGroupTitle(items,3)).toBe(true)
    expect(showsGroupTitle(items,4)).toBe(false)
  })

  it('只有查看权限时不出现管理项，评分人只看到待办',()=>{
    const viewer=evaluationMenuItems(perms('evaluation:view'),false)
    expect(viewer.map(item=>item.label)).toEqual(['评价工作台','模板与方案','评价','结果中心'])
    const reviewer=evaluationMenuItems(perms('evaluation:view','evaluation:submit'),false)
    expect(reviewer.map(item=>item.label)).toContain('我的评分（待办）')
    expect(reviewer.every(item=>item.group!==EVALUATION_GROUP_MINE||item.to==='/evaluation/my-tasks')).toBe(true)
  })

  it('员工只有我的评价和我的加分申报，且不带分组标题',()=>{
    const items=evaluationMenuItems(perms('evaluation:view'),true)
    expect(items.map(item=>item.label)).toEqual(['我的评价','我的加分申报'])
    expect(items.every(item=>!item.group)).toBe(true)
  })

  it('区域经理只保留评价与本人待办，不出现模板、答辩和结果中心',()=>{
    const items=evaluationMenuItems(perms('evaluation:view','evaluation:submit'),false,'AREA_MANAGER')
    expect(items.map(item=>item.label)).toEqual(['评价','我的评分（待办）'])
    expect(items.map(item=>item.to)).toEqual(['/evaluation','/evaluation/my-tasks'])
    expect(items.some(item=>['/evaluation/templates','/evaluation/results','/evaluation/defenses'].includes(item.to||''))).toBe(false)
  })

  it('各评分角色都有评价入口与本人待办',()=>{
    const permissions:Record<string,string[]>={MENTOR:['evaluation:view','evaluation:submit'],STATION_MANAGER:['evaluation:view','evaluation:submit'],TRAINING_ADMIN:['evaluation:view','evaluation:submit','evaluation:manage']}
    for(const [role,codes] of Object.entries(permissions)){
      const items=evaluationMenuItems(perms(...codes),false,role)
      expect(items.map(item=>item.to)).toContain('/evaluation')
      expect(items.map(item=>item.to)).toContain('/evaluation/my-tasks')
    }
  })
})

describe('菜单高亮与展开',()=>{
  const evaluationPaths=['/evaluation','/evaluation/defenses','/evaluation/results']

  it('深层页面按最长前缀命中父级菜单',()=>{
    expect(activeMenuPath(evaluationPaths,'/evaluation/defenses/quarter')).toBe('/evaluation/defenses')
    expect(activeMenuPath(evaluationPaths,'/evaluation/assignments/12')).toBe('/evaluation')
    expect(activeMenuPath(evaluationPaths,'/evaluation/results')).toBe('/evaluation/results')
    expect(activeMenuPath(evaluationPaths,'/dashboard')).toBeUndefined()
  })

  it('深层路径让所属一级分组保持展开',()=>{
    const menus=[{label:'综合评价',children:[{to:'/evaluation',label:'评价'},{to:'/evaluation/results',label:'结果中心'}]},{label:'文件中心',children:[{to:'/files',label:'文件中心'}]}]
    expect(openedMenuGroups(menus,'/evaluation/results/history-imports')).toEqual(['综合评价'])
    expect(openedMenuGroups(menus,'/files/my-requests')).toEqual(['文件中心'])
  })

  it('menuPaths 收集到所有可跳转路径',()=>{
    const menus=[{to:'/dashboard',label:'进度概览'},{label:'综合评价',children:[{to:'/evaluation',label:'评价'}]}]
    expect(menuPaths(menus)).toEqual(['/dashboard','/evaluation'])
  })
})
