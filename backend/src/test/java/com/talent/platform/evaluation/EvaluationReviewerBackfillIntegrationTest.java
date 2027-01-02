package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.PermissionService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 补推缺失评分人（真实 MySQL）：按方案配置的推送角色、用员工当前档案补齐存量定性任务的评分人。
 * 需要独立 MySQL 库：设置 QUALITATIVE_TEST_DB_URL 后运行；未设置时静默跳过。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUALITATIVE_TEST_DB_URL",matches=".+")
class EvaluationReviewerBackfillIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUALITATIVE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationController evaluations;
  @Autowired EvaluationAssignmentService assignments;
  @Autowired EvaluationReviewerBackfillService backfill;
  @Autowired QualitativeEvaluationService qualitative;
  @Autowired PermissionService permissions;

  String tag;
  long admin,stationManager,stationManagerB,areaManager,areaManagerB,techManager,skillMentor,trainingAdmin,batch,unitA,unitB,stationA,stationB,employeeA,employeeB,exam;

  @BeforeEach void fixture(){
    tag="bf-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("-a","ADMIN");
    stationManager=user("-sm","STATION_MANAGER");
    stationManagerB=user("-smb","STATION_MANAGER");
    areaManager=user("-am","AREA_MANAGER");
    areaManagerB=user("-amb","AREA_MANAGER");
    techManager=user("-tm","MENTOR");
    skillMentor=user("-km","MENTOR");
    trainingAdmin=user("-ta","TRAINING_ADMIN");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name) values(?)",tag+"-A");unitA=last();
    db.update("insert into business_unit(name) values(?)",tag+"-B");unitB=last();
    db.update("insert into service_station(name) values(?)",tag+"-A站");stationA=last();
    db.update("insert into service_station(name) values(?)",tag+"-B站");stationB=last();
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?)",stationManager,stationA);
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?)",stationManagerB,stationB);
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?)",areaManager,stationA);
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?)",areaManagerB,stationB);
    db.update("insert into dictionary_item(type_code,item_value,label) values('CLASS',?,?)",tag,tag+"-班");long classId=last();
    db.update("insert into training_admin_class_scope(user_id,class_id) values(?,?)",trainingAdmin,classId);
    // 员工 2027-10 之后才入职：整个 2027-Q4 没有在站记录，旧逻辑会把站长/区域经理全部漏掉。
    employeeA=employee("-01",stationA,unitA,classId,LocalDate.of(2028,1,1));
    employeeB=employee("-02",stationB,unitB,null,LocalDate.of(2027,10,1));
    db.update("insert into exam_paper(name,created_by) values(?,?)",tag+"-试卷",admin);long paper=last();
    db.update("insert into exam_plan(paper_id,name,starts_at,ends_at,duration_minutes,score_month,status,created_by) values(?,?,'2027-11-01 09:00:00','2027-11-02 09:00:00',60,'2027-11-01','PUBLISHED',?)",paper,tag+"-考试",admin);
    exam=last();
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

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
  long employee(String suffix,long station,long unit,Long classId,LocalDate onboard){
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status,station_id,class_id,mentor_user_id,skill_mentor_user_id,onboard_date) values(?,?,?,?,'ACTIVE',?,?,?,?,?)",
      tag+suffix,tag+suffix,batch,unit,station,classId,techManager,skillMentor,onboard);
    return last();
  }

  @Test void backfillsAllConfiguredRolesFromCurrentStationAndIsIdempotent(){
    long scheme=publishedScheme(unitA,LocalDate.of(2027,10,1));
    assignments.generateQuarter(quarter,quarterDue(),admin);
    long task=quarterTask(employeeA);
    // 正常发布生成仍按在站区间解析：整季没有在站记录 → 只推档案字段对应的技管导师/技能导师与带班培训管理员，站长与区域经理缺失。
    assertThat(reviewers(task)).containsExactlyInAnyOrder(techManager,skillMentor,trainingAdmin);

    Map<String,Object> preview=backfill.preview(scheme);
    assertThat(preview.get("dryRun")).isEqualTo(true);
    assertThat(preview.get("addedCount")).isEqualTo(2);
    assertThat(preview.get("reviewerCount")).isEqualTo(2);
    assertThat(preview.get("skippedCount")).isEqualTo(3);
    assertThat(preview.get("missingTaskCount")).isEqualTo(1);
    assertThat(role(preview,"STATION_MANAGER")).containsEntry("addedCount",1).containsEntry("reviewerCount",1);
    assertThat(role(preview,"AREA_MANAGER")).containsEntry("addedCount",1);
    assertThat(role(preview,"TECH_MANAGER")).containsEntry("addedCount",0).containsEntry("skippedCount",1);
    assertThat(role(preview,"TRAINING_ADMIN")).containsEntry("addedCount",0).containsEntry("skippedCount",1);
    // dry-run 不落库。
    assertThat(reviewers(task)).containsExactlyInAnyOrder(techManager,skillMentor,trainingAdmin);

    Map<String,Object> first=backfill.execute(scheme);
    assertThat(first.get("addedCount")).isEqualTo(2);
    assertThat(reviewers(task)).containsExactlyInAnyOrder(stationManager,areaManager,techManager,skillMentor,trainingAdmin);

    Map<String,Object> second=backfill.execute(scheme);
    assertThat(second.get("addedCount")).isEqualTo(0);
    assertThat(second.get("skippedCount")).isEqualTo(5);
    assertThat(reviewers(task)).containsExactlyInAnyOrder(stationManager,areaManager,techManager,skillMentor,trainingAdmin);
  }

  @Test void onlyTouchesTheTasksOfItsOwnBusinessUnitScheme(){
    publishedScheme(unitA,LocalDate.of(2027,10,1));publishedScheme(unitB,LocalDate.of(2027,10,1));
    assignments.generateQuarter(quarter,quarterDue(),admin);
    long taskA=quarterTask(employeeA),taskB=quarterTask(employeeB);
    long schemeA=schemeId(unitA),schemeB=schemeId(unitB);
    // 员工 B 正常在站：正常发布生成时已经带上 B 板块的站长/区域经理。
    List<Long> beforeB=reviewers(taskB);
    assertThat(beforeB).contains(stationManagerB,areaManagerB).doesNotContain(stationManager,areaManager);

    backfill.execute(schemeA);
    assertThat(reviewers(taskA)).contains(stationManager,areaManager);
    // 另一板块的方案与任务完全不动：既不补人，也不产生半截改动。
    assertThat(reviewers(taskB)).isEqualTo(beforeB);

    backfill.execute(schemeB);
    assertThat(reviewers(taskB)).isEqualTo(beforeB);
  }

  @Test void skipsDisabledAccountsAndAccountsWithoutTheMatchingRole(){
    long disabled=user("-dis","STATION_MANAGER");
    db.update("update sys_user set enabled=false where id=?",disabled);
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?)",disabled,stationA);
    long roleless=user("-nr","MENTOR");
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?)",roleless,stationA);
    long scheme=publishedScheme(unitA,LocalDate.of(2027,10,1));
    assignments.generateQuarter(quarter,quarterDue(),admin);

    Map<String,Object> preview=backfill.preview(scheme);
    assertThat(role(preview,"STATION_MANAGER")).containsEntry("reviewerCount",1);
    backfill.execute(scheme);
    assertThat(reviewers(quarterTask(employeeA))).contains(stationManager)
      .doesNotContain(disabled,roleless);
  }

  @Test void keepsExistingReviewersAndSubmittedScoresUntouched(){
    long scheme=publishedScheme(unitA,LocalDate.of(2027,10,1));
    assignments.generateQuarter(quarter,quarterDue(),admin);
    long task=quarterTask(employeeA);
    login(techManager);
    qualitative.submit("QUARTER",task,scores("90","80","70","60"),"存量评分");
    Map<String,Object> beforeReviewer=db.queryForMap("select status,assigned_at from evaluation_quarter_rating_reviewer where task_id=? and reviewer_user_id=?",task,techManager);
    Map<String,Object> beforeReview=db.queryForMap("select id,total_score,revision from qualitative_review where task_type='QUARTER' and task_id=? and reviewer_user_id=?",task,techManager);
    String beforeStatus=db.queryForObject("select status from evaluation_quarter_rating_task where id=?",String.class,task);

    login(admin);
    backfill.execute(scheme);

    assertThat(db.queryForMap("select status,assigned_at from evaluation_quarter_rating_reviewer where task_id=? and reviewer_user_id=?",task,techManager)).isEqualTo(beforeReviewer);
    assertThat(db.queryForMap("select id,total_score,revision from qualitative_review where task_type='QUARTER' and task_id=? and reviewer_user_id=?",task,techManager)).isEqualTo(beforeReview);
    assertThat(db.queryForObject("select status from evaluation_quarter_rating_task where id=?",String.class,task)).isEqualTo(beforeStatus);
    assertThat(reviewers(task)).contains(stationManager,areaManager,techManager,skillMentor,trainingAdmin);
  }

  @Test void rejectsSchemesThatAreNotPublished(){
    long draft=publishedScheme(unitA,LocalDate.of(2027,10,1));
    db.update("update score_scheme set status='DRAFT' where id=?",draft);
    assertThat(assertThrows(BusinessException.class,()->backfill.preview(draft)).getMessage()).contains("仅已发布方案");
  }

  private static final String quarter="2027-Q4";
  private static java.time.LocalDateTime quarterDue(){return java.time.LocalDateTime.of(2027,12,10,17,30,0);}

  private long schemeId(long unit){return db.queryForObject("select id from score_scheme where batch_id=? and business_unit_id=? and period_type='QUARTER' and status='PUBLISHED'",Long.class,batch,unit);}
  private long quarterTask(long employee){return db.queryForObject("select id from evaluation_quarter_rating_task where employee_id=? and period_key='2027-Q4' and component_type='QUALITATIVE'",Long.class,employee);}
  private List<Long> reviewers(long task){return db.queryForList("select reviewer_user_id from evaluation_quarter_rating_reviewer where task_id=? and status='ACTIVE' order by reviewer_user_id",Long.class,task);}
  private Map<String,Object> role(Map<String,Object> result,String code){
    return ((List<Map<String,Object>>)result.get("roles")).stream().filter(x->code.equals(x.get("role"))).findFirst().orElseThrow();
  }

  private long publishedScheme(long unit,LocalDate effectiveMonth){
    long template=evaluations.createTemplate(request(tag+"-"+unit,"QUARTER")).data();
    return evaluations.applyTemplate(schemeRequest(template,unit,effectiveMonth)).data();
  }

  /** 生成方案：只开考试 60% + 定性 40%，定性勾选五类推送角色中的四类（班主任另测）。 */
  private EvaluationController.ApplyTemplateRequest schemeRequest(long template,long unit,LocalDate effectiveMonth){
    return new EvaluationController.ApplyTemplateRequest(template,batch,YearMonth.from(effectiveMonth),quarter,true,quarterDue(),unit,null,
      List.of(new EvaluationController.SourceWeightRequest(exam,"PLAN:"+exam,new BigDecimal("100"))),null,
      null,null,null,null,dims(),List.of(
        new EvaluationController.QualitativeRoleRequest("STATION_MANAGER",false),
        new EvaluationController.QualitativeRoleRequest("AREA_MANAGER",false),
        new EvaluationController.QualitativeRoleRequest("SKILL_MENTOR",false),
        new EvaluationController.QualitativeRoleRequest("TECH_MANAGER",false),
        new EvaluationController.QualitativeRoleRequest("TRAINING_ADMIN",true)),null);
  }

  private static List<QualitativeEvaluationService.DimensionScoreInput> scores(String... values){
    List<QualitativeEvaluationService.DimensionScoreInput> rows=new ArrayList<>();
    List<String> codes=QualitativeEvaluationService.DIMENSION_ORDER;
    for(int i=0;i<values.length;i++)rows.add(new QualitativeEvaluationService.DimensionScoreInput(codes.get(i),new BigDecimal(values[i])));
    return rows;
  }

  private List<EvaluationController.QualitativeDimensionRequest> dims(){
    List<EvaluationController.QualitativeDimensionRequest> rows=new ArrayList<>();
    String[] weights={"30","30","20","20"};
    List<String> codes=QualitativeEvaluationService.DIMENSION_ORDER;
    for(int i=0;i<weights.length;i++)rows.add(new EvaluationController.QualitativeDimensionRequest(codes.get(i),null,new BigDecimal(weights[i])));
    return rows;
  }

  private EvaluationController.TemplateRequest request(String name,String periodType){
    BigDecimal hundred=new BigDecimal("100"),zero=BigDecimal.ZERO;
    return new EvaluationController.TemplateRequest(name,null,
      true,new BigDecimal("60"),hundred,false,zero,hundred,
      false,zero,hundred,"AUTO_BY_DAYS",
      false,zero,hundred,
      null,null,null,hundred,hundred,periodType,hundred,hundred,
      false,zero,hundred,false,zero,hundred,false,zero,hundred,false,zero,hundred,
      true,new BigDecimal("40"),hundred,BigDecimal.ONE,dims(),
      List.of(new EvaluationController.QualitativeRoleRequest("STATION_MANAGER",false),new EvaluationController.QualitativeRoleRequest("TECH_MANAGER",true)));
  }
}
