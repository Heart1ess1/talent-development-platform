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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** 需要独立 MySQL 库：设置 ADJUSTMENT_TEST_DB_URL 后运行。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class EvaluationTemplatePeriodIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationController evaluations;
  @Autowired PermissionService permissions;
  long admin,batch;
  String tag;

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  EvaluationController.TemplateRequest request(String name,String period,BigDecimal monthCap,BigDecimal quarterCap){
    return new EvaluationController.TemplateRequest(name,null,true,new BigDecimal("100"),new BigDecimal("100"),false,BigDecimal.ZERO,new BigDecimal("100"),false,BigDecimal.ZERO,new BigDecimal("100"),"AUTO_BY_DAYS",false,BigDecimal.ZERO,new BigDecimal("100"),null,null,null,monthCap,monthCap,period,quarterCap,quarterCap,false,null,null,false,null,null,false,null,null,false,null,null,false,BigDecimal.ZERO,new BigDecimal("100"),new BigDecimal("1.00"),List.of(),List.of());
  }

  @BeforeEach void fixture(){
    tag="tp-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag,tag);
    admin=last();db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",admin,"ADMIN",admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();login(admin);
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  @Test void monthlyTemplateOnlyPersistsMonthlyFields(){
    long template=evaluations.createTemplate(request(tag+"-month","MONTH",new BigDecimal("10"),new BigDecimal("99"))).data();
    assertThat(db.queryForObject("select bonus_cap from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("10");
    assertThat(db.queryForObject("select quarter_bonus_cap from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("0");
    assertThat(db.queryForObject("select quarter_deduction_cap from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("0");
    assertThat(db.queryForObject("select quarter_month1_weight from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("0");
    evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(template,batch,YearMonth.of(2027,6),null,false,null,null));
    Long scheme=db.queryForObject("select id from score_scheme where template_id=?",Long.class,template);
    assertThat(db.queryForObject("select period_type from score_scheme where id=?",String.class,scheme)).isEqualTo("MONTH");
    // 加减分上限属于本场配置（生成方案时填），不再从模板继承；月度方案只写月度上限，季度列按 0 留空。
    assertThat(db.queryForObject("select bonus_cap from score_scheme where id=?",BigDecimal.class,scheme)).isEqualByComparingTo("10");
    assertThat(db.queryForObject("select quarter_bonus_cap from score_scheme where id=?",BigDecimal.class,scheme)).isEqualByComparingTo("0");
    assertThat(db.queryForObject("select quarter_month1_weight from score_scheme where id=?",BigDecimal.class,scheme)).isEqualByComparingTo("0");
  }

  @Test void quarterlyTemplateOnlyPersistsQuarterlyFields(){
    long template=evaluations.createTemplate(request(tag+"-quarter","QUARTER",new BigDecimal("88"),new BigDecimal("12"))).data();
    assertThat(db.queryForObject("select quarter_bonus_cap from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("12");
    assertThat(db.queryForObject("select bonus_cap from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("0");
    assertThat(db.queryForObject("select deduction_cap from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("0");
    evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(template,batch,YearMonth.of(2027,7),"2027-Q3",false,null,null));
    Long scheme=db.queryForObject("select id from score_scheme where template_id=?",Long.class,template);
    assertThat(db.queryForObject("select period_type from score_scheme where id=?",String.class,scheme)).isEqualTo("QUARTER");
    assertThat(db.queryForObject("select quarter_bonus_cap from score_scheme where id=?",BigDecimal.class,scheme)).isEqualByComparingTo("10");
    assertThat(db.queryForObject("select bonus_cap from score_scheme where id=?",BigDecimal.class,scheme)).isEqualByComparingTo("0");
  }
}
