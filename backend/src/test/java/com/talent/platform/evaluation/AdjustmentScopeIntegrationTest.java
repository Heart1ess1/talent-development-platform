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

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

/** 参与范围（全部/板块/批次/班级/手选及其组合）与发布快照，需设置 ADJUSTMENT_TEST_DB_URL。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class AdjustmentScopeIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired AdjustmentService service;
  @Autowired PermissionService permissions;
  long admin,batch,batch2,unit1,unit2,class1,class2,employeeA,employeeB,employeeC,employeeD,employeeE,category;
  String tag,period="2027-06";

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  long employee(long batchId,long unitId,long classId,String suffix){
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,class_id,status) values(?,?,?,?,?,'ACTIVE')",tag+"-"+suffix,tag+"-"+suffix,batchId,unitId,classId);
    return last();
  }

  @BeforeEach void fixture(){
    tag="sc-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag,tag);admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'ADMIN',true,?)",admin,admin);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag+"-1");batch=last();
    db.update("insert into talent_batch(name) values(?)",tag+"-2");batch2=last();
    db.update("insert into business_unit(name) values(?)",tag+"-BU1");unit1=last();
    db.update("insert into business_unit(name) values(?)",tag+"-BU2");unit2=last();
    db.update("insert into dictionary_item(type_code,item_value,label) values('CLASS',?,?)",tag+"-C1",tag+"-C1");class1=last();
    db.update("insert into dictionary_item(type_code,item_value,label) values('CLASS',?,?)",tag+"-C2",tag+"-C2");class2=last();
    employeeA=employee(batch,unit1,class1,"A");employeeB=employee(batch,unit1,class2,"B");employeeC=employee(batch,unit2,class1,"C");employeeD=employee(batch,unit2,class2,"D");employeeE=employee(batch2,unit1,class1,"E");
    for(long target:List.of(batch,batch2))
      db.update("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_scope,created_by) values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,true,100,100,false,0,'MONTH',?)",target,YearMonth.parse(period).atDay(1),admin);
    db.update("insert into evaluation_adjustment_category(adjust_type,name,suggested_points,max_points,created_by,updated_by) values('BONUS',?,3,5,?,?)",tag+"-突出贡献",admin,admin);category=last();
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  private long task(AdjustmentService.Scope scope){return service.create(tag+"-任务","BONUS","MONTH",period,batch,null,3,"说明",List.of(category),scope,admin);}
  private int participants(long task){return db.queryForObject("select count(*) from adjustment_task_participant where task_id=?",Integer.class,task);}
  private void publish(long task){service.publish(task,0);}

  @Test void allScopeCoversEveryActiveEmployeeOfTheBatch(){
    long task=task(new AdjustmentService.Scope(true,List.of(),List.of(),List.of(),List.of()));
    assertThat(participants(task)).isEqualTo(4);
    publish(task);
    assertThat(participants(task)).isEqualTo(4);
    assertThat(service.task(task,false)).containsEntry("scope_mode","ALL");
  }

  @Test void singleBusinessUnitOnlySelectsThatUnit(){
    long task=task(new AdjustmentService.Scope(false,List.of(),List.of(unit1),List.of(),List.of()));
    publish(task);
    assertThat(participants(task)).isEqualTo(2);
    assertThat(db.queryForList("select employee_id from adjustment_task_participant where task_id=? order by employee_id",Long.class,task)).containsExactly(employeeA,employeeB);
    assertThat(service.task(task,false)).containsEntry("scope_mode","FILTER");
  }

  @Test void multipleBusinessUnitsAreUnioned(){
    long task=task(new AdjustmentService.Scope(false,List.of(),List.of(unit1,unit2),List.of(),List.of()));
    publish(task);
    assertThat(participants(task)).isEqualTo(4);
  }

  @Test void batchFilterCanReachAnotherBatch(){
    long task=task(new AdjustmentService.Scope(false,List.of(batch2),List.of(),List.of(),List.of()));
    publish(task);
    assertThat(participants(task)).isEqualTo(1);
    assertThat(db.queryForObject("select employee_id from adjustment_task_participant where task_id=?",Long.class,task)).isEqualTo(employeeE);
  }

  @Test void classFilterAndManualPickAreUnioned(){
    long task=task(new AdjustmentService.Scope(false,List.of(),List.of(),List.of(class2),List.of(employeeC)));
    publish(task);
    assertThat(participants(task)).isEqualTo(3);
    assertThat(db.queryForList("select employee_id from adjustment_task_participant where task_id=? order by employee_id",Long.class,task)).containsExactly(employeeB,employeeC,employeeD);
    assertThat(service.task(task,false)).containsEntry("scope_mode","FILTER+MANUAL");
  }

  @Test void publishFreezesTheLatestScopeMembers(){
    long task=task(new AdjustmentService.Scope(true,List.of(),List.of(),List.of(),List.of()));
    assertThat(participants(task)).isEqualTo(4);
    employee(batch,unit1,class1,"F");
    publish(task);
    assertThat(participants(task)).isEqualTo(5);
    assertThat(service.task(task,false)).containsEntry("participantCount",5);
  }

  @Test void emptyScopeIsRejected(){
    assertThatThrownBy(()->task(new AdjustmentService.Scope(false,List.of(),List.of(),List.of(),List.of()))).isInstanceOf(BusinessException.class).hasMessageContaining("参与范围");
    assertThatThrownBy(()->task(new AdjustmentService.Scope(false,List.of(),List.of(unit1),List.of(),List.of(999999L)))).isInstanceOf(BusinessException.class).hasMessageContaining("手动选择的员工");
  }

  @Test void previewReportsCountAndSample(){
    var preview=service.previewScope(batch,new AdjustmentService.Scope(false,List.of(),List.of(unit2),List.of(),List.of()),10);
    assertThat(preview.get("count")).isEqualTo(2);
    assertThat((List<?>)preview.get("employees")).hasSize(2);
  }

  @Test void employeeTaskListOnlyShowsPublishedTasksTheyParticipateIn(){
    long task=task(new AdjustmentService.Scope(false,List.of(),List.of(unit1),List.of(),List.of()));
    assertThat(service.myTasks(employeeA,"")).isEmpty();
    publish(task);
    var mine=service.myTasks(employeeA,"");
    assertThat(mine).hasSize(1);
    assertThat(mine.get(0)).containsEntry("id",task);
    assertThat((List<?>)mine.get(0).get("categories")).hasSize(1);
    assertThat(service.myTasks(employeeC,"")).isEmpty();
  }

  @Test void publishRejectsWhenScopeResolvesToNobody(){
    long task=task(new AdjustmentService.Scope(true,List.of(),List.of(),List.of(),List.of()));
    db.update("update employee set status='INACTIVE' where batch_id=?",batch);
    assertThatThrownBy(()->publish(task)).isInstanceOf(BusinessException.class).hasMessageContaining("参与范围");
    assertThat(db.queryForObject("select status from adjustment_task where id=?",String.class,task)).isEqualTo("DRAFT");
  }
}
