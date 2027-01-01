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

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 应用模板时的板块（V83）：模板只是规则、不绑定板块；同一批次同期间每个板块各应用一次、互不影响，
 * 老方案 business_unit_id 为空仍然不限板块、行为不变。
 * 需要独立 MySQL 库：设置 ADJUSTMENT_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class SchemeBusinessUnitIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationController controller;
  @Autowired EvaluationService evaluation;
  @Autowired PermissionService permissions;

  String tag;
  long admin,batch,unitA,unitB,employeeA,employeeB,template;
  final YearMonth month=YearMonth.of(2027,8);

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="bu-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag+"-a",tag+"-a");
    admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",admin,"ADMIN",admin);
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-城轨");unitA=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-机车");unitB=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status) values(?,?,?,?,'ACTIVE')",tag+"-A",tag+"-A",batch,unitA);employeeA=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status) values(?,?,?,?,'ACTIVE')",tag+"-B",tag+"-B",batch,unitB);employeeB=last();
    // 只启用定性评价（权重 100）的月度模板：应用时只复制规则，板块由 apply 指定。
    db.update("""
      insert into evaluation_template(name,status,dimension_version,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by,updated_by)
      values(?,'ACTIVE',2,false,0,false,0,false,0,false,0,false,0,true,100,100,1.00,?,?)
      """,tag+"-模板",admin,admin);
    template=last();
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  private long apply(Long unit){
    return controller.applyTemplate(new EvaluationController.ApplyTemplateRequest(template,batch,month,null,true,null,unit)).data();
  }

  private Long schemeOf(long employee){return ((Number)evaluation.schemeFor(employee,month).get("id")).longValue();}

  /** (a) 同批次两板块各应用一次：两份方案各自生效，员工按自己板块取方案，互不串场。 */
  @Test void twoBusinessUnitsApplySeparatelyWithoutCrossTalk(){
    long schemeA=apply(unitA);
    long schemeB=apply(unitB);

    assertThat(schemeOf(employeeA)).isEqualTo(schemeA);
    assertThat(schemeOf(employeeB)).isEqualTo(schemeB);
    // 两个板块各自发布，不能互相退役。
    assertThat(db.queryForObject("select status from score_scheme where id=?",String.class,schemeA)).isEqualTo("PUBLISHED");
    assertThat(db.queryForObject("select status from score_scheme where id=?",String.class,schemeB)).isEqualTo("PUBLISHED");
    assertThat(db.queryForObject("select business_unit_id from score_scheme where id=?",Long.class,schemeA)).isEqualTo(unitA);
    // 发布时自动生成的草稿也按各自板块的方案写入，员工不串场。
    assertThat(db.queryForObject("select scheme_id from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",Long.class,employeeA,month.toString())).isEqualTo(schemeA);
    assertThat(db.queryForObject("select scheme_id from score_summary where employee_id=? and summary_type='MONTH' and period_key=?",Long.class,employeeB,month.toString())).isEqualTo(schemeB);
  }

  /** (b) 同批次同期间同板块重复应用被拒，并给出中文提示。 */
  @Test void duplicateApplyForSameUnitIsRejected(){
    apply(unitA);

    assertThatThrownBy(()->apply(unitA))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("已经应用过方案").hasMessageContaining("不同板块可以各应用一次");
    // 换板块仍然可以应用，证明拒绝只针对同一板块。
    assertThat(apply(unitB)).isPositive();
  }

  /** (c) 老方案（business_unit_id 为空）不限板块，行为与改造前一致：可重复应用并继续被员工匹配到。 */
  @Test void legacySchemeWithoutBusinessUnitStillAppliesToEveryone(){
    long first=apply(null);
    assertThat(schemeOf(employeeA)).isEqualTo(first);
    assertThat(schemeOf(employeeB)).isEqualTo(first);

    // 改造前允许多次应用（每次生成新版本），空板块不做重复校验。
    long second=apply(null);
    assertThat(second).isNotEqualTo(first);
    assertThat(db.queryForObject("select status from score_scheme where id=?",String.class,first)).isEqualTo("RETIRED");
    assertThat(schemeOf(employeeA)).isEqualTo(second);
  }

  /** (e) 结果列表按板块过滤：筛城轨只出城轨员工，导出沿用同一批人。 */
  @Test void rosterFiltersByBusinessUnit(){
    apply(unitA);
    apply(unitB);

    var rows=controller.summaryRoster("MONTH",month,null,batch,unitA,null,null).data();
    assertThat(rows).extracting(row->row.get("employeeNo")).containsExactly(tag+"-A");
    var exportRows=controller.summaryRoster("MONTH",month,null,batch,unitB,null,null).data();
    assertThat(exportRows).extracting(row->row.get("employeeNo")).containsExactly(tag+"-B");
  }
}
