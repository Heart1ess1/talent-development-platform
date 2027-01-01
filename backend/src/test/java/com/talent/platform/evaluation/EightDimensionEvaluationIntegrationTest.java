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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 八维评价集成校验（含班主任按班级指派）：需要独立 MySQL 库，设置 ADJUSTMENT_TEST_DB_URL 后运行。 */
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
  long admin,skillMentor,techManager,areaManagerA,areaManagerB,headTeacherA,headTeacherB,batch,staffedEmployee,unstaffedEmployee,classA,classB;
  long stationA,stationB;
  String tag;
  final YearMonth month=YearMonth.of(2027,6);
  final YearMonth areaMonth=YearMonth.of(2027,7);
  final YearMonth classMonth=YearMonth.of(2027,8);
  final YearMonth legacyMonth=YearMonth.of(2027,9);

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  long user(String suffix,String role){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+suffix,tag+suffix,role);
    long id=last();db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);return id;
  }
  long classItem(String suffix){
    db.update("insert into dictionary_item(type_code,item_value,label,sort_order,enabled) values('CLASS',?,?,1,true)",tag+suffix,tag+suffix);
    return last();
  }
  private EvaluationController.TemplateRequest template(String name,boolean skillMentor,String skillWeight,boolean techManager,String techWeight,boolean classTeacher,String classWeight,boolean areaManager){
    BigDecimal hundred=new BigDecimal("100"),zero=new BigDecimal("0");
    return new EvaluationController.TemplateRequest(name,null,
      false,zero,hundred,false,zero,hundred,false,zero,hundred,"AUTO_BY_DAYS",false,zero,hundred,
      null,null,null,new BigDecimal("10"),new BigDecimal("10"),null,null,"MONTH",new BigDecimal("10"),new BigDecimal("10"),
      skillMentor,new BigDecimal(skillWeight),hundred,techManager,new BigDecimal(techWeight),hundred,areaManager,areaManager?hundred:zero,hundred,classTeacher,new BigDecimal(classWeight),hundred,
      false,zero,hundred,new BigDecimal("1.00"),List.of(),List.of());
  }

  @BeforeEach void fixture(){
    tag="e8-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("a","ADMIN");skillMentor=user("s","MENTOR");techManager=user("t","MENTOR");
    areaManagerA=user("ra","AREA_MANAGER");areaManagerB=user("rb","AREA_MANAGER");
    headTeacherA=user("ha","TRAINING_ADMIN");headTeacherB=user("hb","TRAINING_ADMIN");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into service_station(name) values(?)",tag+"-A");stationA=last();
    db.update("insert into service_station(name) values(?)",tag+"-B");stationB=last();
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?)",areaManagerA,stationA);
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?)",areaManagerB,stationB);
    classA=classItem("-C1");classB=classItem("-C2");
    db.update("insert into training_admin_class_scope(user_id,class_id,created_by) values(?,?,?)",headTeacherA,classA,admin);
    db.update("insert into training_admin_class_scope(user_id,class_id,created_by) values(?,?,?)",headTeacherB,classA,admin);
    db.update("insert into employee(employee_no,name,batch_id,class_id,station_id,status,mentor_user_id,skill_mentor_user_id) values(?,?,?,?,?,'ACTIVE',?,?)",tag+"-01",tag+"-01",batch,classA,stationA,techManager,skillMentor);staffedEmployee=last();
    db.update("insert into employee(employee_no,name,batch_id,status) values(?,?,?,'ACTIVE')",tag+"-02",tag+"-02",batch);unstaffedEmployee=last();
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  @Test void eightDimensionSchemeScoresSkillAndTechManagersSeparately(){
    long template=evaluations.createTemplate(template(tag+"-8d",true,"50",true,"50",false,"0",false)).data();
    assertThat(db.queryForObject("select dimension_version from evaluation_template where id=?",Integer.class,template)).isEqualTo(2);
    long scheme=evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(template,batch,month,null,true,null,null)).data();
    assertThat(db.queryForObject("select dimension_version from score_scheme where id=?",Integer.class,scheme)).isEqualTo(2);

    long employeeWithClass=staffedEmployee;
    assertThat(db.queryForList("select reviewer_user_id from evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id where t.employee_id=? and t.period_month=? and t.component_type='SKILL_MENTOR' and r.status='ACTIVE'",Long.class,employeeWithClass,month.atDay(1))).containsExactly(skillMentor);
    assertThat(db.queryForList("select reviewer_user_id from evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id where t.employee_id=? and t.period_month=? and t.component_type='TECH_MANAGER' and r.status='ACTIVE'",Long.class,employeeWithClass,month.atDay(1))).containsExactly(techManager);
    assertThat(db.queryForObject("select count(*) from evaluation_rating_task where employee_id=? and period_month=? and component_type='CLASS_TEACHER'",Integer.class,employeeWithClass,month.atDay(1))).isZero();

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
    assertThat(classTeacher.get("status")).isEqualTo("DISABLED");
    assertThat(classTeacher.get("weightedScore")).isNull();
  }

  @Test void classTeacherIsAssignedByEmployeeClassAndAveragesMultipleTeachers(){
    long template=evaluations.createTemplate(template(tag+"-ct",false,"0",false,"0",true,"100",false)).data();
    evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(template,batch,classMonth,null,true,null,null));

    assertThat(db.queryForList("select reviewer_user_id from evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id where t.employee_id=? and t.period_month=? and t.component_type='CLASS_TEACHER' and r.status='ACTIVE' order by reviewer_user_id",Long.class,staffedEmployee,classMonth.atDay(1)))
      .containsExactlyInAnyOrder(headTeacherA,headTeacherB);
    Map<String,Object> exceptions=assignments.exceptions("MONTH",classMonth,null,false);
    @SuppressWarnings("unchecked") List<Map<String,Object>> items=(List<Map<String,Object>>)exceptions.get("items");
    assertThat(items.stream().filter(x->((Number)x.get("employee_id")).longValue()==unstaffedEmployee&&"CLASS_TEACHER".equals(x.get("component_type"))).toList())
      .singleElement().satisfies(x->assertThat(x.get("exceptionType")).isEqualTo(EvaluationAssignmentService.UNASSIGNED));

    login(headTeacherA);
    evaluations.submitManual("CLASS_TEACHER",staffedEmployee,classMonth,null,new BigDecimal("80"),"班主任甲评分");
    login(headTeacherB);
    evaluations.submitManual("CLASS_TEACHER",staffedEmployee,classMonth,null,new BigDecimal("90"),"班主任乙评分");
    login(admin);

    Map<String,Object> detail=evaluation.monthlyDetail(staffedEmployee,classMonth);
    assertThat(detail.get("finalScore")).isEqualTo(new BigDecimal("85.00"));
    assertThat((List<?>)detail.get("missingItems")).isEmpty();
    assertThat(db.queryForObject("select class_teacher_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",BigDecimal.class,staffedEmployee,classMonth.toString())).isEqualByComparingTo("85");
  }

  @Test void classTeacherCountsTowardWeightValidation(){
    assertThatThrownBy(()->evaluations.createTemplate(template(tag+"-bad",true,"50",true,"50",true,"20",false)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("权重");
    long ok=evaluations.createTemplate(template(tag+"-good",true,"50",true,"50",false,"0",false)).data();
    assertThat(ok).isPositive();
  }

  @Test void areaManagerIsAssignedByStationScopeAndUnstaffedEmployeeBecomesException(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,defense_enabled,defense_weight,defense_scope,area_manager_enabled,area_manager_weight,area_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,bonus_cap,deduction_cap,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,false,0,false,0,false,0,'MONTH',true,100,100,false,0,100,10,10,?)
      """,batch,areaMonth.atDay(1),admin);
    assignments.generateMonth(areaMonth,areaMonth.atEndOfMonth().atTime(23,59,59),admin);

    assertThat(db.queryForList("select reviewer_user_id from evaluation_rating_reviewer r join evaluation_rating_task t on t.id=r.task_id where t.employee_id=? and t.period_month=? and t.component_type='AREA_MANAGER' and r.status='ACTIVE'",Long.class,staffedEmployee,areaMonth.atDay(1))).containsExactly(areaManagerA);

    login(areaManagerA);
    evaluations.submitManual("AREA_MANAGER",staffedEmployee,areaMonth,null,new BigDecimal("88"),"区域经理评分");
    login(admin);
    Map<String,Object> detail=evaluation.monthlyDetail(staffedEmployee,areaMonth);
    assertThat(detail.get("finalScore")).isEqualTo(new BigDecimal("88.00"));
    assertThat((List<?>)detail.get("missingItems")).isEmpty();

    Map<String,Object> exceptions=assignments.exceptions("MONTH",areaMonth,null,false);
    @SuppressWarnings("unchecked") List<Map<String,Object>> items=(List<Map<String,Object>>)exceptions.get("items");
    assertThat(items.stream().filter(x->((Number)x.get("employee_id")).longValue()==unstaffedEmployee&&"AREA_MANAGER".equals(x.get("component_type"))).toList())
      .singleElement().satisfies(x->assertThat(x.get("exceptionType")).isEqualTo(EvaluationAssignmentService.UNASSIGNED));
  }

  @Test void legacySixDimensionSchemeIsNoLongerMatchedOrAssigned(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,defense_enabled,defense_weight,defense_scope,bonus_cap,deduction_cap,created_by)
      values(?,'MONTH',1,1,'PUBLISHED',?,false,0,false,0,true,100,100,false,0,false,0,false,0,'MONTH',10,10,?)
      """,batch,legacyMonth.atDay(1),admin);
    assertThatThrownBy(()->evaluation.schemeFor(staffedEmployee,legacyMonth))
      .isInstanceOf(BusinessException.class).hasMessageContaining("没有已发布的评分方案");
    assignments.generateMonth(legacyMonth,legacyMonth.atEndOfMonth().atTime(23,59,59),admin);
    assertThat(db.queryForObject("select count(*) from evaluation_rating_task where employee_id in (?,?) and period_month=?",Integer.class,staffedEmployee,unstaffedEmployee,legacyMonth.atDay(1))).isZero();
  }

  @Test void legacySixDimensionSchemeCannotWriteNewDraft(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,defense_enabled,defense_weight,defense_scope,bonus_cap,deduction_cap,created_by)
      values(?,'MONTH',1,1,'PUBLISHED',?,false,0,false,0,true,100,100,false,0,false,0,false,0,'MONTH',10,10,?)
      """,batch,legacyMonth.atDay(1),admin);
    var scheme=db.queryForMap("select * from score_scheme where batch_id=? and period_type='MONTH' and dimension_version=1 order by id desc limit 1",batch);
    assertThatThrownBy(()->evaluation.generateMonth(staffedEmployee,legacyMonth,scheme,null))
      .isInstanceOf(BusinessException.class).hasMessageContaining("八维");
  }

  @Test void legacyDraftCannotBeRefreshedOrPublished(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,defense_enabled,defense_weight,defense_scope,bonus_cap,deduction_cap,created_by)
      values(?,'MONTH',1,2,'PUBLISHED',?,false,0,false,0,true,100,100,false,0,false,0,false,0,'MONTH',10,10,?)
      """,batch,legacyMonth.atDay(1),admin);
    long legacyScheme=db.queryForObject("select id from score_scheme where batch_id=? and period_type='MONTH' and dimension_version=1 order by id desc limit 1",Long.class,batch);
    db.update("insert into score_summary(employee_id,summary_type,period_key,scheme_id,version,status) values(?,'MONTH',?,?,1,'DRAFT')",staffedEmployee,legacyMonth.toString(),legacyScheme);
    long draft=last();
    assertThatThrownBy(()->evaluation.refreshDraft(draft)).isInstanceOf(BusinessException.class).hasMessageContaining("旧六维");
    assertThatThrownBy(()->evaluation.refreshDraftIfPresent(staffedEmployee,legacyMonth)).isInstanceOf(BusinessException.class).hasMessageContaining("旧六维");
    assertThatThrownBy(()->evaluations.publish(draft,new EvaluationController.PublishRequest(null,null))).isInstanceOf(BusinessException.class).hasMessageContaining("旧六维");
    assertThat(db.queryForObject("select status from score_summary where id=?",String.class,draft)).isEqualTo("DRAFT");
  }

  @Test void eightDimensionDraftStillRefreshes(){
    long templateId=evaluations.createTemplate(template(tag+"-ok",false,"0",true,"100",false,"0",false)).data();
    long schemeId=evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(templateId,batch,month,null,false,null,null)).data();
    long draft=evaluation.generateMonth(staffedEmployee,month,evaluation.schemeById(schemeId),null);
    assertThat(draft).isPositive();
    evaluation.refreshDraft(draft);
    assertThat(db.queryForObject("select status from score_summary where id=?",String.class,draft)).isEqualTo("DRAFT");
    assertThat(db.queryForObject("select scheme_id from score_summary where id=?",Long.class,draft)).isEqualTo(schemeId);
  }
}
