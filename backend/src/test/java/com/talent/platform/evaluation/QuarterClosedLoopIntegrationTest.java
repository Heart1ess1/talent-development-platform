package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.master.QualitativeTagDictionary;
import com.talent.platform.security.PermissionService;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 季度评价闭环验证（真实链路 + 真实迁移，全部走 Controller / Service，不直接写结论表）。
 * <p>造数：2 个板块、3 个班级、8 名员工、2 个站点；季度模板 EXAM20+TASK20+DEFENSE20+QUALITATIVE40，
 * 定性四维子权重 30/30/20/20，推送角色为站长（可打标签）/技能导师（可打标签）/区域经理（不可打标签），
 * 其中站长与技能导师是同一个人，用于验证 reviewer 去重。
 * <p>逐条验证：方案 due_at 驱动截止时刻、月/季互不影响、k=0.6 与 k=1 手算可复现、标签不改分、
 * 缺项拦截与豁免发布、ABC 分级、发布后不重算、导出逐列、画像聚合。
 * <p>需要独立 MySQL 库：设置 QUALITATIVE_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUALITATIVE_TEST_DB_URL",matches=".+")
class QuarterClosedLoopIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUALITATIVE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController evaluations;
  @Autowired EvaluationAssignmentService assignments;
  @Autowired QualitativeEvaluationService qualitative;
  @Autowired QuarterlyPerformanceService quarterPerformance;
  @Autowired PermissionService permissions;

  String tag;
  /** 造数时导入的历史考试 id：方案要显式勾选它，考试维度才会算分。 */
  long seededExam;
  /** 造数时创建的挑战任务 id：方案要显式勾选它，任务成果维度才会算分。 */
  long seededTask;
  long admin,stationManager1,areaManager1,stationManager2,areaManager2;
  long batch,unitVehicle,unitRail,station1,station2,class1,class2,class3;
  final List<Long> employees=new ArrayList<>();
  final List<Long> positiveTags=new ArrayList<>(),negativeTags=new ArrayList<>();
  final YearMonth month=YearMonth.of(2027,11);
  final String quarterKey="2027-Q4";

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  long user(String suffix,String role){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+suffix,tag+suffix,role);
    long id=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);
    return id;
  }

  void extraRole(long userId,String role){db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,false,?)",userId,role,userId);}

  long unit(String suffix){db.update("insert into business_unit(name,enabled) values(?,true)",tag+suffix);return last();}

  long dictionaryItem(String typeCode,String label,int sortOrder){
    db.update("insert into dictionary_item(type_code,item_value,label,sort_order,enabled) values(?,?,?,?,true)",typeCode,label,label,sortOrder);
    return last();
  }

  @BeforeEach void fixture(){
    tag="ql-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("-admin","ADMIN");
    stationManager1=user("-sm1","STATION_MANAGER");
    stationManager2=user("-sm2","STATION_MANAGER");
    areaManager1=user("-am1","AREA_MANAGER");
    areaManager2=user("-am2","AREA_MANAGER");
    login(admin);
    // 站长同时兼任技能导师：同一名员工会同时命中 STATION_MANAGER 与 SKILL_MENTOR 两个推送角色。
    extraRole(stationManager1,"MENTOR");
    extraRole(stationManager2,"MENTOR");
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    unitVehicle=unit("-机动车");unitRail=unit("-城轨");
    db.update("insert into service_station(name) values(?)",tag+"-一站");station1=last();
    db.update("insert into service_station(name) values(?)",tag+"-二站");station2=last();
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?)",stationManager1,station1);
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?)",stationManager2,station2);
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?)",areaManager1,station1);
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?)",areaManager2,station2);
    class1=dictionaryItem("CLASS",tag+"-一班",1);
    class2=dictionaryItem("CLASS",tag+"-二班",2);
    class3=dictionaryItem("CLASS",tag+"-三班",3);
    // 机动车板块 4 人（一站），城轨板块 4 人（二站）；三班交叉分布。
    long[] units={unitVehicle,unitVehicle,unitVehicle,unitVehicle,unitRail,unitRail,unitRail,unitRail};
    long[] stations={station1,station1,station1,station1,station2,station2,station2,station2};
    long[] classes={class1,class1,class2,class2,class2,class3,class3,class3};
    long[] mentors={stationManager1,stationManager1,stationManager1,stationManager1,stationManager2,stationManager2,stationManager2,stationManager2};
    for(int index=0;index<8;index++){
      String no=tag+"-%02d".formatted(index+1);
      db.update("insert into employee(employee_no,name,batch_id,business_unit_id,station_id,class_id,status,skill_mentor_user_id) values(?,?,?,?,?,?,'ACTIVE',?)",no,no,batch,units[index],stations[index],classes[index],mentors[index]);
      employees.add(last());
    }
    for(int index=1;index<=6;index++){
      positiveTags.add(dictionaryItem(QualitativeTagDictionary.POSITIVE_TYPE,tag+"-正向"+index,index*10));
      negativeTags.add(dictionaryItem(QualitativeTagDictionary.NEGATIVE_TYPE,tag+"-反向"+index,index*10));
    }
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  // ---------------------------------------------------------------- 模板与方案

  private List<EvaluationController.QualitativeDimensionRequest> dimensions(){
    return List.of(new EvaluationController.QualitativeDimensionRequest("PROFESSIONAL","专业技术",new BigDecimal("30")),
      new EvaluationController.QualitativeDimensionRequest("SITE_SERVICE","现场服务",new BigDecimal("30")),
      new EvaluationController.QualitativeDimensionRequest("INNOVATION","改善创新",new BigDecimal("20")),
      new EvaluationController.QualitativeDimensionRequest("HSE","健康与安全管理",new BigDecimal("20")));
  }

  private List<EvaluationController.QualitativeRoleRequest> roles(){
    return List.of(new EvaluationController.QualitativeRoleRequest("STATION_MANAGER",true),
      new EvaluationController.QualitativeRoleRequest("SKILL_MENTOR",true),
      new EvaluationController.QualitativeRoleRequest("AREA_MANAGER",false));
  }

  /** extra=true 时启用考试/任务/答辩各 20%，定性取 qualitativeWeight。 */
  private EvaluationController.TemplateRequest request(String name,String periodType,boolean extra,String qualitativeWeight,String k,List<EvaluationController.QualitativeRoleRequest> pushRoles){
    BigDecimal hundred=new BigDecimal("100"),zero=BigDecimal.ZERO;
    return new EvaluationController.TemplateRequest(name,null,
      extra,extra?new BigDecimal("20"):zero,hundred,
      extra,extra?new BigDecimal("20"):zero,hundred,
      false,zero,hundred,"AUTO_BY_DAYS",
      extra,extra?new BigDecimal("20"):zero,hundred,
      null,null,null,new BigDecimal("0"),new BigDecimal("0"),
      periodType,new BigDecimal("0"),new BigDecimal("0"),
      false,zero,hundred,false,zero,hundred,false,zero,hundred,false,zero,hundred,
      true,new BigDecimal(qualitativeWeight),hundred,new BigDecimal(k),dimensions(),pushRoles);
  }

  /** 季度四维方案（考试/任务/答辩/定性），生成方案时一次性写入本场考试/任务、四维子权重、推送角色、k 与整场截止时刻。 */
  private long applyQuarterScheme(String suffix,String k,LocalDateTime dueAt){
    long template=evaluations.createTemplate(request(tag+suffix,"QUARTER",true,"40",k,roles())).data();
    long scheme=evaluations.applyTemplate(schemeRequest(template,YearMonth.of(2027,10),quarterKey,true,false,dueAt,k,roles())).data();
    evaluations.publishScheme(scheme);
    return scheme;
  }

  /** 本场配置：模板只带维度权重，考试/任务/四维子权重/推送角色/k 都在生成方案时提交。 */
  private EvaluationController.ApplyTemplateRequest schemeRequest(long template,YearMonth effectiveMonth,String quarter,boolean extra,boolean publish,LocalDateTime dueAt,String k,List<EvaluationController.QualitativeRoleRequest> pushRoles){
    boolean withSources=extra&&seededExam!=0&&seededTask!=0;
    return new EvaluationController.ApplyTemplateRequest(template,batch,effectiveMonth,quarter,publish,dueAt,null,null,
      withSources?List.of(new EvaluationController.SourceWeightRequest(seededExam,"LEGACY:"+seededExam,new BigDecimal("100"))):null,
      withSources?List.of(new EvaluationController.SourceWeightRequest(seededTask,null,new BigDecimal("100"))):null,
      null,null,null,null,dimensions(),pushRoles,new BigDecimal(k));
  }

  /** 造数晚于方案的场景：把考试/任务补勾进已生成的方案（对应「按勾选而非月份」的取数口径）。 */
  private void selectBatchSources(long schemeId){
    if(seededExam!=0)db.update("insert into score_scheme_source_weight(scheme_id,component_type,source_kind,source_id,weight) values(?,'EXAM','LEGACY',?,100)",schemeId,seededExam);
    if(seededTask!=0)db.update("insert into score_scheme_source_weight(scheme_id,component_type,source_kind,source_id,weight) values(?,'TASK','TASK',?,100)",schemeId,seededTask);
  }

  /** 只有定性评价的季度方案（权重 100），综合分等于平衡后的定性得分，便于逐位核对。 */
  private long applyQualitativeOnlyQuarterScheme(String suffix,String k,LocalDateTime dueAt){
    long template=evaluations.createTemplate(request(tag+suffix,"QUARTER",false,"100",k,roles())).data();
    return evaluations.applyTemplate(schemeRequest(template,YearMonth.of(2027,10),quarterKey,false,true,dueAt,k,roles())).data();
  }

  private long applyQualitativeOnlyMonthScheme(String suffix,String k,YearMonth effective,LocalDateTime dueAt){
    long template=evaluations.createTemplate(request(tag+suffix,"MONTH",false,"100",k,
      List.of(new EvaluationController.QualitativeRoleRequest("STATION_MANAGER",true)))).data();
    return evaluations.applyTemplate(schemeRequest(template,effective,null,false,true,dueAt,k,
      List.of(new EvaluationController.QualitativeRoleRequest("STATION_MANAGER",true)))).data();
  }

  // ---------------------------------------------------------------- 外部来源数据（考试/任务/答辩）

  private void seedExternalSources(){
    String hash=(tag+UUID.randomUUID()).replace("-","")+(tag+UUID.randomUUID()).replace("-","");
    db.update("insert into history_import_batch(import_type,status,original_filename,file_sha256,row_count,valid_count,created_by) values('EXAM','PUBLISHED',?,?,8,8,?)",tag+"-考试.xlsx",hash.substring(0,64),admin);
    long importBatch=last();
    db.update("insert into legacy_exam(batch_id,external_exam_key,name,exam_date,score_month,max_score) values(?,?,?,?,?,100)",importBatch,tag+"-E1",tag+"-季度考试","2027-11-10","2027-11-01");
    long exam=last();seededExam=exam;
    db.update("insert into challenge_task(title,description,deadline,created_by) values(?,?,?,?)",tag+"-季度任务","闭环验证用任务","2027-11-15 23:59:59",admin);
    long challenge=last();seededTask=challenge;
    db.update("insert into defense_session(talent_batch_id,stage_no,period_key,version,created_by) values(?,1,?,1,?)",batch,quarterKey,admin);
    long session=last();
    for(int index=0;index<employees.size();index++){
      long employee=employees.get(index);
      String no=tag+"-%02d".formatted(index+1);
      db.update("insert into legacy_exam_result(exam_id,batch_id,employee_id,employee_no_snapshot,employee_name_snapshot,result_status,score) values(?,?,?,?,?,'VALID',80)",exam,importBatch,employee,no,no);
      db.update("insert into task_assignment(task_id,employee_id,status,assigned_by) values(?,?,'SUBMITTED',?)",challenge,employee,admin);
      long assignment=last();
      db.update("insert into task_submission(assignment_id,submission_version,status,score) values(?,1,'APPROVED',90)",assignment);
      db.update("insert into defense_result(employee_id,employee_no,employee_name,period_month,score,full_score,status,session_id,version,created_by,published_at) values(?,?,?,?,?,100,'PUBLISHED',?,1,?,now())",employee,no,no,YearMonth.of(2027,12).atDay(1),90,session,admin);
    }
  }

  // ---------------------------------------------------------------- 定性打分

  private long quarterTask(long employeeId){
    return db.queryForObject("select id from evaluation_quarter_rating_task where employee_id=? and period_key=? and component_type='QUALITATIVE'",Long.class,employeeId,quarterKey);
  }

  private long monthTask(long employeeId,YearMonth period){
    return db.queryForObject("select id from evaluation_rating_task where employee_id=? and period_month=? and component_type='QUALITATIVE'",Long.class,employeeId,period.atDay(1));
  }

  /** 30/30/20/20 的子权重下 +5/-5 相互抵消，总分正好等于 target：既走了加权，又能手算核对。 */
  private List<QualitativeEvaluationService.DimensionScoreInput> scores(String target){
    BigDecimal value=new BigDecimal(target);
    boolean balanced=value.compareTo(new BigDecimal("5"))>=0&&value.compareTo(new BigDecimal("95"))<=0;
    BigDecimal up=value.add(new BigDecimal("5")),down=value.subtract(new BigDecimal("5"));
    List<String> codes=QualitativeEvaluationService.DIMENSION_ORDER;
    return List.of(
      new QualitativeEvaluationService.DimensionScoreInput(codes.get(0),balanced?up:value),
      new QualitativeEvaluationService.DimensionScoreInput(codes.get(1),balanced?down:value),
      new QualitativeEvaluationService.DimensionScoreInput(codes.get(2),value),
      new QualitativeEvaluationService.DimensionScoreInput(codes.get(3),value));
  }

  private long tagReviewerOf(long employeeId){return employees.indexOf(employeeId)<4?stationManager1:stationManager2;}
  private long otherReviewerOf(long employeeId){return employees.indexOf(employeeId)<4?areaManager1:areaManager2;}

  private void submitQuarterReview(long employeeId,long reviewerId,String target){
    login(reviewerId);
    qualitative.submit("QUARTER",quarterTask(employeeId),scores(target),"闭环验证-季度");
  }

  /**
   * 季度定性造数：每名员工两名评分人各打一次（站长兼技能导师只打一次、区域经理再打一次）。
   * 机动车板块 raw 90/80/70/60（均值 75），城轨板块 raw 100/90/80/70（均值 85）。
   */
  private void seedQuarterReviews(boolean includeLastEmployee){
    String[] raws={"90","80","70","60","100","90","80","70"};
    for(int index=0;index<8;index++){
      if(!includeLastEmployee&&index==7)continue;
      long employee=employees.get(index);
      submitQuarterReview(employee,tagReviewerOf(employee),raws[index]);
      submitQuarterReview(employee,otherReviewerOf(employee),raws[index]);
    }
  }

  private void refreshQuarterDrafts(){
    login(admin);
    for(long employee:employees)evaluation.refreshQuarterIfPresent(employee,quarterKey);
  }

  private long draftSummary(long employeeId){
    return db.queryForObject("select id from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='DRAFT' order by version desc limit 1",Long.class,employeeId,quarterKey);
  }

  @SuppressWarnings("unchecked")
  private Map<String,Object> component(Map<String,Object> detail,String code){
    return ((List<Map<String,Object>>)detail.get("components")).stream().filter(x->code.equals(String.valueOf(x.get("code")))).findFirst().orElseThrow();
  }

  private String employeeNo(long employeeId){return db.queryForObject("select employee_no from employee where id=?",String.class,employeeId);}

  private BigDecimal decimal(Object value){return value==null?null:new BigDecimal(String.valueOf(value));}

  /** 读取任务/方案的截止时刻并统一成 `yyyy-MM-dd HH:mm:ss`，便于逐秒断言。 */
  private String dueText(String sql,Object...args){
    Object value=db.queryForObject(sql,Object.class,args);
    if(value==null)return "null";
    java.time.format.DateTimeFormatter formatter=java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    if(value instanceof LocalDateTime time)return time.format(formatter);
    if(value instanceof java.sql.Timestamp stamp)return stamp.toLocalDateTime().format(formatter);
    String text=String.valueOf(value).replace('T',' ');
    return text.length()==16?text+":00":text;
  }

  private void evidence(String format,Object...args){System.out.println("[闭环] "+String.format(format,args));}

  // ---------------------------------------------------------------- 1. 截止时间

  @Test void deadlineFollowsSchemeDueAtAndNeverRetroactive(){
    long employee=employees.get(0);
    String monthDueSql="select due_at from evaluation_rating_task where employee_id=? and period_month=? and component_type='QUALITATIVE'";
    String quarterDueSql="select due_at from evaluation_quarter_rating_task where employee_id=? and period_key=? and component_type='QUALITATIVE'";

    // 未设 due_at：按本月最后一天 23:59:59 兜底（2027-11 只有 30 天）。
    applyQualitativeOnlyMonthScheme("-m-nodue","1.00",month,null);
    String noDue=dueText(monthDueSql,employee,month.atDay(1));
    assertThat(noDue).startsWith("2027-11-30 23:59:59");
    evidence("月度未设 due_at → %s（本周期最后一天兜底）",noDue);

    // due_at 是具体年月日时分：2027-12-10 18:30:00，任务截止时刻逐秒相等。
    LocalDateTime decemberDue=LocalDateTime.of(2027,12,10,18,30,0);
    long december=applyQualitativeOnlyMonthScheme("-m10","1.00",YearMonth.of(2027,12),decemberDue);
    assertThat(dueText("select due_at from score_scheme where id=?",december)).startsWith("2027-12-10 18:30:00");
    String decemberTask=dueText(monthDueSql,employee,YearMonth.of(2027,12).atDay(1));
    assertThat(decemberTask).isEqualTo("2027-12-10 18:30:00");
    evidence("月度 due_at=2027-12-10 18:30:00 → 任务截止 %s（逐秒相等）",decemberTask);

    // 草稿改截止时刻：只影响之后新生成的任务，已生成任务不追溯。
    long draft=evaluations.createDraftFromPublished(december).data();
    assertThat(dueText("select due_at from score_scheme where id=?",draft)).startsWith("2027-12-10 18:30:00");
    LocalDateTime extended=LocalDateTime.of(2027,12,25,12,0,0);
    evaluations.updateSchemeDeadline(draft,new EvaluationController.SchemeDeadlineRequest(extended));
    assertThat(dueText("select due_at from score_scheme where id=?",draft)).startsWith("2027-12-25 12:00:00");
    assertThat(dueText(monthDueSql,employee,YearMonth.of(2027,12).atDay(1))).isEqualTo("2027-12-10 18:30:00");
    evidence("草稿改 due_at=2027-12-25 12:00:00 后，已生成的 2027-12 任务仍为 2027-12-10 18:30:00（不追溯）");

    // 已发布方案不允许按方案改截止时间；早于本周期开始一律拒绝。
    assertThatThrownBy(()->evaluations.updateSchemeDeadline(december,new EvaluationController.SchemeDeadlineRequest(extended)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("只能修改草稿方案");
    assertThatThrownBy(()->evaluations.updateSchemeDeadline(draft,new EvaluationController.SchemeDeadlineRequest(LocalDateTime.of(2027,11,30,23,59,59))))
      .isInstanceOf(BusinessException.class).hasMessageContaining("截止时间不能早于本周期开始");

    // 发布新版本（自动补生成当期任务，命中 insert ignore）：当月不追溯。
    evaluations.publishScheme(draft);
    assertThat(dueText(monthDueSql,employee,YearMonth.of(2027,12).atDay(1))).isEqualTo("2027-12-10 18:30:00");
    evidence("新版本发布后：2027-12 任务仍为 2027-12-10 18:30:00（不追溯）");

    // 清空 due_at 后，新生成周期的任务回落到该周期最后一天 23:59:59。
    long february=applyQualitativeOnlyMonthScheme("-m2","1.00",YearMonth.of(2028,2),LocalDateTime.of(2028,2,8,18,0,0));
    assertThat(dueText(monthDueSql,employee,YearMonth.of(2028,2).atDay(1))).isEqualTo("2028-02-08 18:00:00");
    long cleared=evaluations.createDraftFromPublished(february).data();
    evaluations.updateSchemeDeadline(cleared,new EvaluationController.SchemeDeadlineRequest(null));
    assertThat(dueText("select due_at from score_scheme where id=?",cleared)).isEqualTo("null");
    evaluations.publishScheme(cleared);
    assignments.generateMonth(YearMonth.of(2028,3),null,admin);
    String march=dueText(monthDueSql,employee,YearMonth.of(2028,3).atDay(1));
    assertThat(march).startsWith("2028-03-31 23:59:59");
    evidence("清空 due_at 后新生成的 2028-03 任务 → %s（本周期最后一天兜底）",march);

    // 显式传参优先于方案 due_at。
    assignments.generateMonth(YearMonth.of(2028,4),LocalDateTime.of(2028,4,8,18,0,0),admin);
    String explicit=dueText(monthDueSql,employee,YearMonth.of(2028,4).atDay(1));
    assertThat(explicit).startsWith("2028-04-08 18:00:00");
    evidence("显式传参截止时间优先 → %s",explicit);

    // 季度 due_at=2027-12-20 18:00：季末月具体时刻，与同月的月度截止时刻互不影响。
    applyQuarterScheme("-q20","0.60",LocalDateTime.of(2027,12,20,18,0,0));
    String quarterTask=dueText(quarterDueSql,employee,quarterKey);
    assertThat(quarterTask).isEqualTo("2027-12-20 18:00:00");
    String sameMonth=dueText(monthDueSql,employee,YearMonth.of(2027,12).atDay(1));
    assertThat(sameMonth).startsWith("2027-12-10 18:30:00");
    evidence("同一员工 2027-12：月度任务 %s / 季度任务 %s（互不影响）",sameMonth,quarterTask);

    // 季度未设 due_at：按季末月最后一天 23:59:59 兜底（2028-03-31）。
    long template=evaluations.createTemplate(request(tag+"-q1","QUARTER",true,"40","0.60",roles())).data();
    evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(template,batch,YearMonth.of(2028,1),"2028-Q1",true,null,null));
    String fallback=dueText(quarterDueSql,employee,"2028-Q1");
    assertThat(fallback).startsWith("2028-03-31 23:59:59");
    evidence("季度未设 due_at → %s（季末月最后一天兜底）",fallback);
  }

  // ---------------------------------------------------------------- 2. 季度闭环 + ABC + 导出 + 画像

  @Test void quarterClosedLoopPublishesWithAbcGradesAndNeverRecomputes()throws Exception{
    seedExternalSources();
    applyQuarterScheme("-q","0.60",LocalDateTime.of(2027,12,20,18,0,0));
    seedQuarterReviews(true);

    // reviewer 去重：站长兼技能导师只留一条 reviewer（每人 2 名：站长/技能导师 + 区域经理）。
    for(long employee:employees){
      var reviewers=db.queryForList("select reviewer_user_id from evaluation_quarter_rating_reviewer where task_id=? and status='ACTIVE' order by reviewer_user_id",Long.class,quarterTask(employee));
      assertThat(reviewers).hasSize(2).containsOnlyOnce(tagReviewerOf(employee));
    }
    evidence("8 名员工定性任务各 2 名评分人，站长兼技能导师只出现 1 次（reviewer 去重）");

    // 手算核对：机动车板块 c=75、城轨板块 c=85，k=0.6 → final=c+0.6×(raw−c)，综合分=80×20%+90×20%+90×20%+final×40%。
    String[][] expected={
      {"90","75","84.00","85.60"},{"80","75","78.00","83.20"},{"70","75","72.00","80.80"},{"60","75","66.00","78.40"},
      {"100","85","94.00","89.60"},{"90","85","88.00","87.20"},{"80","85","82.00","84.80"},{"70","85","76.00","82.40"}};
    for(int index=0;index<employees.size();index++){
      long employee=employees.get(index);
      Map<String,Object> detail=evaluation.quarterDetail(employee,quarterKey);
      Map<String,Object> item=component(detail,"QUALITATIVE");
      assertThat((BigDecimal)item.get("rawScore")).isEqualByComparingTo(expected[index][0]);
      assertThat((BigDecimal)item.get("classAverage")).isEqualByComparingTo(expected[index][1]);
      assertThat((BigDecimal)item.get("balancedScore")).isEqualByComparingTo(expected[index][2]);
      assertThat((BigDecimal)detail.get("finalScore")).isEqualByComparingTo(expected[index][3]);
      // 定性评价不影响其它维度：考试 80 / 任务 90 / 答辩 90 恒定（季度明细用 sourceScore 表达来源分）。
      assertThat((BigDecimal)component(detail,"EXAM").get("sourceScore")).isEqualByComparingTo("80");
      assertThat((BigDecimal)component(detail,"TASK").get("sourceScore")).isEqualByComparingTo("90");
      assertThat((BigDecimal)component(detail,"DEFENSE").get("sourceScore")).isEqualByComparingTo("90");
      // sourceScore 是推荐字段，effectiveScore 保留同值，避免不同周期读到不同键。
      assertThat((BigDecimal)item.get("effectiveScore")).isEqualByComparingTo((BigDecimal)item.get("sourceScore"));
      assertThat((BigDecimal)component(detail,"EXAM").get("effectiveScore")).isEqualByComparingTo("80");
      assertThat((List<?>)detail.get("missingItems")).isEmpty();
      evidence("%s raw=%s 板块均值=%s k=0.6 平衡后=%s 综合分=%s（EXAM/TASK/DEFENSE=80/90/90）",
        employeeNo(employee),expected[index][0],expected[index][1],expected[index][2],expected[index][3]);
    }

    // 发布：先建季度绩效方案（25/50/25），再逐份发布季度评价，最后一份发布时自动完成 ABC 分级。
    login(admin);
    Map<String,Object> liveDetail=evaluations.quarterDetail(employees.get(0),quarterKey).data();
    assertThat(liveDetail.get("scoreSource")).isEqualTo("LIVE");
    evidence("草稿期季度明细 scoreSource=%s（实时计算）",liveDetail.get("scoreSource"));
    long group=quarterPerformance.save(batch,quarterKey,new BigDecimal("25"),new BigDecimal("50"),new BigDecimal("25"));
    login(admin);
    evaluations.publishBatch("QUARTER",null,quarterKey,batch,null,null,null,null,null);
    assertThat(db.queryForObject("select status from quarterly_performance_group where id=?",String.class,group)).isEqualTo("PUBLISHED");
    Map<Long,String> wantGrades=new HashMap<>();
    wantGrades.put(employees.get(4),"A");wantGrades.put(employees.get(5),"A");
    wantGrades.put(employees.get(0),"B");wantGrades.put(employees.get(6),"B");wantGrades.put(employees.get(1),"B");wantGrades.put(employees.get(7),"B");
    wantGrades.put(employees.get(2),"C");wantGrades.put(employees.get(3),"C");
    for(var row:db.queryForList("select employee_id,grade,rank_no,final_score from quarterly_performance_member where group_id=? order by rank_no",group)){
      long employee=((Number)row.get("employee_id")).longValue();
      assertThat(String.valueOf(row.get("grade"))).isEqualTo(wantGrades.get(employee));
      evidence("ABC 分级：%s 综合分=%s 名次=%s 等级=%s",employeeNo(employee),row.get("final_score"),row.get("rank_no"),row.get("grade"));
    }
    assertThat(db.queryForObject("select count(*) from quarterly_performance_member where group_id=? and grade is not null",Integer.class,group)).isEqualTo(8);

    // 发布后不重算：直接改定性明细，已发布汇总与等级保持不变；再次提交被“已发布”拦截。
    long employee8=employees.get(7);
    Map<String,Object> published=db.queryForMap("select id,final_score,qualitative_score from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='PUBLISHED'",employee8,quarterKey);
    long task=quarterTask(employee8);
    db.update("update qualitative_review set total_score=100,revision=revision+1 where task_type='QUARTER' and task_id=? and reviewer_user_id=?",task,tagReviewerOf(employee8));
    Map<String,Object> after=db.queryForMap("select id,final_score,qualitative_score from score_summary where id=?",published.get("id"));
    assertThat(decimal(after.get("final_score"))).isEqualByComparingTo(decimal(published.get("final_score")));
    assertThat(decimal(after.get("qualitative_score"))).isEqualByComparingTo(decimal(published.get("qualitative_score")));
    evidence("发布后直接改评分明细为 100：已发布汇总 final_score=%s / qualitative_score=%s 保持不变（不重算）",after.get("final_score"),after.get("qualitative_score"));

    // 已发布周期的明细读快照：即使明细被改，raw / 综合分仍与发布时一致，并明确标注 SNAPSHOT。
    Map<String,Object> snapshotDetail=evaluations.quarterDetail(employee8,quarterKey).data();
    assertThat(snapshotDetail.get("scoreSource")).isEqualTo("SNAPSHOT");
    assertThat(snapshotDetail.get("locked")).isEqualTo(true);
    assertThat(decimal(component(snapshotDetail,"QUALITATIVE").get("rawScore"))).isEqualByComparingTo("70");
    assertThat(decimal(snapshotDetail.get("finalScore"))).isEqualByComparingTo("82.40");
    Map<String,Object> qualitativeView=evaluations.qualitativeDetail(employee8,"QUARTER",null,quarterKey).data();
    assertThat(qualitativeView.get("scoreSource")).isEqualTo("SNAPSHOT");
    assertThat(decimal(qualitativeView.get("rawScore"))).isEqualByComparingTo("70");
    assertThat(decimal(qualitativeView.get("finalScore"))).isEqualByComparingTo("76.00");
    evidence("已发布季度明细：scoreSource=%s raw=%s 综合分=%s（明细改成 100 后仍是发布时的 70/82.40）",
      snapshotDetail.get("scoreSource"),component(snapshotDetail,"QUALITATIVE").get("rawScore"),snapshotDetail.get("finalScore"));
    login(tagReviewerOf(employee8));
    assertThatThrownBy(()->qualitative.submit("QUARTER",task,scores("90"),"发布后再次提交"))
      .isInstanceOf(BusinessException.class).hasMessageContaining("已发布");

    // 导出逐列：九维得分/权重 + 定性 raw / 板块均值 / k / 平衡后得分 + 正反向标签；导出读快照，不读实时明细。
    login(admin);
    Map<String,Map<String,String>> export=exportRows();
    var row1=export.get(tag+"-01");
    assertThat(row1).isNotNull();
    assertThat(new BigDecimal(row1.get("综合分"))).isEqualByComparingTo("85.60");
    assertThat(row1.get("绩效等级")).isEqualTo("B");
    assertThat(new BigDecimal(row1.get("定性原始分(raw)"))).isEqualByComparingTo("90");
    assertThat(new BigDecimal(row1.get("定性板块均值"))).isEqualByComparingTo("75");
    assertThat(new BigDecimal(row1.get("定性调整系数k"))).isEqualByComparingTo("0.60");
    assertThat(new BigDecimal(row1.get("定性平衡后得分"))).isEqualByComparingTo("84");
    assertThat(row1.get("定性评价权重(%)")).isEqualTo("40");
    assertThat(row1.get("定性评价得分")).isEqualTo("84");
    var row8=export.get(tag+"-08");
    assertThat(new BigDecimal(row8.get("定性原始分(raw)"))).isEqualByComparingTo("70");
    evidence("导出 -01：综合分 85.60 / 等级 B / raw 90 / 板块均值 75 / k 0.6 / 平衡后 84；-08 因读快照仍为 raw 70");

    // 画像：按周期倒序返回，标签与来源评分人随周期保留。
    var portrait=qualitative.portrait(employees.get(0),6);
    assertThat(portrait).isNotEmpty();
    var latest=portrait.get(0);
    assertThat(latest.get("period")).isEqualTo("QUARTER");
    assertThat(latest.get("periodKey")).isEqualTo(quarterKey);
    assertThat(decimal(latest.get("rawScore"))).isEqualByComparingTo("90");
    assertThat(decimal(latest.get("finalScore"))).isEqualByComparingTo("84");
    evidence("画像最新周期 %s/%s raw=%s final=%s（与季度定性口径一致）",latest.get("period"),latest.get("periodKey"),latest.get("rawScore"),latest.get("finalScore"));
  }

  /** 读「结果中心-导出」的表头与数据行，按工号索引。 */
  private Map<String,Map<String,String>> exportRows()throws Exception{
    var response=new MockHttpServletResponse();
    evaluations.exportRoster("QUARTER",null,quarterKey,batch,null,null,null,response);
    Map<String,Map<String,String>> rows=new LinkedHashMap<>();
    try(var book=new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))){
      var sheet=book.getSheetAt(0);
      var head=sheet.getRow(0);
      List<String> titles=new ArrayList<>();
      for(int index=0;index<head.getLastCellNum();index++)titles.add(head.getCell(index).getStringCellValue());
      assertThat(titles).contains("综合分","绩效等级","缺项","豁免","核定标注","定性评价得分","定性评价权重(%)","定性原始分(raw)","定性板块均值","定性调整系数k","定性平衡后得分","正向标签","反向标签");
      assertThat(titles).hasSize(12+EvaluationService.EVALUATION_COMPONENTS.size()*2+6);
      var formatter=new DataFormatter();
      for(int rowIndex=1;rowIndex<=sheet.getLastRowNum();rowIndex++){
        var row=sheet.getRow(rowIndex);
        if(row==null)continue;
        Map<String,String> item=new LinkedHashMap<>();
        for(int index=0;index<titles.size();index++)item.put(titles.get(index),formatter.formatCellValue(row.getCell(index)));
        rows.put(item.get("工号"),item);
      }
    }
    return rows;
  }

  // ---------------------------------------------------------------- 3. 画像标签

  @Test void qualitativeTagsChangeNothingAndRespectRoleAndLimits(){
    applyQualitativeOnlyQuarterScheme("-qtag","0.60",LocalDateTime.of(2027,12,20,18,0,0));
    seedQuarterReviews(true);
    refreshQuarterDrafts();
    long employee=employees.get(0),task=quarterTask(employee);
    BigDecimal totalBefore=db.queryForObject("select total_score from qualitative_review where task_type='QUARTER' and task_id=? and reviewer_user_id=?",BigDecimal.class,task,tagReviewerOf(employee));
    int dimensionsBefore=db.queryForObject("select count(*) from qualitative_review_score s join qualitative_review r on r.id=s.review_id where r.task_type='QUARTER' and r.task_id=? and r.reviewer_user_id=?",Integer.class,task,tagReviewerOf(employee));
    Map<String,Object> before=db.queryForMap("select final_score,qualitative_score from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='DRAFT'",employee,quarterKey);

    // 非标签角色：区域经理能打四维分，但不能打标签。
    login(otherReviewerOf(employee));
    assertThatThrownBy(()->qualitative.saveTags("QUARTER",task,List.of(tag("POSITIVE",positiveTags.get(0)))))
      .isInstanceOf(BusinessException.class).hasMessageContaining("不能打画像标签");

    // 单方向超过 5 个被拒。
    login(tagReviewerOf(employee));
    List<QualitativeEvaluationService.TagInput> six=new ArrayList<>();
    for(int index=0;index<6;index++)six.add(tag("POSITIVE",positiveTags.get(index)));
    assertThatThrownBy(()->qualitative.saveTags("QUARTER",task,six))
      .isInstanceOf(BusinessException.class).hasMessageContaining("正向标签最多选择 5 个");
    evidence("非标签角色被拒、正向超过 5 个被拒");

    // 正常打标签：2 正 2 反。
    var saved=qualitative.saveTags("QUARTER",task,List.of(tag("POSITIVE",positiveTags.get(0)),tag("POSITIVE",positiveTags.get(1)),
      tag("NEGATIVE",negativeTags.get(0)),tag("NEGATIVE",negativeTags.get(1))));
    assertThat(saved.get("positive")).isEqualTo(2);
    assertThat(saved.get("negative")).isEqualTo(2);

    // 标签不改分：评分总分、四维明细条数、汇总分数全部不变。
    assertThat(db.queryForObject("select total_score from qualitative_review where task_type='QUARTER' and task_id=? and reviewer_user_id=?",BigDecimal.class,task,tagReviewerOf(employee))).isEqualByComparingTo(totalBefore);
    assertThat(db.queryForObject("select count(*) from qualitative_review_score s join qualitative_review r on r.id=s.review_id where r.task_type='QUARTER' and r.task_id=? and r.reviewer_user_id=?",Integer.class,task,tagReviewerOf(employee))).isEqualTo(dimensionsBefore);
    login(admin);
    evaluation.refreshQuarterIfPresent(employee,quarterKey);
    Map<String,Object> after=db.queryForMap("select final_score,qualitative_score from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='DRAFT'",employee,quarterKey);
    assertThat(decimal(after.get("final_score"))).isEqualByComparingTo(decimal(before.get("final_score")));
    assertThat(decimal(after.get("qualitative_score"))).isEqualByComparingTo(decimal(before.get("qualitative_score")));
    evidence("打标签后：评分总分 %s、四维明细 %d 条、综合分 %s 全部不变",totalBefore,dimensionsBefore,after.get("final_score"));

    // 覆盖写：再打 1 个正向，原来的 2 正 2 反被替换。
    login(tagReviewerOf(employee));
    qualitative.saveTags("QUARTER",task,List.of(tag("POSITIVE",positiveTags.get(2))));
    assertThat(db.queryForObject("select count(*) from qualitative_review_tag rt join qualitative_review r on r.id=rt.review_id where r.task_type='QUARTER' and r.task_id=? and r.reviewer_user_id=?",Integer.class,task,tagReviewerOf(employee))).isEqualTo(1);
    var mine=qualitative.task("QUARTER",task);
    assertThat((List<?>)mine.get("myTags")).hasSize(1);
    evidence("标签为覆盖写：再次提交后仅保留 1 个正向标签");
  }

  private QualitativeEvaluationService.TagInput tag(String kind,long id){return new QualitativeEvaluationService.TagInput(kind,id);}

  // ---------------------------------------------------------------- 4. 缺项与豁免

  @Test void missingQualitativeBlocksQuarterPublicationUntilWaived()throws Exception{
    seedExternalSources();
    applyQuarterScheme("-qmiss","0.60",LocalDateTime.of(2027,12,20,18,0,0));
    seedQuarterReviews(false);
    refreshQuarterDrafts();

    long missing=employees.get(7);
    Map<String,Object> detail=evaluation.quarterDetail(missing,quarterKey);
    assertThat(String.valueOf(detail.get("missingItems"))).isEqualTo("[QUALITATIVE]");
    assertThat(detail.get("finalScore")).isNull();
    Map<String,Object> item=component(detail,"QUALITATIVE");
    assertThat(item.get("rawScore")).isNull();
    assertThat(((Number)item.get("requiredCount")).intValue()).isEqualTo(2);
    assertThat(((Number)item.get("submittedCount")).intValue()).isZero();
    evidence("%s 无人打分：缺项=%s 综合分空、required=2 submitted=0",employeeNo(missing),detail.get("missingItems"));

    // 季度绩效预览拦截缺项人员，提示文案与逐份发布共用同一口径。
    long group=quarterPerformance.save(batch,quarterKey,new BigDecimal("25"),new BigDecimal("50"),new BigDecimal("25"));
    var preview=quarterPerformance.preview(group);
    assertThat(preview.get("canPublish")).isEqualTo(false);
    assertThat((List<?>)preview.get("blockingMessages")).anyMatch(x->String.valueOf(x).contains("存在缺失评分，必须填写豁免原因和人工核定总分"));
    var blockedRow=previewMember(preview,missing);
    assertThat(blockedRow.get("waived")).isEqualTo(false);
    assertThat(blockedRow.get("error")).isEqualTo("存在缺失评分，必须填写豁免原因和人工核定总分");
    evidence("缺项人员拦截季度绩效发布：%s",preview.get("blockingMessages"));

    // 无豁免直接发布被拒。
    login(admin);
    long summary=draftSummary(missing);
    assertThatThrownBy(()->evaluations.publish(summary,new EvaluationController.PublishRequest(null,null)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("必须填写豁免原因和人工核定总分");

    // 管理员通过豁免端点落库原因 + 人工核定总分：预览与发布立刻放行，结果页标注「豁免核定」。
    var waived=evaluations.waive(summary,new EvaluationController.WaiverRequest("定性评价无人提交，管理员核定综合分",new BigDecimal("66"))).data();
    assertThat(waived.get("status")).isEqualTo("DRAFT");
    assertThat(decimal(waived.get("waiver_score"))).isEqualByComparingTo("66");
    var afterWaiver=quarterPerformance.preview(group);
    assertThat(afterWaiver.get("canPublish")).isEqualTo(true);
    var waivedRow=previewMember(afterWaiver,missing);
    assertThat(waivedRow.get("waived")).isEqualTo(true);
    assertThat(waivedRow.get("error")).isNull();
    assertThat(decimal(waivedRow.get("waiver_score"))).isEqualByComparingTo("66");
    assertThat(decimal(waivedRow.get("final_score"))).isEqualByComparingTo("66");
    evidence("豁免后预览放行：waived=%s 核定分=%s 综合分=%s",waivedRow.get("waived"),waivedRow.get("waiver_score"),waivedRow.get("final_score"));

    // 一键发布整组：缺项人员按核定分 66 参与 ABC 分级，其余 7 人按实时分数。
    quarterPerformance.publish(group,String.valueOf(afterWaiver.get("reviewToken")));
    assertThat(db.queryForObject("select status from quarterly_performance_group where id=?",String.class,group)).isEqualTo("PUBLISHED");
    Map<String,Object> published=db.queryForMap("select status,final_score,waiver_reason,waiver_score,missing_items from score_summary where id=?",summary);
    assertThat(published.get("status")).isEqualTo("PUBLISHED");
    assertThat(decimal(published.get("final_score"))).isEqualByComparingTo("66");
    assertThat(decimal(published.get("waiver_score"))).isEqualByComparingTo("66");
    assertThat(String.valueOf(published.get("missing_items"))).isEqualTo("QUALITATIVE");
    String missingGrade=db.queryForObject("select grade from quarterly_performance_member where group_id=? and employee_id=?",String.class,group,missing);
    assertThat(missingGrade).isEqualTo("C");
    evidence("全组发布：缺项人员 final_score=%s 豁免原因=%s 缺项仍记录=%s 等级=%s",published.get("final_score"),published.get("waiver_reason"),published.get("missing_items"),missingGrade);

    // 结果页与导出都要标注「豁免核定」，不能把已核定的缺项显示成阻断项。
    var roster=evaluations.summaryRoster("QUARTER",null,quarterKey,batch,null,null,null).data();
    Map<String,Object> rosterRow=roster.stream().filter(x->((Number)x.get("employeeId")).longValue()==missing).findFirst().orElseThrow();
    assertThat(rosterRow.get("waived")).isEqualTo(true);
    assertThat(decimal(rosterRow.get("waiverScore"))).isEqualByComparingTo("66");
    Map<String,Map<String,String>> export=exportRows();
    assertThat(export.get(employeeNo(missing)).get("豁免")).contains("豁免核定").contains("66");
    evidence("结果页 waived=%s / 导出「豁免」列=%s",rosterRow.get("waived"),export.get(employeeNo(missing)).get("豁免"));
  }

  @SuppressWarnings("unchecked")
  private Map<String,Object> previewMember(Map<String,Object> preview,long employeeId){
    var rows=(List<Map<String,Object>>)((List<Map<String,Object>>)preview.get("groups")).get(0).get("members");
    return rows.stream().filter(x->((Number)x.get("employee_id")).longValue()==employeeId).findFirst().orElseThrow();
  }

  // ---------------------------------------------------------------- 5. 月/季隔离 + k=1

  @Test void monthlyKOneAndQuarterK06StayApart(){
    applyQualitativeOnlyMonthScheme("-mo","1.00",month,null);
    applyQualitativeOnlyQuarterScheme("-qo","0.60",LocalDateTime.of(2027,12,20,18,0,0));

    // 月度：只有站长一名评分人，k=1 → 综合分 = raw，与季度定性完全独立。
    for(int index=0;index<8;index++){
      long employee=employees.get(index);
      login(index<4?stationManager1:stationManager2);
      qualitative.submit("MONTH",monthTask(employee,month),scores(String.valueOf(95-index*10)),"月度定性");
    }
    seedQuarterReviews(true);
    login(admin);
    for(long employee:employees)evaluation.refreshDraftIfPresent(employee,month);
    refreshQuarterDrafts();

    for(int index=0;index<8;index++){
      long employee=employees.get(index);
      Map<String,Object> monthDetail=evaluation.monthlyDetail(employee,month);
      BigDecimal monthRaw=(BigDecimal)component(monthDetail,"QUALITATIVE").get("rawScore");
      BigDecimal monthFinal=(BigDecimal)monthDetail.get("finalScore");
      // 月度分项同样同时输出 sourceScore 与 effectiveScore（未核定时同值）。
      assertThat((BigDecimal)component(monthDetail,"QUALITATIVE").get("effectiveScore")).isEqualByComparingTo((BigDecimal)component(monthDetail,"QUALITATIVE").get("sourceScore"));
      assertThat(monthRaw).isEqualByComparingTo(String.valueOf(95-index*10));
      assertThat(monthFinal).isEqualByComparingTo(monthRaw);
      Map<String,Object> quarterDetail=evaluation.quarterDetail(employee,quarterKey);
      BigDecimal quarterRaw=(BigDecimal)component(quarterDetail,"QUALITATIVE").get("rawScore");
      assertThat(quarterRaw).isNotEqualByComparingTo(monthRaw);
      evidence("%s 月度 raw=%s（k=1 → 综合分 %s） / 季度 raw=%s（k=0.6）互不影响",employeeNo(employee),monthRaw,monthFinal,quarterRaw);
    }

    // 月度任务未设 due_at → 本周期最后一天；季度 due_at=2027-12-20 18:00 → 进展截止到具体时刻。
    String monthDue=String.valueOf(db.queryForObject("select due_at from evaluation_rating_task where employee_id=? and period_month=? and component_type='QUALITATIVE'",Object.class,employees.get(0),month.atDay(1)));
    String quarterDue=String.valueOf(db.queryForObject("select due_at from evaluation_quarter_rating_task where employee_id=? and period_key=? and component_type='QUALITATIVE'",Object.class,employees.get(0),quarterKey));
    assertThat(monthDue).startsWith("2027-11-30");
    assertThat(quarterDue).startsWith("2027-12-20");
    evidence("月/季两套模板截止日各自生效：月度 %s / 季度 %s",monthDue,quarterDue);
  }

  // ---------------------------------------------------------------- 6. 一键预览读最新分项

  /**
   * 反证用例：方案发布时就生成了季度草稿（当时考试/任务/答辩/定性都没有分），之后补分再直接“一键预览”。
   * 修前 refreshMember 只读已有草稿的旧值，预览会报“评分缺项 / 缺少有效综合分”而无法发布。
   */
  @Test void groupPreviewRefreshesStaleQuarterDrafts(){
    long scheme=applyQuarterScheme("-qpreview","0.60",LocalDateTime.of(2027,12,20,18,0,0));
    long staleSummary=draftSummary(employees.get(0));
    BigDecimal staleScore=db.queryForObject("select final_score from score_summary where id=?",BigDecimal.class,staleSummary);
    assertThat(staleScore==null||staleScore.compareTo(new BigDecimal("85.60"))<0).isTrue();
    evidence("方案发布即生成草稿：%s 的综合分仍是 %s（审核/定性都未提交）",employeeNo(employees.get(0)),staleScore);

    seedExternalSources();
    // 考试/任务晚于方案导入：把这场考试与这个任务补进方案勾选，预览时才会按最新分项重算。
    selectBatchSources(scheme);
    seedQuarterReviews(true);
    long group=quarterPerformance.save(batch,quarterKey,new BigDecimal("25"),new BigDecimal("50"),new BigDecimal("25"));

    var preview=quarterPerformance.preview(group);
    assertThat(preview.get("canPublish")).isEqualTo(true);
    assertThat((List<?>)preview.get("blockingMessages")).isEmpty();
    String[][] expected={{"85.60"},{"83.20"},{"80.80"},{"78.40"},{"89.60"},{"87.20"},{"84.80"},{"82.40"}};
    @SuppressWarnings("unchecked")
    var rows=(List<Map<String,Object>>)((List<Map<String,Object>>)preview.get("groups")).get(0).get("members");
    for(int index=0;index<employees.size();index++){
      long employee=employees.get(index);
      Map<String,Object> row=rows.stream().filter(x->((Number)x.get("employee_id")).longValue()==employee).findFirst().orElseThrow();
      assertThat(row.get("error")).isNull();
      assertThat(decimal(row.get("final_score"))).isEqualByComparingTo(expected[index][0]);
      evidence("预览 %s 综合分=%s（按最新分项刷新）",employeeNo(employee),row.get("final_score"));
    }
    assertThat(db.queryForObject("select final_score from score_summary where id=?",BigDecimal.class,staleSummary)).isEqualByComparingTo("85.60");
    evidence("预览后草稿 %s 的 final_score 已由 %s 刷新为 85.60",staleSummary,staleScore);
  }

  // ---------------------------------------------------------------- 7. 过期截止时间

  /**
   * 反证用例：方案 due_at 已经是过去时刻时，自动生成（方案发布/定时）必须回落到本周期最后一天 23:59:59
   * 并留一条可检索的告警；手动生成则直接报错要求重设截止时间，不做静默兜底。
   * 修前两条路径都会原样沿用过期时间，既不回落也不提示。
   */
  @Test void expiredDueAtFallsBackForAutomaticGenerationAndBlocksManualGeneration(){
    YearMonth past=YearMonth.of(2025,11);
    long employee=employees.get(0);
    String dueSql="select due_at from evaluation_rating_task where employee_id=? and period_month=? and component_type='QUALITATIVE'";
    // 发布方案属于自动生成：due_at=2025-11-10 09:00 已过期 → 任务回落到 2025-11-30 23:59:59。
    long scheme=applyQualitativeOnlyMonthScheme("-mexp","1.00",past,LocalDateTime.of(2025,11,10,9,0,0));
    try{
      String due=dueText(dueSql,employee,past.atDay(1));
      assertThat(due).isEqualTo("2025-11-30 23:59:59");
      evidence("过期 due_at（2025-11-10 09:00）自动生成 → 任务截止 %s（回落本周期最后一天）",due);

      // 告警：同一份方案 8 名员工只写一条，内容含原时刻、回落时刻与处理建议。
      var alerts=db.queryForList("select target_id,detail from operation_log where action=? and target_type='SCORE_SCHEME' and target_id=? order by id",EvaluationAssignmentService.DUE_AT_EXPIRED_ACTION,scheme);
      assertThat(alerts).hasSize(1);
      String detail=String.valueOf(alerts.get(0).get("detail"));
      assertThat(detail).contains("2025-11-10 09:00:00").contains("2025-11-30 23:59:59").contains("请尽快重设整场截止时间");
      evidence("告警已落操作日志：action=%s detail=%s",EvaluationAssignmentService.DUE_AT_EXPIRED_ACTION,detail);

      // 手动生成：直接报错且不产生任何任务（不静默改期）。
      db.update("delete from evaluation_rating_task where period_month=?",past.atDay(1));
      login(admin);
      assertThatThrownBy(()->assignments.generateMonth(past,null,admin))
        .isInstanceOf(BusinessException.class).hasMessageContaining("已过期，请先重设整场截止时间");
      assertThat(db.queryForObject("select count(*) from evaluation_rating_task where period_month=?",Integer.class,past.atDay(1))).isZero();
      evidence("手动生成同一份过期方案：直接拒绝（%s），未生成任何任务","方案截止时间 2025-11-10 09:00:00 已过期，请先重设整场截止时间后再生成");
    }finally{
      // 手动生成会遍历全部在职员工：过期方案留在库里会让其它用例的手动生成也报错，这里清掉截止时间。
      db.update("update score_scheme set due_at=null where id=?",scheme);
    }
  }

  // ---------------------------------------------------------------- 8. 重开期间的明细口径

  /**
   * 反证用例：季度发布后重开（存在更新的草稿）时，明细固定展示上次发布快照并标注
   * 「当前存在草稿，以下为上次发布口径」，不因存在草稿切回实时口径。
   * 修前 publishedQuarterSnapshot 在发现草稿版本更新时返回 null → scoreSource 变成 LIVE。
   */
  @Test void quarterDetailKeepsPublishedSnapshotAfterReopen(){
    seedExternalSources();
    applyQuarterScheme("-qreopen","0.60",LocalDateTime.of(2027,12,20,18,0,0));
    seedQuarterReviews(true);
    refreshQuarterDrafts();
    long employee=employees.get(0);
    login(admin);
    evaluations.publishBatch("QUARTER",null,quarterKey,batch,null,null,null,null,null);
    long published=db.queryForObject("select id from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='PUBLISHED'",Long.class,employee,quarterKey);

    Map<String,Object> publishedView=evaluations.quarterDetail(employee,quarterKey).data();
    assertThat(publishedView.get("scoreSource")).isEqualTo("SNAPSHOT");
    assertThat(publishedView.get("draftExists")).isEqualTo(false);
    assertThat(publishedView.containsKey("notice")).isFalse();
    BigDecimal publishedRaw=decimal(component(publishedView,"QUALITATIVE").get("rawScore"));
    BigDecimal publishedFinal=decimal(publishedView.get("finalScore"));
    evidence("发布后明细：scoreSource=%s draftExists=%s raw=%s 综合分=%s",publishedView.get("scoreSource"),publishedView.get("draftExists"),publishedRaw,publishedFinal);

    // 重开：留下草稿并继续改分，明细仍固定展示上次发布口径。
    long reopened=evaluations.reopen(published,new EvaluationController.ReopenRequest("重开核对季度明细口径")).data();
    db.update("update qualitative_review set total_score=100,revision=revision+1 where task_type='QUARTER' and task_id=? and reviewer_user_id=?",quarterTask(employee),tagReviewerOf(employee));
    evaluation.refreshQuarterIfPresent(employee,quarterKey);
    Map<String,Object> afterReopen=evaluations.quarterDetail(employee,quarterKey).data();
    assertThat(afterReopen.get("scoreSource")).isEqualTo("SNAPSHOT");
    assertThat(afterReopen.get("draftExists")).isEqualTo(true);
    assertThat(afterReopen.get("notice")).isEqualTo("当前存在草稿，以下为上次发布口径");
    assertThat(decimal(component(afterReopen,"QUALITATIVE").get("rawScore"))).isEqualByComparingTo(publishedRaw);
    assertThat(decimal(afterReopen.get("finalScore"))).isEqualByComparingTo(publishedFinal);

    Map<String,Object> periodView=evaluations.periodDetail(employee,"QUARTER",null,quarterKey).data();
    assertThat(periodView.get("scoreSource")).isEqualTo("SNAPSHOT");
    assertThat(periodView.get("notice")).isEqualTo("当前存在草稿，以下为上次发布口径");

    BigDecimal draftFinal=db.queryForObject("select final_score from score_summary where id=?",BigDecimal.class,reopened);
    assertThat(draftFinal).isNotEqualByComparingTo(publishedFinal);
    evidence("重开后明细仍是快照（raw=%s 综合分=%s notice=%s）；同一时刻新草稿综合分=%s",
      component(afterReopen,"QUALITATIVE").get("rawScore"),afterReopen.get("finalScore"),afterReopen.get("notice"),draftFinal);
  }

  // ---------------------------------------------------------------- 9. 豁免权限

  /**
   * 反证用例：豁免核定与 evaluation:manage 同权限——培训管理员可核定、也能发布已核定草稿，
   * 普通评分人 403 且不改动任何数据。修前该端点只允许 ADMIN/SUPER_ADMIN，培训管理员同样 403。
   */
  @Test void waiverPermissionFollowsEvaluationManage(){
    applyQualitativeOnlyQuarterScheme("-qwv","0.60",LocalDateTime.of(2027,12,20,18,0,0));
    // 等级结算要求本期参评人成绩齐全：本用例只评前两位，其余人本期不生成季度成绩。
    db.update("delete from score_summary where summary_type='QUARTER' and period_key=? and status='DRAFT' and employee_id not in (?,?)",quarterKey,employees.get(0),employees.get(1));
    long firstSummary=draftSummary(employees.get(0)),secondSummary=draftSummary(employees.get(1));
    long trainingAdmin=user("-ta","TRAINING_ADMIN");

    login(trainingAdmin);
    var waived=evaluations.waive(firstSummary,new EvaluationController.WaiverRequest("培训管理员核定缺项",new BigDecimal("58"))).data();
    assertThat(waived.get("status")).isEqualTo("DRAFT");
    assertThat(decimal(waived.get("waiver_score"))).isEqualByComparingTo("58");
    evidence("培训管理员豁免核定成功：summary=%s 核定分=58",firstSummary);

    login(tagReviewerOf(employees.get(1)));
    assertThatThrownBy(()->evaluations.waive(secondSummary,new EvaluationController.WaiverRequest("评分人越权核定",new BigDecimal("60"))))
      .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThat(db.queryForObject("select waiver_score from score_summary where id=?",BigDecimal.class,secondSummary)).isNull();
    evidence("普通评分人豁免核定被拒（403），数据未改动");

    login(trainingAdmin);
    evaluations.waive(secondSummary,new EvaluationController.WaiverRequest("同批参评人缺项一并核定",new BigDecimal("60")));
    evaluations.publishBatch("QUARTER",null,quarterKey,batch,null,null,null,null,null);
    assertThat(db.queryForObject("select status from score_summary where id=?",String.class,firstSummary)).isEqualTo("PUBLISHED");
    evidence("培训管理员发布已核定草稿成功：summary=%s → PUBLISHED",firstSummary);
  }
}
