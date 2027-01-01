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
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * M3 落地验证（真实 MySQL）：定性评价推送对象解析、四维打分写入、月度与季度隔离、评分人权限。
 * 需要独立 MySQL 库：设置 QUALITATIVE_TEST_DB_URL 后运行；未设置时与其它集成测试一样跳过。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUALITATIVE_TEST_DB_URL",matches=".+")
class QualitativeAssignmentIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUALITATIVE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationController evaluations;
  @Autowired EvaluationAssignmentService assignments;
  @Autowired QualitativeEvaluationService qualitative;
  @Autowired PermissionService permissions;

  String tag;
  long admin,stationManager,areaManager,batch,employee,station,exam;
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

  @BeforeEach void fixture(){
    tag="qa-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("-a","ADMIN");
    stationManager=user("-sm","STATION_MANAGER");
    areaManager=user("-am","AREA_MANAGER");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into service_station(name) values(?)",tag+"-站");station=last();
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?)",stationManager,station);
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?)",areaManager,station);
    // 技能导师由站长兼任：一人命中两角色，只应生成一条 reviewer（打分一次、标签能力取并集）。
    extraRole(stationManager,"MENTOR");
    db.update("insert into employee(employee_no,name,batch_id,status,station_id,mentor_user_id,skill_mentor_user_id) values(?,?,?,'ACTIVE',?,?,?)",tag+"-01",tag+"-01",batch,station,areaManager,stationManager);
    employee=last();
    // 生成方案时考试维度要求本场选场次：造一场已发布考试即可。
    db.update("insert into exam_paper(name,created_by) values(?,?)",tag+"-试卷",admin);long paper=last();
    db.update("insert into exam_plan(paper_id,name,starts_at,ends_at,duration_minutes,score_month,status,created_by) values(?,?,'2027-11-01 09:00:00','2027-11-02 09:00:00',60,'2027-11-01','PUBLISHED',?)",paper,tag+"-考试",admin);
    exam=last();
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  @Test void pushesOnlyCheckedRolesAndMergesMultiRoleReviewer(){
    long template=evaluations.createTemplate(request(tag,"MONTH",true,new BigDecimal("40"))).data();
    evaluations.applyTemplate(schemeRequest(template,month,null,true,monthDue()));
    assignments.generateMonth(month,null,admin);

    Map<String,Object> task=db.queryForMap("select id,due_at from evaluation_rating_task where employee_id=? and component_type='QUALITATIVE'",employee);
    long taskId=((Number)task.get("id")).longValue();
    // 站长 + 技能导师两个角色命中同一个人，只留一条 reviewer；未勾选的区域经理不推送。
    assertThat(db.queryForList("select reviewer_user_id from evaluation_rating_reviewer where task_id=? and status='ACTIVE'",Long.class,taskId)).containsExactly(stationManager);
    // 整场截止时刻取方案配置的具体年月日时分，逐秒相等。
    assertThat(String.valueOf(task.get("due_at"))).startsWith("2027-11-10T18:30");
    // 评分人列表也不该出现区域经理。
    assertThat(db.queryForObject("select count(*) from evaluation_rating_reviewer where task_id=? and reviewer_user_id=?",Integer.class,taskId,areaManager)).isZero();
    // 管理端概览补一项定性评价，且不接入评分范围规则。
    Map<String,Object> row=assignments.overview(month).stream().filter(x->"QUALITATIVE".equals(x.get("component"))).findFirst().orElseThrow();
    assertThat((Integer)row.get("taskCount")).isGreaterThanOrEqualTo(1);
    assertThat(row.get("ruleCount")).isEqualTo(0);
  }

  @Test void submitsFourDimensionsAndKeepsMonthAndQuarterApart(){
    long monthTask=generate();
    long quarterTask=generateQuarter();
    login(stationManager);

    Map<String,Object> view=qualitative.task("MONTH",monthTask);
    assertThat((List<?>)view.get("dimensions")).hasSize(4);
    assertThat(view.get("submittable")).isEqualTo(true);
    // 站长勾选时未开标签，但同一账号还命中技能导师（tag_enabled=true），能力取并集。
    assertThat(view.get("tagEnabled")).isEqualTo(true);

    Map<String,Object> first=qualitative.submit("MONTH",monthTask,scores("90","80","70","60"),"首评");
    assertThat(first.get("totalScore")).isEqualTo(new BigDecimal("77.00"));
    assertThat(db.queryForObject("select count(*) from qualitative_review_score where review_id=?",Integer.class,first.get("reviewId"))).isEqualTo(4);

    Map<String,Object> second=qualitative.submit("MONTH",monthTask,scores("100","100","100","100"),"改分");
    assertThat(second.get("revision")).isEqualTo(2);
    assertThat(db.queryForObject("select count(*) from qualitative_review where task_type='MONTH' and task_id=?",Integer.class,monthTask)).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from qualitative_review_score where review_id=?",Integer.class,second.get("reviewId"))).isEqualTo(4);

    // 任务详情不再显示"未提交"，且定性维度按已交人的平均给出 raw。
    Map<String,Object> detail=assignments.detail(monthTask);
    assertThat(detail.get("submittedCount")).isEqualTo(1);
    assertThat(detail.get("status")).isEqualTo("COMPLETED");
    assertThat((BigDecimal)detail.get("finalAverageScore")).isEqualByComparingTo("100.00");

    // 季度独立打分：两张明细靠 task_type 区分，互不覆盖。
    qualitative.submit("QUARTER",quarterTask,scores("60","60","60","60"),"季度首评");
    assertThat(db.queryForObject("select count(*) from qualitative_review where reviewer_user_id=?",Integer.class,stationManager)).isEqualTo(2);
    assertThat(db.queryForObject("select total_score from qualitative_review where task_type='MONTH' and task_id=?",BigDecimal.class,monthTask)).isEqualByComparingTo("100.00");
    assertThat(db.queryForObject("select total_score from qualitative_review where task_type='QUARTER' and task_id=?",BigDecimal.class,quarterTask)).isEqualByComparingTo("60.00");
  }

  @Test void rejectsReviewersOutsideTheAssignmentAndIncompleteScores(){
    long monthTask=generate();
    login(areaManager);
    assertThat(assertThrows(BusinessException.class,()->qualitative.submit("MONTH",monthTask,scores("90","90","90","90"),null)).getMessage())
      .contains("未分配给当前用户");

    login(stationManager);
    List<QualitativeEvaluationService.DimensionScoreInput> incomplete=scores("90","90","90","90").subList(0,3);
    assertThat(assertThrows(BusinessException.class,()->qualitative.submit("MONTH",monthTask,incomplete,null)).getMessage())
      .contains("请完整填写定性评价四项得分");
  }

  private long generate(){
    long template=evaluations.createTemplate(request(tag,"MONTH",true,new BigDecimal("40"))).data();
    evaluations.applyTemplate(schemeRequest(template,month,null,true,monthDue()));
    assignments.generateMonth(month,null,admin);
    return db.queryForObject("select id from evaluation_rating_task where employee_id=? and component_type='QUALITATIVE'",Long.class,employee);
  }

  private long generateQuarter(){
    long template=evaluations.createTemplate(request(tag+"-q","QUARTER",true,new BigDecimal("40"))).data();
    evaluations.applyTemplate(schemeRequest(template,YearMonth.of(2027,10),quarterKey,true,quarterDue()));
    assignments.generateQuarter(quarterKey,null,admin);
    long task=db.queryForObject("select id from evaluation_quarter_rating_task where employee_id=? and component_type='QUALITATIVE'",Long.class,employee);
    // 整场截止时刻就是方案 due_at：2027-12-10 17:30:00，逐秒相等。
    assertThat(String.valueOf(db.queryForObject("select due_at from evaluation_quarter_rating_task where id=?",Object.class,task))).startsWith("2027-12-10T17:30");
    return task;
  }

  /** 生成方案：模板只带维度权重，考试场次 / 四维子权重 / 推送角色都按本场显式提交。 */
  private EvaluationController.ApplyTemplateRequest schemeRequest(long template,YearMonth effectiveMonth,String quarter,boolean publish,java.time.LocalDateTime due){
    return new EvaluationController.ApplyTemplateRequest(template,batch,effectiveMonth,quarter,publish,due,null,null,
      List.of(new EvaluationController.SourceWeightRequest(exam,"PLAN:"+exam,new BigDecimal("100"))),null,
      null,null,null,null,dims(),List.of(
        new EvaluationController.QualitativeRoleRequest("STATION_MANAGER",false),
        new EvaluationController.QualitativeRoleRequest("SKILL_MENTOR",true)),null);
  }
  private static java.time.LocalDateTime monthDue(){return java.time.LocalDateTime.of(2027,11,10,18,30,0);}  private static java.time.LocalDateTime quarterDue(){return java.time.LocalDateTime.of(2027,12,10,17,30,0);}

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

  /** 八维只开考试（60%），定性 40%；定性只勾站长与技能导师，站长能力为"仅打分"。 */
  private EvaluationController.TemplateRequest request(String name,String periodType,boolean qualitativeEnabled,BigDecimal qualitativeWeight){
    BigDecimal hundred=new BigDecimal("100"),zero=BigDecimal.ZERO;
    List<EvaluationController.QualitativeRoleRequest> roles=List.of(
      new EvaluationController.QualitativeRoleRequest("STATION_MANAGER",false),
      new EvaluationController.QualitativeRoleRequest("SKILL_MENTOR",true));
    return new EvaluationController.TemplateRequest(name,null,
      true,new BigDecimal("60"),hundred,false,zero,hundred,
      false,zero,hundred,"AUTO_BY_DAYS",
      false,zero,hundred,
      null,null,null,hundred,hundred,periodType,hundred,hundred,
      false,zero,hundred,false,zero,hundred,false,zero,hundred,false,zero,hundred,
      qualitativeEnabled,qualitativeWeight,hundred,BigDecimal.ONE,dims(),roles);
  }
}
