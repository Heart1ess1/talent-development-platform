package com.talent.platform.evaluation;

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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 八维评价集成校验：需要独立 MySQL 库，设置 ADJUSTMENT_TEST_DB_URL 后运行。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class EightDimensionEvaluationIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController evaluations;
  @Autowired EvaluationAssignmentService assignments;
  @Autowired PermissionService permissions;
  long admin,skillMentor,techManager,areaManagerA,areaManagerB,batch,staffedEmployee,unstaffedEmployee;
  long stationA,stationB;
  String tag;
  final YearMonth month=YearMonth.of(2027,6);
  final YearMonth areaMonth=YearMonth.of(2027,7);

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  long user(String suffix,String role){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+suffix,tag+suffix,role);
    long id=last();db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);return id;
  }

  @BeforeEach void fixture(){
    tag="e8-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("a","ADMIN");skillMentor=user("s","MENTOR");techManager=user("t","MENTOR");
    areaManagerA=user("ra","AREA_MANAGER");areaManagerB=user("rb","AREA_MANAGER");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into service_station(name) values(?)",tag+"-A");stationA=last();
    db.update("insert into service_station(name) values(?)",tag+"-B");stationB=last();
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?)",areaManagerA,stationA);
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?)",areaManagerB,stationB);
    db.update("insert into employee(employee_no,name,batch_id,station_id,status,mentor_user_id,skill_mentor_user_id) values(?,?,?,?,'ACTIVE',?,?)",tag+"-01",tag+"-01",batch,stationA,techManager,skillMentor);staffedEmployee=last();
    db.update("insert into employee(employee_no,name,batch_id,status) values(?,?,?,'ACTIVE')",tag+"-02",tag+"-02",batch);unstaffedEmployee=last();
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  private EvaluationController.TemplateRequest eightDimensionTemplate(String name){
    return new EvaluationController.TemplateRequest(name,null,
      false,new BigDecimal("0"),new BigDecimal("100"),false,new BigDecimal("0"),new BigDecimal("100"),false,new BigDecimal("0"),new BigDecimal("100"),false,new BigDecimal("0"),new BigDecimal("100"),"AUTO_BY_DAYS",false,new BigDecimal("0"),new BigDecimal("100"),false,new BigDecimal("0"),new BigDecimal("100"),
      null,null,null,new BigDecimal("10"),new BigDecimal("10"),null,null,"MONTH",new BigDecimal("10"),new BigDecimal("10"),
      true,new BigDecimal("50"),new BigDecimal("100"),true,new BigDecimal("50"),new BigDecimal("100"),false,new BigDecimal("0"),new BigDecimal("100"),true,new BigDecimal("20"),new BigDecimal("100"),2);
  }

  @Test void eightDimensionSchemeScoresSkillAndTechManagersSeparatelyAndSkipsClassTeacher(){
    long template=evaluations.createTemplate(eightDimensionTemplate(tag+"-8d")).data();
    assertThat(db.queryForObject("select dimension_version from evaluation_template where id=?",Integer.class,template)).isEqualTo(2);
    long scheme=evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(template,batch,month,null,true)).data();
    assertThat(db.queryForObject("select dimension_version from score_scheme where id=?",Integer.class,scheme)).isEqualTo(2);

    // 技能导师评价取 skill_mentor_user_id，技管老师评价取 mentor_user_id；班主任不生成评分任务。
    assertThat(db.queryForList("select reviewer_user_id from evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id where t.employee_id=? and t.period_month=? and t.component_type='SKILL_MENTOR' and r.status='ACTIVE'",Long.class,staffedEmployee,month.atDay(1))).containsExactly(skillMentor);
    assertThat(db.queryForList("select reviewer_user_id from evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id where t.employee_id=? and t.period_month=? and t.component_type='TECH_MANAGER' and r.status='ACTIVE'",Long.class,staffedEmployee,month.atDay(1))).containsExactly(techManager);
    assertThat(db.queryForObject("select count(*) from evaluation_rating_task where employee_id=? and period_month=? and component_type='CLASS_TEACHER'",Integer.class,staffedEmployee,month.atDay(1))).isZero();

    login(skillMentor);
    evaluations.submitManual("SKILL_MENTOR",staffedEmployee,month,null,new BigDecimal("80"),"技能导师评分");
    login(techManager);
    evaluations.submitManual("TECH_MANAGER",staffedEmployee,month,null,new BigDecimal("90"),"技管老师评分");
    login(admin);

    Map<String,Object> detail=evaluation.monthlyDetail(staffedEmployee,month);
    assertThat(detail.get("finalScore")).isEqualTo(new BigDecimal("85.00"));
    assertThat((List<?>)detail.get("missingItems")).isEmpty();
    assertThat(db.queryForObject("select skill_mentor_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",BigDecimal.class,staffedEmployee,month.toString())).isEqualByComparingTo("80");
    assertThat(db.queryForObject("select tech_manager_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",BigDecimal.class,staffedEmployee,month.toString())).isEqualByComparingTo("90");
    @SuppressWarnings("unchecked") List<Map<String,Object>> components=(List<Map<String,Object>>)detail.get("components");
    assertThat(components.stream().map(x->String.valueOf(x.get("code"))).toList()).containsExactly("EXAM","TASK","STATION","SKILL_MENTOR","TECH_MANAGER","AREA_MANAGER","CLASS_TEACHER","DEFENSE");
    Map<String,Object> classTeacher=components.stream().filter(x->"CLASS_TEACHER".equals(x.get("code"))).findFirst().orElseThrow();
    assertThat(classTeacher.get("status")).isEqualTo("DEFERRED");
    assertThat(classTeacher.get("weightedScore")).isNull();
    assertThat(String.valueOf(classTeacher.get("missingReason"))).contains("指派规则待定");
  }

  @Test void areaManagerIsAssignedByStationScopeAndUnstaffedEmployeeBecomesException(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,defense_enabled,defense_weight,defense_scope,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,bonus_cap,deduction_cap,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,false,0,false,0,false,0,'MONTH',true,100,100,true,10,100,10,10,?)
      """,batch,areaMonth.atDay(1),admin);
    assignments.generateMonth(areaMonth,areaMonth.atEndOfMonth().atTime(23,59,59),admin);

    assertThat(db.queryForList("select reviewer_user_id from evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id where t.employee_id=? and t.period_month=? and t.component_type='AREA_MANAGER' and r.status='ACTIVE'",Long.class,staffedEmployee,areaMonth.atDay(1))).containsExactly(areaManagerA);
    assertThat(db.queryForObject("select count(*) from evaluation_rating_task where employee_id=? and period_month=? and component_type='CLASS_TEACHER'",Integer.class,staffedEmployee,areaMonth.atDay(1))).isZero();

    login(areaManagerA);
    evaluations.submitManual("AREA_MANAGER",staffedEmployee,areaMonth,null,new BigDecimal("88"),"区域经理评分");
    login(admin);
    Map<String,Object> detail=evaluation.monthlyDetail(staffedEmployee,areaMonth);
    assertThat(detail.get("finalScore")).isEqualTo(new BigDecimal("88.00"));
    assertThat((List<?>)detail.get("missingItems")).isEmpty();

    // 未分配站点的员工匹配不到区域经理，进入例外清单由管理员补人。
    Map<String,Object> exceptions=assignments.exceptions("MONTH",areaMonth,null,false);
    @SuppressWarnings("unchecked") List<Map<String,Object>> items=(List<Map<String,Object>>)exceptions.get("items");
    assertThat(items.stream().filter(x->((Number)x.get("employee_id")).longValue()==unstaffedEmployee&&"AREA_MANAGER".equals(x.get("component_type"))).toList())
      .singleElement().satisfies(x->assertThat(x.get("exceptionType")).isEqualTo(EvaluationAssignmentService.UNASSIGNED));
  }

  @Test void legacySixDimensionSchemeStillScoresOnlyLegacyComponents(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,defense_enabled,defense_weight,defense_scope,bonus_cap,deduction_cap,created_by)
      values(?,'MONTH',1,1,'PUBLISHED',?,false,0,false,0,true,100,100,false,0,false,0,false,0,'MONTH',10,10,?)
      """,batch,areaMonth.atDay(1),admin);
    login(techManager);
    evaluations.submitManual("MENTOR",staffedEmployee,areaMonth,null,new BigDecimal("91"),"导师评价");
    login(admin);
    Map<String,Object> detail=evaluation.monthlyDetail(staffedEmployee,areaMonth);
    @SuppressWarnings("unchecked") List<Map<String,Object>> components=(List<Map<String,Object>>)detail.get("components");
    assertThat(components.stream().map(x->String.valueOf(x.get("code"))).toList()).containsExactly("EXAM","TASK","MENTOR","STATION","TRAINING","DEFENSE");
    assertThat(components.stream().anyMatch(x->"SKILL_MENTOR".equals(x.get("code")))).isFalse();
    // 旧六维导师评价是技术导师与技能导师平均，只有一方提交时仍待补齐。
    @SuppressWarnings("unchecked") List<String> missing=(List<String>)detail.get("missingItems");
    assertThat(missing).contains("MENTOR");
  }
}
