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

/** 需要独立 MySQL 库：设置 ADJUSTMENT_TEST_DB_URL 后运行。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class EvaluationAssignmentExceptionsIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController evaluations;
  @Autowired EvaluationAssignmentService assignments;
  @Autowired PermissionService permissions;
  long admin,mentorA,mentorB,trainingAdmin,batch,assignedEmployee,unassignedEmployee,monthScheme,quarterScheme,classItem;
  String tag;
  final YearMonth month=YearMonth.of(2027,5);
  final String quarter="2027-Q2";

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  long user(String suffix,String role){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+suffix,tag+suffix,role);
    long id=last();db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);return id;
  }
  List<Map<String,Object>> exceptionsOf(Map<String,Object> result,long employeeId,String component){
    @SuppressWarnings("unchecked") List<Map<String,Object>> items=(List<Map<String,Object>>)result.get("items");
    return items.stream().filter(x->((Number)x.get("employee_id")).longValue()==employeeId&&component.equals(x.get("component_type"))).toList();
  }

  @BeforeEach void fixture(){
    tag="ex-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("a","ADMIN");mentorA=user("m1","MENTOR");mentorB=user("m2","MENTOR");trainingAdmin=user("t","TRAINING_ADMIN");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into dictionary_item(type_code,item_value,label,sort_order,enabled) values('CLASS',?,?,1,true)",tag+"-C",tag+"-C");classItem=last();
    db.update("insert into training_admin_class_scope(user_id,class_id,created_by) values(?,?,?)",trainingAdmin,classItem,admin);
    db.update("insert into employee(employee_no,name,batch_id,class_id,status,mentor_user_id) values(?,?,?,?,'ACTIVE',?)",tag+"-01",tag+"-01",batch,classItem,mentorA);assignedEmployee=last();
    db.update("insert into employee(employee_no,name,batch_id,status) values(?,?,?,'ACTIVE')",tag+"-02",tag+"-02",batch);unassignedEmployee=last();
    // 八维方案：技管老师评价（取 mentor_user_id）+ 班主任评价（按员工班级绑定培训管理员）各占 50%。
    // 旧六维的 mentor_*/training_* 列仍为 NOT NULL 且无默认值，八维口径下显式写 0。
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,defense_enabled,defense_weight,defense_scope,bonus_cap,deduction_cap,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,false,0,false,0,true,50,100,true,50,100,false,0,'MONTH',10,10,?)
      """,batch,month.atDay(1),admin);monthScheme=last();
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,effective_quarter,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,class_teacher_enabled,class_teacher_weight,class_teacher_max_score,defense_enabled,defense_weight,defense_scope,quarter_bonus_cap,quarter_deduction_cap,bonus_cap,deduction_cap,created_by)
      values(?,'QUARTER',2,2,'DRAFT',?,?,false,0,false,0,false,0,false,0,false,0,true,100,100,false,0,100,false,0,'QUARTER',10,10,10,10,?)
      """,batch,YearMonth.of(2027,4).atDay(1),quarter,admin);quarterScheme=last();
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  @Test void monthAutoAssignmentLeavesOnlyUnmatchedEmployeesInExceptionList(){
    assignments.generateMonth(month,month.atEndOfMonth().atTime(23,59,59));
    Map<String,Object> result=assignments.exceptions("MONTH",month,null,false);
    assertThat(exceptionsOf(result,assignedEmployee,"TECH_MANAGER")).isEmpty();
    assertThat(exceptionsOf(result,assignedEmployee,"CLASS_TEACHER")).isEmpty();
    assertThat(exceptionsOf(result,unassignedEmployee,"TECH_MANAGER")).singleElement()
      .satisfies(x->assertThat(x.get("exceptionType")).isEqualTo(EvaluationAssignmentService.UNASSIGNED));
    long techTaskId=db.queryForObject("select id from evaluation_rating_task where employee_id=? and period_month=? and component_type='TECH_MANAGER'",Long.class,unassignedEmployee,month.atDay(1));
    long classTaskId=db.queryForObject("select id from evaluation_rating_task where employee_id=? and period_month=? and component_type='CLASS_TEACHER'",Long.class,assignedEmployee,month.atDay(1));
    assertThat(db.queryForObject("select count(*) from evaluation_rating_reviewer where task_id=? and reviewer_user_id=? and status='ACTIVE'",Integer.class,classTaskId,trainingAdmin)).isEqualTo(1);
    assignments.assign(List.of(techTaskId),List.of(mentorB),"REPLACE",null,null);
    assertThat(exceptionsOf(assignments.exceptions("MONTH",month,null,false),unassignedEmployee,"TECH_MANAGER")).isEmpty();
    login(mentorB);
    evaluations.submitManual("TECH_MANAGER",unassignedEmployee,month,null,new BigDecimal("82"),"例外补人后提交");
    assertThat(db.queryForObject("select count(*) from monthly_evaluation where employee_id=? and evaluator_type='TECH_MANAGER' and evaluator_user_id=?",Integer.class,unassignedEmployee,mentorB)).isEqualTo(1);
  }

  @Test void quarterPublishAutoAssignsReviewersAndFixableExceptionCanSubmit(){
    evaluations.publishScheme(quarterScheme);
    Map<String,Object> result=assignments.exceptions("QUARTER",null,quarter,false);
    assertThat(exceptionsOf(result,assignedEmployee,"TECH_MANAGER")).isEmpty();
    assertThat(exceptionsOf(result,unassignedEmployee,"TECH_MANAGER")).singleElement()
      .satisfies(x->assertThat(x.get("exceptionType")).isEqualTo(EvaluationAssignmentService.UNASSIGNED));
    long taskId=db.queryForObject("select id from evaluation_quarter_rating_task where employee_id=? and period_key=? and component_type='TECH_MANAGER'",Long.class,unassignedEmployee,quarter);
    assignments.assignQuarter(List.of(taskId),List.of(mentorB),"REPLACE");
    assertThat(exceptionsOf(assignments.exceptions("QUARTER",null,quarter,false),unassignedEmployee,"TECH_MANAGER")).isEmpty();
    assertThat(db.queryForObject("select count(*) from evaluation_quarter_rating_reviewer where task_id=? and reviewer_user_id=? and status='ACTIVE'",Integer.class,taskId,mentorB)).isEqualTo(1);
    login(mentorB);
    evaluations.submitQuarterComponent("TECH_MANAGER",new EvaluationController.QuarterComponentRequest(unassignedEmployee,quarter,null,new BigDecimal("86"),"季度例外补人"));
    assertThat(db.queryForObject("select count(*) from quarter_evaluation where employee_id=? and evaluator_type='TECH_MANAGER' and evaluator_user_id=?",Integer.class,unassignedEmployee,mentorB)).isEqualTo(1);
    login(admin);
    assertThat(db.queryForObject("select count(*) from evaluation_quarter_rating_reviewer where task_id=? and status='ACTIVE'",Integer.class,db.queryForObject("select id from evaluation_quarter_rating_task where employee_id=? and period_key=? and component_type='TECH_MANAGER'",Long.class,assignedEmployee,quarter))).isEqualTo(1);
  }

  @Test void quarterScoringUsesAssignedReviewersAndRejectsUnassignedReviewer(){
    evaluations.publishScheme(quarterScheme);
    login(mentorB);
    Assertions.assertThrows(com.talent.platform.common.BusinessException.class,()->
      evaluations.submitQuarterComponent("TECH_MANAGER",new EvaluationController.QuarterComponentRequest(assignedEmployee,quarter,null,new BigDecimal("90"),"未被指派")));
    login(mentorA);
    evaluations.submitQuarterComponent("TECH_MANAGER",new EvaluationController.QuarterComponentRequest(assignedEmployee,quarter,null,new BigDecimal("90"),"已指派"));
    assertThat(db.queryForObject("select final_score from score_summary where employee_id=? and summary_type='QUARTER' and period_key=? and status='DRAFT'",BigDecimal.class,assignedEmployee,quarter)).isEqualByComparingTo("90.00");
  }
}
