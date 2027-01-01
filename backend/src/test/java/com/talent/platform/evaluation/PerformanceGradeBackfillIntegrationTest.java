package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.sql.Statement;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

/**
 * 历史期间「补算等级」：只补指定期间、按批次整批结算、任一人成绩未发布就不补，且留审计。
 * <p>需要独立 MySQL 库：设置 EVALUATION_BATCH_TEST_DB_URL 后运行（与结果中心批量发布用例共用同一套环境变量）。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="EVALUATION_BATCH_TEST_DB_URL",matches=".+")
class PerformanceGradeBackfillIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("EVALUATION_BATCH_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationController controller;
  @Autowired PermissionService permissions;

  String tag;
  long admin;
  final YearMonth month=YearMonth.of(2027,7),otherMonth=YearMonth.of(2027,6);

  BigDecimal d(String value){return new BigDecimal(value);}
  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  long insert(String sql,Object...args){
    var key=new GeneratedKeyHolder();
    db.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s;},key);
    return key.getKey().longValue();
  }

  @BeforeEach void fixture(){
    tag="bck-"+UUID.randomUUID().toString().substring(0,8);
    insert("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag+"-a",tag+"-a");
    admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'ADMIN',true,?)",admin,admin);
    login(admin);
    db.update("delete from performance_ratio_config where talent_batch_id=0");
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  long batch(String suffix){
    db.update("insert into talent_batch(name) values(?)",tag+suffix);
    long id=last();
    insert("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,created_by) values(?,'MONTH',2,1,'PUBLISHED','2027-01-01',false,0,false,0,false,0,false,0,false,0,?)",id,admin);
    return id;
  }

  long person(long batch,String suffix){
    db.update("insert into employee(employee_no,name,batch_id,status) values(?,?,?,'ACTIVE')",tag+suffix,tag+"-姓名"+suffix,batch);
    return last();
  }

  /** 直接造一条已发布成绩，模拟「当年只发了成绩、没有等级」的历史期间。 */
  long summary(long employee,String status,YearMonth period,String score){
    long scheme=db.queryForObject("select id from score_scheme where batch_id=(select batch_id from employee where id=?) order by id desc limit 1",Long.class,employee);
    db.update("insert into score_summary(employee_id,summary_type,period_key,version,scheme_id,final_score,status,published_at) values(?,'MONTH',?,1,?,?,?,now())",employee,period.toString(),scheme,d(score),status);
    return last();
  }

  String grade(long employee,YearMonth period){
    return db.queryForObject("select m.grade from monthly_performance_member m join monthly_performance_group g on g.id=m.group_id join score_summary s on s.id=m.summary_id where s.employee_id=? and s.period_key=? and g.status='PUBLISHED'",String.class,employee,period.toString());
  }

  int groups(long batch){
    return db.queryForObject("select count(*) from monthly_performance_group where talent_batch_id=?",Integer.class,batch);
  }

  @Test void backfillsOnlyTheRequestedPeriodAndLeavesAnAudit(){
    long target=batch("-目标"),other=batch("-其他");
    long first=person(target,"01"),second=person(target,"02");
    summary(first,"PUBLISHED",month,"90");summary(second,"PUBLISHED",month,"80");
    long outsider=person(other,"03");summary(outsider,"PUBLISHED",otherMonth,"70");

    Map<String,Object> result=controller.backfillGrades("MONTH",month,null,target).data();

    assertThat(result).containsEntry("backfilled",1);
    assertThat(grade(first,month)).isEqualTo("A");assertThat(grade(second,month)).isEqualTo("B");
    assertThat(groups(target)).isEqualTo(1);
    // 另一个期间不参与本次补算，仍然是「有成绩没等级」。
    assertThat(groups(other)).isZero();
    assertThat(db.queryForObject("select count(*) from operation_log where action='BACKFILL_PERFORMANCE_GRADE' and target_id=?",Integer.class,target)).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from operation_log where action='BACKFILL_PERFORMANCE_GRADE' and target_id=?",Integer.class,other)).isZero();
    // 再点一次没有可补的期间，直接拒绝，不会重复开组。
    assertThatThrownBy(()->controller.backfillGrades("MONTH",month,null,target)).isInstanceOf(BusinessException.class).hasMessageContaining("没有待补算等级");
    assertThat(groups(target)).isEqualTo(1);
  }

  @Test void unsettledCohortMemberBlocksBackfillInsteadOfHalfGrading(){
    long target=batch("-待齐");
    long first=person(target,"01"),second=person(target,"02");
    summary(first,"PUBLISHED",month,"90");summary(second,"DRAFT",month,"80");

    assertThatThrownBy(()->controller.backfillGrades("MONTH",month,null,target))
      .isInstanceOf(BusinessException.class).hasMessageContaining("整批未发布").hasMessageContaining("姓名02");
    assertThat(groups(target)).isZero();
    assertThat(db.queryForObject("select count(*) from operation_log where action='BACKFILL_PERFORMANCE_GRADE' and target_id=?",Integer.class,target)).isZero();
  }

  @Test void onlyAdministratorsMayBackfillHistory(){
    long target=batch("-权限");summary(person(target,"01"),"PUBLISHED",month,"90");
    long trainer=insert("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','TRAINING_ADMIN',false)",tag+"-t",tag+"-t");
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'TRAINING_ADMIN',true,?)",trainer,trainer);
    login(trainer);

    assertThatThrownBy(()->controller.backfillGrades("MONTH",month,null,null)).isInstanceOf(BusinessException.class).hasMessageContaining("仅管理员");
    assertThat(groups(target)).isZero();
  }
}
