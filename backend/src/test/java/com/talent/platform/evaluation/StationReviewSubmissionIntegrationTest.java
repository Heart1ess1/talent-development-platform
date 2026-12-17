package com.talent.platform.evaluation;

import com.talent.platform.security.PermissionService;
import com.talent.platform.station.StationResponsibilityService;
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

/** 站长评价提交与待办计数：单站长闭环、双站长一方提交后本人待办消失且整体等待、双方提交后取平均。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class StationReviewSubmissionIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController evaluations;
  @Autowired EvaluationAssignmentService assignments;
  @Autowired PermissionService permissions;
  @Autowired StationResponsibilityService responsibilities;
  long admin,managerA,managerB,soloManager,batch,doubleStation,singleStation,doubleEmployee,singleEmployee;
  String tag;
  final YearMonth month=YearMonth.of(2028,3);

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  long user(String suffix,String role){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+suffix,tag+suffix,role);
    long id=last();db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);return id;
  }
  List<Map<String,Object>> myPending(){return evaluations.monthlyCandidates(month,null,null,null,"MY_PENDING").data();}
  @SuppressWarnings("unchecked") Map<String,Object> stationComponent(Long employeeId){
    List<Map<String,Object>> components=(List<Map<String,Object>>)evaluation.monthlyDetail(employeeId,month).get("components");
    return components.stream().filter(x->"STATION".equals(x.get("code"))).findFirst().orElseThrow();
  }
  @SuppressWarnings("unchecked") List<Map<String,Object>> stationEntries(Long employeeId){
    return (List<Map<String,Object>>)stationComponent(employeeId).get("breakdown");
  }

  @BeforeEach void fixture(){
    tag="st-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("a","ADMIN");managerA=user("ma","STATION_MANAGER");managerB=user("mb","STATION_MANAGER");soloManager=user("ms","STATION_MANAGER");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into service_station(name) values(?)",tag+"-双人站");doubleStation=last();
    db.update("insert into service_station(name) values(?)",tag+"-单人站");singleStation=last();
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?),(?,?)",managerA,doubleStation,managerB,doubleStation);
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?)",soloManager,singleStation);
    db.update("insert into employee(employee_no,name,batch_id,station_id,status) values(?,?,?,?,'ACTIVE')",tag+"-01",tag+"-01",batch,doubleStation);doubleEmployee=last();
    db.update("insert into employee(employee_no,name,batch_id,station_id,status) values(?,?,?,?,'ACTIVE')",tag+"-02",tag+"-02",batch,singleStation);singleEmployee=last();
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,defense_enabled,defense_weight,defense_scope,bonus_cap,deduction_cap,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,true,100,false,0,false,0,'MONTH',10,10,?)
      """,batch,month.atDay(1),admin);
    assignments.generateMonth(month,month.atEndOfMonth().atTime(23,59,59),admin);
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  @Test void singleStationManagerSubmitClosesPendingCountImmediately(){
    login(soloManager);
    assertThat(myPending().stream().map(x->((Number)x.get("id")).longValue())).contains(singleEmployee);
    evaluations.submitManual("STATION",singleEmployee,month,singleStation,new BigDecimal("88"),"单站长提交");
    assertThat(myPending().stream().map(x->((Number)x.get("id")).longValue())).doesNotContain(singleEmployee);
    assertThat(evaluation.monthlyDetail(singleEmployee,month).get("finalScore")).isEqualTo(new BigDecimal("88.00"));
    Map<String,Object> entry=stationEntries(singleEmployee).get(0);
    assertThat(entry.get("status")).isEqualTo("SUBMITTED");
    assertThat(entry.get("submittedCount")).isEqualTo(1L);
  }

  @Test void firstStationManagerSubmitClearsOwnPendingWhileComponentWaitsForPeer(){
    login(managerA);
    assertThat(myPending().stream().map(x->((Number)x.get("id")).longValue())).contains(doubleEmployee);
    evaluations.submitManual("STATION",doubleEmployee,month,doubleStation,new BigDecimal("90"),"站长甲提交");
    // 本人待办立刻消失，整体仍为待评分（等另一位站长）。
    assertThat(myPending().stream().map(x->((Number)x.get("id")).longValue())).doesNotContain(doubleEmployee);
    Map<String,Object> component=stationComponent(doubleEmployee);
    assertThat(component.get("status")).isEqualTo("PENDING");
    Map<String,Object> entry=stationEntries(doubleEmployee).get(0);
    assertThat(entry.get("submittedCount")).isEqualTo(1L);
    assertThat(entry.get("reviewerCount")).isEqualTo(2);
    @SuppressWarnings("unchecked") List<Map<String,Object>> rows=(List<Map<String,Object>>)entry.get("evaluations");
    assertThat(rows.stream().filter(x->((Number)x.get("evaluatorId")).longValue()==managerA).findFirst().orElseThrow().get("status")).isEqualTo("SUBMITTED");
    assertThat(rows.stream().filter(x->((Number)x.get("evaluatorId")).longValue()==managerB).findFirst().orElseThrow().get("status")).isEqualTo("PENDING");

    // 另一位站长仍能看到自己的待办，提交后整体闭环并按两人平均计分。
    login(managerB);
    assertThat(myPending().stream().map(x->((Number)x.get("id")).longValue())).contains(doubleEmployee);
    evaluations.submitManual("STATION",doubleEmployee,month,doubleStation,new BigDecimal("80"),"站长乙提交");
    assertThat(myPending().stream().map(x->((Number)x.get("id")).longValue())).doesNotContain(doubleEmployee);
    Map<String,Object> detail=evaluation.monthlyDetail(doubleEmployee,month);
    assertThat(detail.get("finalScore")).isEqualTo(new BigDecimal("85.00"));
    Map<String,Object> closed=stationEntries(doubleEmployee).get(0);
    assertThat(closed.get("status")).isEqualTo("SUBMITTED");
    assertThat(closed.get("submittedCount")).isEqualTo(2L);
  }

  int activeReviewers(long employeeId,String component,long scopeId,long reviewer){
    Integer count=db.queryForObject("select count(*) from evaluation_rating_task t join evaluation_rating_reviewer r on r.task_id=t.id and r.status='ACTIVE' where t.employee_id=? and t.component_type=? and t.scope_id=? and r.reviewer_user_id=?",Integer.class,employeeId,component,scopeId,reviewer);
    return count==null?0:count;
  }

  @Test void revokingStationManagerReleasesOnlyUnsubmittedAssignments(){
    login(managerA);
    evaluations.submitManual("STATION",doubleEmployee,month,doubleStation,new BigDecimal("90"),"站长甲已提交");
    login(admin);
    var assignmentsToSave=List.of(
      new StationResponsibilityService.Assignment(doubleStation,"STATION_MANAGER",List.of(managerA)),
      new StationResponsibilityService.Assignment(singleStation,"STATION_MANAGER",List.of()));
    String reason="撤销站长乙与单人站站长";
    String baseline=String.valueOf(responsibilities.preview(new StationResponsibilityService.Change(assignmentsToSave,Map.of(),reason,null)).get("baselineHash"));
    responsibilities.save(new StationResponsibilityService.Change(assignmentsToSave,Map.of(),reason,baseline));

    // 已提交的评分分配保留，未提交的被停用，历史分数不回改。
    assertThat(activeReviewers(doubleEmployee,"STATION",doubleStation,managerA)).isEqualTo(1);
    assertThat(activeReviewers(doubleEmployee,"STATION",doubleStation,managerB)).isZero();
    assertThat(activeReviewers(singleEmployee,"STATION",singleStation,soloManager)).isZero();
    Map<String,Object> entry=stationEntries(doubleEmployee).get(0);
    assertThat(entry.get("reviewerCount")).isEqualTo(1);
    assertThat(entry.get("status")).isEqualTo("SUBMITTED");
    assertThat(evaluation.monthlyDetail(doubleEmployee,month).get("finalScore")).isEqualTo(new BigDecimal("90.00"));

    // 全部评分人被撤销的任务落到例外清单的 UNASSIGNED，等待管理员换人或重开方案。
    @SuppressWarnings("unchecked") List<Map<String,Object>> items=(List<Map<String,Object>>)assignments.exceptions("MONTH",month,null,true).get("items");
    assertThat(items).anyMatch(x->((Number)x.get("employee_id")).longValue()==singleEmployee&&"UNASSIGNED".equals(x.get("exceptionType")));
  }
}
