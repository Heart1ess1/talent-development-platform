import {createRouter,createWebHistory,type RouteLocation,type RouteRecordRaw} from 'vue-router';
import {useAuthStore} from '@/stores/auth';
import {pageTitle} from '@/utils/pageTitle';
import {evaluationLegacyTarget} from '@/evaluation/navigation';
import {resolveAccessRedirect} from './routerAccess';

export {resolveAccessRedirect};

/** 旧评价地址统一走 navigation.ts 的映射表，路由表只留一行转发。 */
function legacyEvaluationRoute(path:string){
  return (to:RouteLocation)=>evaluationLegacyTarget(path,to.query)??{path:'/evaluation/run'};
}

const routes:RouteRecordRaw[]=[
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
    // 评价 · 配置：模板与方案、加减分类别与规则
    {path:'evaluation/config/templates',component:()=>import('@/views/evaluation/EvaluationTemplatesView.vue'),meta:{permission:'evaluation:view',title:'评价模板与方案'}},
    {path:'evaluation/config/adjustment-categories',component:()=>import('@/views/evaluation/AdjustmentCategoriesView.vue'),meta:{permission:'evaluation:manage',title:'加减分类别与规则'}},
    {path:'evaluation/config/qualitative-tags',component:()=>import('@/views/evaluation/QualitativeTagSettingsView.vue'),meta:{permission:'evaluation:manage',title:'定性评价标签'}},
    {path:'evaluation/config/performance-ratios',component:()=>import('@/views/evaluation/PerformanceRatioConfigView.vue'),meta:{permission:'evaluation:manage',title:'绩效等级比例'}},
    // 评价 · 执行：本期任务、评价打分、加减分任务、评分人例外、答辩
    {path:'evaluation/run',component:()=>import('@/views/evaluation/EvaluationWorkbenchView.vue'),meta:{permission:'evaluation:view',title:'本期任务'}},
    {path:'evaluation/run/scoring',component:()=>import('@/views/evaluation/EvaluationCenterView.vue'),meta:{permission:'evaluation:view',title:'评价打分'}},
    {path:'evaluation/run/adjustments',component:()=>import('@/views/evaluation/AdjustmentTasksView.vue'),meta:{permission:'evaluation:manage',title:'加减分任务'}},
    {path:'evaluation/run/assignments',component:()=>import('@/views/evaluation/EvaluationAssignmentsView.vue'),meta:{permission:'evaluation:manage',title:'评分人例外'}},
    {path:'evaluation/run/assignments/:id',component:()=>import('@/views/evaluation/EvaluationAssignmentDetailView.vue'),meta:{permission:'evaluation:manage',title:'评分任务详情'}},
    {path:'evaluation/run/defenses',component:()=>import('@/views/evaluation/DefenseCenterView.vue'),meta:{permission:'evaluation:manage',title:'答辩'}},
    // 评价 · 结果：结果中心、加减分明细、修订与重开
    {path:'evaluation/results',component:()=>import('@/views/evaluation/EvaluationResultsView.vue'),meta:{permission:'evaluation:view',title:'结果中心'}},
    {path:'evaluation/results/adjustments',component:()=>import('@/views/evaluation/AdjustmentResultsView.vue'),meta:{permission:'evaluation:view',title:'加减分明细'}},
    {path:'evaluation/results/revisions',component:()=>import('@/views/evaluation/EvaluationRevisionsView.vue'),meta:{permission:'evaluation:manage',title:'修订与重开'}},
    // 评价 · 我的：个人待办与申报
    {path:'evaluation/my-tasks',component:()=>import('@/views/evaluation/MyEvaluationTasksView.vue'),meta:{permission:'evaluation:submit',title:'我的评分任务'}},
    {path:'evaluation/my-adjustments',component:()=>import('@/views/evaluation/MyAdjustmentView.vue'),meta:{permission:'evaluation:view',title:'我的加分申报'}},
    // 旧地址全部保留重定向，避免书签、外链与消息里的链接失效
    {path:'evaluation',redirect:(to:RouteLocation)=>({path:'/evaluation/run/scoring',query:to.query})},
    {path:'evaluation/workbench',redirect:legacyEvaluationRoute('/evaluation/workbench')},
    {path:'evaluation/templates',redirect:legacyEvaluationRoute('/evaluation/templates')},
    {path:'evaluation/adjustments',redirect:legacyEvaluationRoute('/evaluation/adjustments')},
    {path:'evaluation/assignments',redirect:legacyEvaluationRoute('/evaluation/assignments')},
    {path:'evaluation/assignments/:id',redirect:(to:RouteLocation)=>({path:`/evaluation/run/assignments/${String(to.params.id)}`,query:to.query})},
    {path:'evaluation/defenses',redirect:legacyEvaluationRoute('/evaluation/defenses')},
    {path:'evaluation/revisions',redirect:legacyEvaluationRoute('/evaluation/revisions')},
    {path:'evaluation/monthly',redirect:legacyEvaluationRoute('/evaluation/monthly')},
    {path:'evaluation/quarter',redirect:legacyEvaluationRoute('/evaluation/quarter')},
    {path:'evaluation/defenses/quarter',redirect:legacyEvaluationRoute('/evaluation/defenses/quarter')},
    {path:'evaluation/results/history-imports',redirect:legacyEvaluationRoute('/evaluation/results/history-imports')},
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
router.beforeEach(to=>resolveAccessRedirect(to)??undefined);
router.afterEach(to=>{
  const role=useAuthStore().user?.role;
  document.title=pageTitle(to.path,role,typeof to.meta.title==='string'?to.meta.title:undefined);
});
export default router;
