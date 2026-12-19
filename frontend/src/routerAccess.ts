import type {RouteLocationRaw,RouteMeta} from 'vue-router';
import {useAuthStore} from '@/stores/auth';

/**
 * 按当前生效身份判断某条路由是否可访问；可访问返回 null，否则返回应跳转的目标。
 * 路由守卫与“切换身份后重新校验当前页面”共用这一份规则，避免两处判断漂移。
 * meta.allowedRoles 用于没有对应权限、但属于自助场景的角色（如 EMPLOYEE 访问请假页）。
 * 抽成独立模块是为了能在不初始化 vue-router/history 的前提下直接单测。
 */
export function resolveAccessRedirect(to:{path:string;fullPath?:string;meta:RouteMeta},a=useAuthStore()):RouteLocationRaw|null{
  if(to.path!='/login'&&!a.user)return {path:'/login',query:{redirect:to.fullPath||to.path}};
  if(to.path==='/login'&&a.user)return '/dashboard';
  if(a.user?.mustChangePassword&&to.path!='/profile')return '/profile';
  const role=a.user?.role;
  const filesAllowed=to.path==='/files'||to.path.startsWith('/files/');
  // 区域经理具备评价查看与提交权限，只额外放行“评价打分”和“我的评分（待办）”两页。
  const evaluationAllowed=role==='AREA_MANAGER'&&['/evaluation','/evaluation/run/scoring','/evaluation/my-tasks'].includes(to.path);
  if(['AREA_MANAGER','TRAINING_DIRECTOR'].includes(role||'')&&!filesAllowed&&!evaluationAllowed&&!['/dashboard','/employee-directory','/location-reports','/leave-requests','/profile'].includes(to.path))return '/dashboard';
  if(role==='EMPLOYEE'&&to.path==='/employee-directory')return '/profile';
  if(role!=='EMPLOYEE'&&to.path==='/my-portrait')return '/dashboard';
  if(role==='EMPLOYEE'&&to.path==='/evaluation')return '/evaluation/results';
  if(role==='EMPLOYEE'&&to.path.startsWith('/evaluation/')&&!['/evaluation/results','/evaluation/my-adjustments'].includes(to.path))return '/evaluation/results';
  if(role==='EMPLOYEE'&&['/courses/manage','/courses/sessions','/courses/materials'].includes(to.path))return '/courses/learning';
  if(role!=='EMPLOYEE'&&['/courses/my','/courses/learning'].includes(to.path))return a.can('course:manage')?'/courses/manage':'/courses/attendance';
  if(role==='EMPLOYEE'&&to.path==='/exams/results')return {path:'/exams/my',query:{section:'results'}};
  if(role!=='EMPLOYEE'&&to.path==='/exams/my')return a.can('exam:manage')?'/exams/plans':'/exams/results';
  const permission=to.meta.permission as string|undefined;
  const allowedRoles=(to.meta.allowedRoles as string[]|undefined)||[];
  if(permission&&!a.can(permission)&&!allowedRoles.includes(role||''))return '/dashboard';
  return null;
}
