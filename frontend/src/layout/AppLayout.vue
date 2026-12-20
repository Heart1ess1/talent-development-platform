<script setup lang="ts">
import {computed,ref,watch,type Directive} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import {Aim,ArrowDown,Calendar,CircleCheck,DataAnalysis,EditPen,FolderOpened,Loading,Location,Lock,Notebook,Odometer,Reading,Setting,Sunny,SwitchButton,Tickets,User} from '@element-plus/icons-vue'
import {useAuthStore} from '@/stores/auth'
import {useThemeStore} from '@/stores/theme'
import {resolveAccessRedirect} from '@/router'
import {avatarUrl,nameInitial} from '@/utils/avatar'
import {roleLabel as formatRoleLabel,type Role} from '@/utils/role'
import {clearRoleTodos,loadRoleTodos} from '@/utils/roleTodo'
import {activeMenuPath,evaluationMenuItems,menuPaths,openedMenuGroups,showsGroupTitle,type MenuItem} from './menuSupport'
import ComplianceFooter from '@/components/ComplianceFooter.vue'
import HolidayThemeDialog from '@/components/HolidayThemeDialog.vue'
import HolidayGarland from '@/components/holiday/HolidayGarland.vue'
import HolidayReindeer from '@/components/holiday/HolidayReindeer.vue'
import HolidaySnow from '@/components/holiday/HolidaySnow.vue'
import HolidayTree from '@/components/holiday/HolidayTree.vue'
import SantaHat from '@/components/holiday/SantaHat.vue'

const auth=useAuthStore(),route=useRoute(),router=useRouter()
/** 两处节日小装饰只在圣诞皮肤下渲染，且都用绝对定位/弹性空隙，不改变经典布局。 */
const holidayTheme=useThemeStore()
const isChristmas=computed(()=>holidayTheme.isChristmas)
/** 让 Element Plus 菜单项与子菜单标题进入 Tab 顺序，并支持回车/空格激活。 */
const menuKeyboardCleanup=new WeakMap<HTMLElement,()=>void>()
const menuKeyboardTargets=new WeakMap<HTMLElement,HTMLElement>()
function syncSubmenuSemantics(el:HTMLElement,title:HTMLElement){
  title.setAttribute('role','button')
  title.setAttribute('aria-haspopup','true')
  const expanded=el.getAttribute('aria-expanded')==='true'||el.classList.contains('is-opened')
  title.setAttribute('aria-expanded',expanded?'true':'false')
}
const vMenuKeyboard:Directive<HTMLElement>={
  mounted(el){
    const isMenuItem=el.matches('.el-menu-item')
    const target=isMenuItem?el:el.querySelector<HTMLElement>(':scope > .el-sub-menu__title')
    if(!target)return
    menuKeyboardTargets.set(el,target)
    target.tabIndex=0
    if(!isMenuItem)syncSubmenuSemantics(el,target)
    const onKeydown=(event:KeyboardEvent)=>{
      if(event.key!=='Enter'&&event.key!==' '&&event.key!=='Spacebar')return
      event.preventDefault()
      if(event.repeat)return
      target.click()
    }
    target.addEventListener('keydown',onKeydown)
    menuKeyboardCleanup.set(el,()=>target.removeEventListener('keydown',onKeydown))
  },
  updated(el){
    const target=menuKeyboardTargets.get(el)
    if(target&&!el.matches('.el-menu-item'))syncSubmenuSemantics(el,target)
  },
  unmounted(el){
    menuKeyboardCleanup.get(el)?.()
    menuKeyboardCleanup.delete(el)
    menuKeyboardTargets.delete(el)
  }
}
const userInitials=computed(()=>{
  const name=auth.user?.displayName?.trim()||auth.user?.username||'用户'
  return nameInitial(name)
})
const userAvatar=computed(()=>avatarUrl(auth.user?.avatarToken))
const roleLabel=computed(()=>formatRoleLabel(auth.user?.role))
const isEmployee=computed(()=>auth.user?.role==='EMPLOYEE')
const accountEntryTitle=computed(()=>isEmployee.value?'个人资料':'账号设置')
const accountEntryDescription=computed(()=>isEmployee.value
  ?'修改证件照、个人资料与登录密码'
  :'修改头像与登录密码'
)
const examChildren=computed<MenuItem[]>(()=>{
  const children:MenuItem[]=auth.can('exam:manage')
    ?[
      {to:'/exams/questions',label:'题库管理'},
      {to:'/exams/papers',label:'试卷管理'},
      {to:'/exams/plans',label:'考试计划'},
      {to:'/exams/daily-plans',label:'每日练习计划'},
      {to:'/exams/results',label:'成绩管理'}
    ]
    :[{to:'/exams/results',label:'考试成绩'}]
  if(auth.can('history:import'))children.push({to:'/exams/results/history-imports',label:'历史成绩导入'})
  children.push({to:'/exams/daily',label:'每日练习'})
  return children
})
const courseChildren=computed<MenuItem[]>(()=>{
  if(isEmployee.value)return [
    {to:'/courses/my',label:'我的课程'},
    {to:'/courses/learning',label:'课件学习'},
    {to:'/courses/attendance',label:'签到记录'}
  ]
  const children:MenuItem[]=[]
  if(auth.can('course:manage'))children.push(
    {to:'/courses/manage',label:'课程库'},
    {to:'/courses/sessions',label:'场次安排'},
    {to:'/courses/materials',label:'课件管理'}
  )
  children.push({to:'/courses/attendance',label:auth.can('attendance:manage')?'签到管理':'签到记录'})
  return children
})
const fileChildren=computed<MenuItem[]>(()=>{
  const children:MenuItem[]=[{to:'/files',label:'文件中心'}]
  if(auth.can('file:manage'))children.push({to:'/files/manage',label:'文件管理'})
  if(auth.can('file:approve'))children.push({to:'/files/approvals',label:'下载审批'})
  children.push({to:'/files/my-requests',label:'我的下载申请'})
  return children
})
const personnelChildren=computed<MenuItem[]>(()=>{
  const children:MenuItem[]=[
    {to:'/employee-directory',label:'人员台账'},
    {to:'/location-reports',label:'人员流动'}
  ]
  if(auth.can('master:manage'))children.push({to:'/station-change-review',label:'调站审批'})
  if(auth.can('user:ops-role:manage'))children.push({to:'/station-responsibilities',label:'站长与区域经理管理'})
  if(auth.can('master:manage'))children.push({to:'/dictionaries',label:'字典值管理'})
  return children
})
const evaluationChildren=computed<MenuItem[]>(()=>evaluationMenuItems(permission=>auth.can(permission),isEmployee.value,auth.user?.role))
const menus=computed<MenuItem[]>(()=>{
  if(['AREA_MANAGER','TRAINING_DIRECTOR'].includes(auth.user?.role||''))return [
    {to:'/dashboard',label:'进度概览',icon:Odometer},
    ...(auth.user?.role==='AREA_MANAGER'?[{label:'综合评价',icon:DataAnalysis,children:evaluationChildren.value}]:[]),
    {label:'人员管理',icon:User,children:personnelChildren.value},
    {to:'/leave-requests',label:'请假审批',icon:Calendar},
    {label:'文件中心',icon:FolderOpened,children:fileChildren.value}
  ]
  return [
  {to:'/dashboard',label:'进度概览',icon:Odometer},
  ...(isEmployee.value
    ?[{to:'/location-reports',label:'位置报备',permission:'employee:read',icon:Location}]
    :[{label:'人员管理',permission:'employee:read',icon:User,children:personnelChildren.value}]
  ),
  ...(isEmployee.value||auth.can('leave:view')?[{to:'/leave-requests',label:isEmployee.value?'我的请假':'请假审批',icon:Calendar}]:[]),
  {label:isEmployee.value?'课程学习':'课程管理',icon:Reading,children:courseChildren.value},
  {label:'文件中心',icon:FolderOpened,children:fileChildren.value},
  ...(isEmployee.value
    ?[{to:'/tasks',label:'我的任务',icon:Tickets}]
    :[{label:'闯关任务',icon:Aim,children:[
      ...(auth.can('task:manage')?[
        {to:'/training-plans/manage',label:'任务管理'},
        {to:'/training-plans/tasks',label:'任务编排'},
        {to:'/tasks',label:'任务下发'}
      ]:[]),
      {to:'/training-plans/tracking',label:'任务跟踪'},
      {to:'/task-scoring',label:'任务评分',permission:'task:score'}
    ]}]
  ),
  {label:'综合评价',icon:DataAnalysis,permission:'evaluation:view',children:evaluationChildren.value},
  ...(isEmployee.value
    ?[{to:'/exams/my',label:'我的考试',icon:EditPen},{to:'/exams/daily',label:'每日练习',icon:Notebook}]
    :[{label:'考试中心',icon:EditPen,children:examChildren.value}]
  ),
  {to:'/users',label:'账号管理',permission:'user:employee:manage',icon:Setting}
].filter(x=>!x.permission||auth.can(x.permission))})
const activeMenuGroups=computed(()=>openedMenuGroups(menus.value,route.path))
const menuActivePath=computed(()=>activeMenuPath(menuPaths(menus.value),route.path)||route.path)
const menuRef=ref<any>()
watch(activeMenuGroups,groups=>{for(const label of groups)menuRef.value?.open?.(label)}, {immediate:true})
const mobileMenus=computed(()=>{
  if(isEmployee.value)return menus.value.filter(item=>item.to).slice(0,4)
  return menus.value.flatMap(item=>item.children?.length
    ?item.children
    :item.to?[item]:[]
  ).slice(0,4)
})
const ROLE_COMMAND='role:'
const switching=ref(false)
const themeDialogVisible=ref(false)
/** 节日主题为全局设置，仅超级管理员有切换入口，其他角色只跟随。 */
const canManageTheme=computed(()=>auth.can('theme:manage'))
const todos=ref<Record<string,number|null>>({})
const todosLoading=ref(false)
const multiRole=computed(()=>auth.availableRoles.length>1)
function todoOf(role:Role){const value=todos.value[role];return typeof value==='number'?value:null}
async function loadTodos(){
  if(!multiRole.value||todosLoading.value||!auth.user)return
  const token=localStorage.getItem('token')
  if(!token)return
  todosLoading.value=true
  try{todos.value=await loadRoleTodos(token,auth.availableRoles,auth.activeRole,auth.user.id)}
  catch{todos.value={}}
  finally{todosLoading.value=false}
}
function onUserMenuVisible(visible:boolean){if(visible)void loadTodos()}
async function switchTo(role:Role){
  if(switching.value||role===auth.activeRole)return
  switching.value=true
  try{
    const confirmed=await ElMessageBox.confirm(`切换为「${formatRoleLabel(role)}」后页面会刷新，未保存的修改请先保存。`,'切换身份',{confirmButtonText:'切换并刷新',cancelButtonText:'取消',type:'warning'}).catch(()=>false)
    if(!confirmed)return
    await auth.switchRole(role)
    clearRoleTodos(auth.user?.id)
    const redirect=resolveAccessRedirect(route)
    if(redirect){
      ElMessage.warning(`已切换为「${formatRoleLabel(role)}」，当前身份无权访问原页面，已返回首页`)
      await router.replace(redirect)
      return
    }
    location.reload()
  }catch(e:any){
    ElMessage.error(e?.response?.data?.message||'切换身份失败，请稍后重试')
  }finally{switching.value=false}
}
function logout(){const userId=auth.user?.id;clearRoleTodos(userId);auth.logout();router.push('/login')}
function handleUserCommand(command:string){
  if(command.startsWith(ROLE_COMMAND)){void switchTo(command.slice(ROLE_COMMAND.length) as Role);return}
  if(command==='theme'){themeDialogVisible.value=true;return}
  if(command==='settings')router.push('/profile')
  if(command==='logout')logout()
}
</script>

<template>
  <el-container class="shell">
    <div v-if="isChristmas" class="shell-snow" aria-hidden="true"><HolidaySnow :count="12"/></div>
    <el-aside width="220px" class="sidebar desktop-only">
      <div class="brand">人才培养平台<span v-if="isChristmas" class="brand-holiday" aria-hidden="true"><HolidayTree :size="22"/><SantaHat class="brand-holiday-hat" :size="14" :tilt="-16"/></span></div>
      <el-menu ref="menuRef" :default-active="menuActivePath" :default-openeds="activeMenuGroups" router>
        <template v-for="m in menus" :key="m.to||m.label">
          <el-sub-menu v-if="m.children?.length" v-menu-keyboard :index="m.label">
            <template #title>
              <el-icon v-if="m.icon" class="menu-icon"><component :is="m.icon"/></el-icon>
              <span class="menu-label">{{m.label}}</span>
            </template>
            <template v-for="(child,index) in m.children" :key="child.to||child.label">
              <li v-if="showsGroupTitle(m.children,index)" class="menu-group-title" role="presentation">{{child.group}}</li>
              <el-menu-item v-menu-keyboard :index="child.to">{{child.label}}</el-menu-item>
            </template>
          </el-sub-menu>
          <el-menu-item v-else v-menu-keyboard :index="m.to">
            <el-icon v-if="m.icon" class="menu-icon"><component :is="m.icon"/></el-icon>
            <span class="menu-label">{{m.label}}</span>
          </el-menu-item>
        </template>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header>
        <div class="mobile-brand">一人一画像人才培养平台</div>
        <HolidayReindeer v-if="isChristmas" class="header-reindeer"/>
        <HolidayGarland v-if="isChristmas" class="header-garland"/>
        <el-dropdown trigger="click" placement="bottom-end" @visible-change="onUserMenuVisible" @command="handleUserCommand">
          <button class="profile-trigger" type="button" aria-label="打开个人账号菜单">
            <el-avatar :size="36" :src="userAvatar" class="header-avatar">{{userInitials}}</el-avatar>
            <span class="user-copy">
              <strong>{{auth.user?.displayName}}</strong>
              <span>{{roleLabel}}</span>
            </span>
            <el-icon v-if="switching" class="dropdown-arrow is-loading"><Loading/></el-icon>
            <el-icon v-else class="dropdown-arrow"><ArrowDown/></el-icon>
            <span v-if="auth.user?.mustChangePassword" class="security-dot" title="需要修改密码"></span>
          </button>
          <template #dropdown>
            <el-dropdown-menu class="account-menu">
              <div class="account-menu-head">
                <el-avatar :size="40" :src="userAvatar" class="header-avatar">{{userInitials}}</el-avatar>
                <div>
                  <strong>{{auth.user?.displayName}}</strong>
                  <span>@{{auth.user?.username}} · {{roleLabel}}</span>
                </div>
              </div>
              <template v-if="multiRole">
                <div class="account-menu-section">
                  <div class="account-menu-caption">切换身份</div>
                  <el-dropdown-item v-for="role in auth.availableRoles" :key="role" :command="`${ROLE_COMMAND}${role}`" :disabled="switching">
                    <div class="role-option" :class="{current:role===auth.activeRole}">
                      <el-icon v-if="role===auth.activeRole" class="role-option-mark"><CircleCheck/></el-icon>
                      <el-icon v-else-if="switching" class="role-option-mark is-loading"><Loading/></el-icon>
                      <span class="role-option-name">{{formatRoleLabel(role)}}</span>
                      <span v-if="todoOf(role)!==null" class="role-option-count" :class="{zero:todoOf(role)===0}" title="该身份待办数">{{todoOf(role)}}</span>
                      <span v-if="role===auth.activeRole" class="role-option-tag">当前</span>
                    </div>
                  </el-dropdown-item>
                  <div v-if="todosLoading" class="account-menu-hint">正在加载各身份待办…</div>
                  <div v-else-if="switching" class="account-menu-hint">正在切换身份，页面即将刷新…</div>
                </div>
                <div class="account-menu-divider"></div>
              </template>
              <el-dropdown-item v-if="canManageTheme" command="theme" :icon="Sunny">
                <div class="account-menu-item">
                  <strong>节日主题</strong>
                  <span>切换经典 / 圣诞限时皮肤（全站生效）</span>
                </div>
              </el-dropdown-item>
              <el-dropdown-item command="settings" :icon="Lock">
                <div class="account-menu-item">
                  <strong>{{accountEntryTitle}}</strong>
                  <span>{{accountEntryDescription}}</span>
                </div>
              </el-dropdown-item>
              <el-dropdown-item command="logout" :icon="SwitchButton" divided>退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </el-header>
      <el-main><router-view/></el-main>
      <ComplianceFooter class="app-compliance"/>
      <el-footer class="mobile-nav"><router-link v-for="m in mobileMenus" :key="m.to" :to="m.to!">{{m.label}}</router-link></el-footer>
    </el-container>
    <HolidayThemeDialog v-model="themeDialogVisible"/>
  </el-container>
</template>

<style scoped>
.shell{min-height:100vh}
.sidebar{background:var(--app-sidebar-bg);border-right:1px solid var(--app-border)}
.brand,.mobile-brand{height:64px;display:flex;align-items:center;font-size:20px;font-weight:700;padding:0 22px;color:var(--app-primary)}
header{height:64px;padding:0 22px;background:var(--app-primary);color:#fff;display:flex;align-items:center;justify-content:space-between}
.brand{background:var(--app-primary);color:#fff}
.brand{position:relative}
.brand-holiday{position:absolute;right:14px;top:50%;transform:translateY(-50%);display:inline-flex;align-items:flex-end;pointer-events:none}
.brand-holiday-hat{position:absolute;top:-8px;right:-7px;z-index:1}
.header-reindeer{margin-left:auto;margin-right:10px;flex:0 0 auto}
.header-garland{margin-left:0;margin-right:8px;flex:0 0 auto}
@media(max-width:900px){.header-reindeer,.header-garland{display:none}}
.mobile-brand{padding:0;color:#fff}

.sidebar :deep(.el-menu){
  --el-menu-bg-color:transparent;
  --el-menu-text-color:var(--app-sidebar-text);
  --el-menu-active-color:var(--app-primary);
  --el-menu-hover-bg-color:var(--app-sidebar-hover-bg);
  --el-menu-item-height:var(--app-sidebar-item-height);
  --el-menu-sub-item-height:var(--app-sidebar-sub-item-height);
  --el-menu-item-font-size:var(--app-sidebar-font-size);
  --el-menu-base-level-padding:var(--app-sidebar-padding-x);
  padding:var(--app-sidebar-menu-padding);
  border-right:0;
  background:transparent;
}
.sidebar :deep(.el-menu-item),
.sidebar :deep(.el-sub-menu__title){
  height:var(--app-sidebar-item-height);
  margin:var(--app-sidebar-item-gap-y) 0;
  padding:0 var(--app-sidebar-padding-x);
  border-radius:var(--app-sidebar-radius);
  color:var(--app-sidebar-text-strong);
  font-size:var(--app-sidebar-font-size);
  font-weight:600;
  line-height:var(--app-sidebar-item-height);
  transition:background-color var(--app-sidebar-transition),color var(--app-sidebar-transition);
}
.sidebar :deep(.el-sub-menu__title){padding-right:calc(var(--app-sidebar-padding-x) + var(--app-sidebar-arrow-space))}
.sidebar :deep(.el-menu-item:hover),
.sidebar :deep(.el-sub-menu__title:hover){background:var(--app-sidebar-hover-bg)}
.sidebar :deep(.el-menu-item:focus-visible),
.sidebar :deep(.el-sub-menu__title:focus-visible){
  outline:var(--app-sidebar-focus-width) solid var(--app-primary);
  outline-offset:var(--app-sidebar-focus-offset);
}
.sidebar :deep(.menu-icon){width:var(--app-sidebar-icon-size);margin-right:var(--app-sidebar-icon-gap);color:inherit;font-size:var(--app-sidebar-icon-size);opacity:.75;transition:opacity var(--app-sidebar-transition)}
.sidebar :deep(.menu-group-title){list-style:none;margin:10px 0 2px;padding:0 var(--app-sidebar-padding-x);color:#9aa0a6;font-size:12px;font-weight:700;letter-spacing:.08em;pointer-events:none}
.sidebar :deep(.el-sub-menu__icon-arrow){right:var(--app-sidebar-padding-x);color:inherit;opacity:.5;transition:transform var(--el-transition-duration),opacity var(--app-sidebar-transition)}
.sidebar :deep(.el-menu--inline){position:relative;padding:var(--app-sidebar-inline-padding)}
.sidebar :deep(.el-menu--inline)::before{content:"";position:absolute;top:var(--app-sidebar-guide-top);bottom:var(--app-sidebar-guide-bottom);left:calc(var(--app-sidebar-padding-x) + var(--app-sidebar-guide-offset));width:var(--app-sidebar-guide-width);background:var(--app-sidebar-guide)}
.sidebar :deep(.el-menu--inline .el-menu-item){
  height:auto;
  min-height:var(--app-sidebar-sub-item-height);
  margin:var(--app-sidebar-sub-item-gap-y) 0;
  padding:var(--app-sidebar-sub-padding-y) var(--app-sidebar-padding-x) var(--app-sidebar-sub-padding-y) var(--app-sidebar-sub-indent);
  border-radius:var(--app-sidebar-radius);
  color:var(--app-sidebar-text);
  font-size:var(--app-sidebar-sub-font-size);
  font-weight:400;
  line-height:1.5;
  white-space:normal;
}
.sidebar :deep(.el-menu > .el-sub-menu){margin:var(--app-sidebar-submenu-margin-top) 0 var(--app-sidebar-submenu-margin-bottom)}
.sidebar :deep(.el-menu-item.is-active){
  background:var(--app-sidebar-active-bg);
  color:var(--app-primary);
  font-weight:600;
}
.sidebar :deep(.el-menu > .el-menu-item.is-active)::before{
  content:"";position:absolute;top:50%;left:0;width:var(--app-sidebar-indicator-width);height:var(--app-sidebar-indicator-height);border-radius:0 var(--app-sidebar-indicator-radius) var(--app-sidebar-indicator-radius) 0;background:var(--app-sidebar-indicator);transform:translateY(-50%);
}
.sidebar :deep(.el-sub-menu.is-active > .el-sub-menu__title){color:var(--app-primary)}
.sidebar :deep(.el-menu-item.is-active .menu-icon),
.sidebar :deep(.el-sub-menu.is-active > .el-sub-menu__title .menu-icon){opacity:1}
.profile-trigger{position:relative;display:flex;align-items:center;gap:10px;min-height:46px;padding:5px 8px 5px 6px;border:0;border-radius:10px;color:inherit;background:transparent;font:inherit;text-align:left;cursor:pointer;transition:background .18s ease}
.profile-trigger:hover{background:rgba(255,255,255,.14)}
.profile-trigger:focus-visible{background:rgba(255,255,255,.14);outline:2px solid #fff;outline-offset:2px}
.header-avatar{color:var(--app-primary);background:linear-gradient(145deg,var(--app-primary-soft),var(--app-primary-soft));font-size:14px;font-weight:700}
.header-avatar :deep(img){object-fit:cover}
.user-copy{display:flex;flex-direction:column;gap:2px;min-width:80px}
.user-copy strong{max-width:150px;overflow:hidden;color:#fff;font-size:14px;font-weight:600;text-overflow:ellipsis;white-space:nowrap}
.user-copy>span{color:rgba(255,255,255,.8);font-size:14px}
.dropdown-arrow{color:rgba(255,255,255,.8);font-size:14px;transition:transform .18s ease}
.profile-trigger:hover .dropdown-arrow{transform:translateY(1px)}
.security-dot{position:absolute;top:4px;left:34px;width:8px;height:8px;border:2px solid #fff;border-radius:50%;background:#e99a2b}
.account-menu{width:278px;padding:7px}
.account-menu-head{display:flex;align-items:center;gap:11px;padding:8px 9px 12px;margin-bottom:4px;border-bottom:1px solid #f0f0f0}
.account-menu-head>div{display:flex;flex-direction:column;gap:3px;min-width:0}
.account-menu-head strong{overflow:hidden;color:#313131;font-size:14px;text-overflow:ellipsis;white-space:nowrap}
.account-menu-head span{overflow:hidden;color:#959595;font-size:14px;text-overflow:ellipsis;white-space:nowrap}
.account-menu-item{display:flex;flex-direction:column;gap:2px;padding:3px 0}
.account-menu-item strong{color:#3f3f3f;font-size:14px;font-weight:500}
.account-menu-item span{color:#a1a1a1;font-size:14px}
.account-menu-section{padding:2px 0 4px}
.account-menu-caption{padding:5px 12px 7px;color:#959595;font-size:13px}
.account-menu-hint{padding:4px 12px 2px;color:#a1a1a1;font-size:13px}
.account-menu-divider{height:1px;margin:4px 9px;background:#f0f0f0}
.role-option{display:flex;align-items:center;gap:8px;min-width:0;padding:2px 0}
.role-option-mark{color:var(--app-primary);font-size:15px}
.role-option-name{flex:1;overflow:hidden;color:#3f3f3f;font-size:14px;text-overflow:ellipsis;white-space:nowrap}
.role-option.current .role-option-name{color:var(--app-primary);font-weight:600}
.role-option-count{min-width:20px;padding:0 6px;border-radius:9px;color:#fff;background:#e99a2b;font-size:12px;line-height:18px;text-align:center}
.role-option-count.zero{color:#a1a1a1;background:#f0f0f0}
.role-option-tag{padding:0 6px;border:1px solid var(--app-primary);border-radius:9px;color:var(--app-primary);font-size:12px;line-height:16px}
main{padding:0}
.app-compliance{flex:0 0 auto}
.mobile-nav{display:none}
@media(max-width:800px){
  header{padding:0 12px;justify-content:space-between}
  .mobile-brand{display:flex;padding:0;font-size:16px;flex:1;min-width:0;white-space:nowrap}
  .profile-trigger{gap:7px;padding-right:5px}
  .user-copy{min-width:0}
  .user-copy strong{max-width:86px}
  .user-copy>span{display:none}
  .mobile-nav{position:fixed;display:flex;bottom:0;left:0;right:0;background:#fff;height:54px;justify-content:space-around;align-items:center;border-top:1px solid #ddd;z-index:10}
  .mobile-nav a{font-size:14px;color:#626262;text-decoration:none}
  .mobile-nav a.router-link-active{color:var(--app-primary)}
  main{padding-bottom:55px}
  .app-compliance{padding-bottom:68px}
}
</style>
