import {createRouter,createWebHistory,type RouteLocationRaw,type RouteMeta} from 'vue-router';
import {useAuthStore} from '@/stores/auth';
import {pageTitle} from '@/utils/pageTitle';

const routes=[
  {path:'/login',component:()=>import('@/views/LoginView.vue'),meta:{title:'登录'}},
  {path:'/',component:()=>import('@/layout/AppLayout.vue'),children:[
    {path:'',redirect:'/dashboard'},
    {path:'dashboard',component:()=>import('@/views/DashboardView.vue'),meta:{title:'培养运营工作台'}},
    {path:'employees',redirect:'/employee-directory'},
    {path:'employee-directory',component:()=>import('@/views/EmployeeDirectoryView.vue'),meta:{permission:'employee:read',title:'人员台账'}},
    {path:'location-reports',component:()=>import('@/views/LocationReportsView.vue'),meta:{permission:'employee:read',title:'人员流动'}},
    {path:'leave-requests',component:()=>import('@/views/LeaveRequestsView.vue'),meta:{permission:'leave:view',allowedRoles:['EMPLOYEE'],title:'请假管理'}},
    {path:'station-responsibilities',component:()=>import('@/views/StationResponsibilitiesView.vue'),meta:{permission:'user:ops-role:manage',title:'站长与区域经理管理'}},
    {path:'courses',redirect:()=>useAuthStore().user?.role==='EMPLOYEE'?'/courses/my':'/courses/manage'},
    {path:'courses/manage',component:()=>import('@/views/CourseCatalogView.vue'),meta:{permission:'course:manage',title:'课程库'}},
    {path:'courses/sessions',component:()=>import('@/views/CourseSessionsView.vue'),meta:{permission:'course:manage',title:'场次安排'}},
    {path:'courses/attendance',component:()=>import('@/views/CourseAttendanceView.vue'),meta:{title:'签到管理'}},
    {path:'courses/my',component:()=>import('@/views/MyCoursesView.vue'),meta:{title:'我的课程'}},
    {path:'courses/learning',component:()=>import('@/views/CourseLearningView.vue'),meta:{title:'课件学习'}},
    {path:'courses/materials',component:()=>import('@/views/CoursewareManagementView.vue'),meta:{permission:'course:manage',title:'课件管理'}},
    {path:'training-plans',redirect:'/training-plans/manage'},
    {path:'training-plans/manage',component:()=>import('@/views/TrainingPlanManagementView.vue'),meta:{permission:'task:manage',title:'任务管理'}},
    {path:'training-plans/tasks',component:()=>import('@/views/TrainingPlanTasksView.vue'),meta:{permission:'task:manage',title:'任务编排'}},
    {path:'training-plans/tracking',component:()=>import('@/views/TasksView.vue'),meta:{title:'任务跟踪'}},
    {path:'task-scoring',component:()=>import('@/views/TaskScoringView.vue'),meta:{permission:'task:score',title:'任务评分'}},
    {path:'tasks',component:()=>import('@/views/TasksView.vue'),meta:{title:'任务下发'}},
    {path:'evaluation',redirect:()=>useAuthStore().user?.role==='EMPLOYEE'?'/evaluation/results':'/evaluation/workbench'},
    {path:'evaluation/workbench',component:()=>import('@/views/evaluation/EvaluationWorkbenchView.vue'),meta:{permission:'evaluation:view',title:'评价工作台'}},
    {path:'evaluation/assignments',component:()=>import('@/views/evaluation/EvaluationAssignmentsView.vue'),meta:{permission:'evaluation:manage',title:'评分任务编排'}},
    {path:'evaluation/assignments/:id',component:()=>import('@/views/evaluation/EvaluationAssignmentDetailView.vue'),meta:{permission:'evaluation:manage',title:'评分任务详情'}},
    {path:'evaluation/my-tasks',component:()=>import('@/views/evaluation/MyEvaluationTasksView.vue'),meta:{permission:'evaluation:submit',title:'我的评分任务'}},
    {path:'evaluation/monthly',component:()=>import('@/views/evaluation/EvaluationMonthlyView.vue'),meta:{permission:'evaluation:view',title:'月度评价工作台'}},
    {path:'evaluation/defenses',component:()=>import('@/views/evaluation/DefenseEvaluationView.vue'),meta:{permission:'evaluation:manage',title:'答辩评价'}},
    {path:'evaluation/revisions',component:()=>import('@/views/evaluation/EvaluationRevisionsView.vue'),meta:{permission:'evaluation:manage',title:'关联修订审核'}},
    {path:'evaluation/templates',component:()=>import('@/views/evaluation/EvaluationTemplatesView.vue'),meta:{permission:'evaluation:manage',title:'评价模板与月度方案'}},
    {path:'evaluation/results',component:()=>import('@/views/evaluation/EvaluationResultsView.vue'),meta:{permission:'evaluation:view',title:'评价结果中心'}},
    {path:'evaluation/results/history-imports',component:()=>import('@/views/HistoryImportEvaluationView.vue'),meta:{permission:'history:import',title:'历史评价导入'}},
    {path:'history-imports',redirect:'/exams/results/history-imports'},
    {path:'exams/results/history-imports',component:()=>import('@/views/HistoryImportExamView.vue'),meta:{permission:'history:import',title:'历史成绩导入'}},
    {path:'exams',redirect:'/exams/my'},
    {path:'exams/my',component:()=>import('@/views/exams/MyExamsView.vue'),meta:{title:'我的考试'}},
    {path:'exams/daily',component:()=>import('@/views/exams/DailyPracticeView.vue'),meta:{title:'每日练习'}},
    {path:'exams/questions',component:()=>import('@/views/exams/ExamQuestionBankView.vue'),meta:{permission:'exam:manage',title:'题库管理'}},
    {path:'exams/papers',component:()=>import('@/views/exams/ExamPapersView.vue'),meta:{permission:'exam:manage',title:'试卷管理'}},
    {path:'exams/plans',component:()=>import('@/views/exams/ExamPlansView.vue'),meta:{permission:'exam:manage',title:'考试计划'}},
    {path:'exams/daily-plans',component:()=>import('@/views/exams/DailyPracticePlansView.vue'),meta:{permission:'exam:manage',title:'每日练习计划'}},
    {path:'exams/results',component:()=>import('@/views/exams/ExamResultsView.vue'),meta:{title:'成绩管理'}},
    {path:'files',component:()=>import('@/views/files/FileCenterView.vue'),meta:{permission:'file:view',title:'文件中心'}},
    {path:'files/manage',component:()=>import('@/views/files/FileManagementView.vue'),meta:{permission:'file:manage',title:'文件管理'}},
    {path:'files/approvals',component:()=>import('@/views/files/FileDownloadApprovalsView.vue'),meta:{permission:'file:approve',title:'下载审批'}},
    {path:'files/my-requests',component:()=>import('@/views/files/MyDownloadRequestsView.vue'),meta:{permission:'file:view',title:'我的下载申请'}},
    {path:'files/download/:token',component:()=>import('@/views/files/DownloadLinkView.vue'),meta:{title:'文件下载'}},
    {path:'station-change-review',component:()=>import('@/views/StationChangeReviewView.vue'),meta:{permission:'master:manage',title:'调站审批'}},
    {path:'dictionaries',component:()=>import('@/views/DictionaryManagementView.vue'),meta:{permission:'master:manage',title:'字典值管理'}},
    {path:'users',component:()=>import('@/views/UsersView.vue'),meta:{permission:'user:employee:manage',title:'账号管理'}},
    {path:'profile',component:()=>import('@/views/ProfileView.vue'),meta:{title:'账号设置'}},
    {path:'my-portrait',component:()=>import('@/views/MyPortraitView.vue'),meta:{title:'我的培养画像'}},
    {path:':pathMatch(.*)*',component:()=>import('@/views/NotFoundView.vue'),meta:{title:'页面不存在'}}
  ]}
];

const router=createRouter({history:createWebHistory(),routes});
/**
 * 按当前生效身份判断某条路由是否可访问；可访问返回 null，否则返回应跳转的目标。
 * 路由守卫与“切换身份后重新校验当前页面”共用这一份规则，避免两处判断漂移。
 * meta.allowedRoles 用于没有对应权限、但属于自助场景的角色（如 EMPLOYEE 访问请假页）。
 */
export function resolveAccessRedirect(to:{path:string;fullPath?:string;meta:RouteMeta},a=useAuthStore()):RouteLocationRaw|null{
  if(to.path!='/login'&&!a.user)return {path:'/login',query:{redirect:to.fullPath||to.path}};
  if(to.path==='/login'&&a.user)return '/dashboard';
  if(a.user?.mustChangePassword&&to.path!='/profile')return '/profile';
  const role=a.user?.role;
  const filesAllowed=to.path==='/files'||to.path.startsWith('/files/');
  if(['AREA_MANAGER','TRAINING_DIRECTOR'].includes(role||'')&&!filesAllowed&&!['/dashboard','/employee-directory','/location-reports','/leave-requests','/profile'].includes(to.path))return '/dashboard';
  if(role==='EMPLOYEE'&&to.path==='/employee-directory')return '/profile';
  if(role!=='EMPLOYEE'&&to.path==='/my-portrait')return '/dashboard';
  if(role==='EMPLOYEE'&&to.path.startsWith('/evaluation/')&&to.path!=='/evaluation/results')return '/evaluation/results';
  if(role==='EMPLOYEE'&&['/courses/manage','/courses/sessions','/courses/materials'].includes(to.path))return '/courses/learning';
  if(role!=='EMPLOYEE'&&['/courses/my','/courses/learning'].includes(to.path))return a.can('course:manage')?'/courses/manage':'/courses/attendance';
  if(role==='EMPLOYEE'&&to.path==='/exams/results')return {path:'/exams/my',query:{section:'results'}};
  if(role!=='EMPLOYEE'&&to.path==='/exams/my')return a.can('exam:manage')?'/exams/plans':'/exams/results';
  const permission=to.meta.permission as string|undefined;
  const allowedRoles=(to.meta.allowedRoles as string[]|undefined)||[];
  if(permission&&!a.can(permission)&&!allowedRoles.includes(role||''))return '/dashboard';
  return null;
}
router.beforeEach(to=>resolveAccessRedirect(to)??undefined);
router.afterEach(to=>{
  const role=useAuthStore().user?.role;
  document.title=pageTitle(to.path,role,typeof to.meta.title==='string'?to.meta.title:undefined);
});
export default router;
