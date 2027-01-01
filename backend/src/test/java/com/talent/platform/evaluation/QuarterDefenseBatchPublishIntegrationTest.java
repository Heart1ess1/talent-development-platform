package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.PermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 季度答辩按场次「一键发布」的真实链路（真实库 + 真实迁移）：
 * ① 本场已录成绩一次发布完，未录入的人只进 notEntered 清单、不阻塞；
 * ② 任何一条已录成绩校验不通过就整场回滚（连校验写入的 VALID 也回滚），并返回「姓名（工号）：原因」清单；
 * ③ 已有有效成绩的人跳过、不算失败。
 * <p>②是原子性反证：改成逐条提交后，先校验通过的那条会留在 VALID/PUBLISHED，本用例立刻失败。
 * <p>需要独立 MySQL 库：设置 DEFENSE_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="DEFENSE_TEST_DB_URL",matches=".+")
class QuarterDefenseBatchPublishIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("DEFENSE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired DefenseController controller;
  @Autowired PermissionService permissions;

  String tag;
  long admin,batch,session;
  final String quarter="2027-Q4";

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="qdp-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag+"-a",tag+"-a");
    admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,'ADMIN',true,?)",admin,admin);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    // 只有季度答辩的季度方案（权重 100、满分 100），答辩场次对应 2027-Q4。
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,quarter_bonus_cap,quarter_deduction_cap,created_by)
      values(?,'QUARTER',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,false,0,100,false,0,100,true,100,100,'QUARTER',0,0,10,10,?)
      """,batch,EvaluationService.quarterStart(quarter).atDay(1),admin);
    db.update("insert into defense_session(talent_batch_id,stage_no,period_key,version,created_by) values(?,1,?,1,?)",batch,quarter,admin);
    session=last();
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  long person(String suffix){
    String no=tag+"-"+suffix,name=tag+"-姓名"+suffix;
    db.update("insert into employee(employee_no,name,batch_id,status) values(?,?,?,'ACTIVE')",no,name,batch);
    return last();
  }

  /** 造一条人工录入的答辩草稿；rawScore 传原文，便于构造越界成绩。 */
  void draft(long employee,String rawScore){
    String no=db.queryForObject("select employee_no from employee where id=?",String.class,employee);
    String name=db.queryForObject("select name from employee where id=?",String.class,employee);
    db.update("insert into defense_result(employee_id,employee_no,employee_name,period_month,session_id,raw_score,full_score,status,version,created_by) values(?,?,?,?,?,?,100,'DRAFT',1,?)",
      employee,no,name,EvaluationService.quarterEnd(quarter).atDay(1),session,rawScore,admin);
  }

  String status(long employee){
    var rows=db.queryForList("select status from defense_result where employee_id=? and session_id=? order by version desc,id desc limit 1",String.class,employee,session);
    return rows.isEmpty()?null:rows.get(0);
  }

  @SuppressWarnings("unchecked")
  @Test void publishesRecordedScoresAndListsNotEntered(){
    long first=person("01"),second=person("02"),missing=person("03");
    draft(first,"90");draft(second,"80");

    Map<String,Object> result=(Map<String,Object>)controller.publishSession(session).data();

    assertThat(result).containsEntry("published",2).containsEntry("skipped",0);
    assertThat((List<?>)result.get("notEntered")).hasSize(1);
    assertThat(((List<?>)result.get("notEntered")).get(0).toString()).contains(tag+"-姓名03",tag+"-03");
    assertThat(status(first)).isEqualTo("PUBLISHED");
    assertThat(status(second)).isEqualTo("PUBLISHED");
    assertThat(status(missing)).isNull();
  }

  @Test void oneInvalidScoreBlocksWholeSession(){
    long ready=person("01"),invalid=person("02");
    draft(ready,"90");draft(invalid,"150");

    assertThatThrownBy(()->controller.publishSession(session))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("本场次整批未发布")
      .hasMessageContaining(tag+"-姓名02")
      .hasMessageContaining(tag+"-02")
      .hasMessageContaining("分数必须在0至100.00之间");
    // 原子性：校验阶段写下的 VALID 也必须回滚，正常成绩仍是草稿、整场没有发布记录。
    assertThat(status(ready)).isEqualTo("DRAFT");
    assertThat(db.queryForObject("select count(*) from defense_result where session_id=? and status='PUBLISHED'",Integer.class,session)).isZero();
  }

  @SuppressWarnings("unchecked")
  @Test void alreadyPublishedScoresAreSkipped(){
    long published=person("01"),pending=person("02");
    db.update("insert into defense_result(employee_id,employee_no,employee_name,period_month,session_id,score,raw_score,full_score,status,version,created_by,published_at) values(?,?,?,?,?,90,90,100,'PUBLISHED',1,?,now())",
      published,tag+"-01",tag+"-姓名01",EvaluationService.quarterEnd(quarter).atDay(1),session,admin);
    draft(pending,"85");

    Map<String,Object> result=(Map<String,Object>)controller.publishSession(session).data();

    assertThat(result).containsEntry("published",1).containsEntry("skipped",1);
    assertThat(status(pending)).isEqualTo("PUBLISHED");
    assertThat(db.queryForObject("select count(*) from defense_result where session_id=? and status='PUBLISHED'",Integer.class,session)).isEqualTo(2);
  }
}
