package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.sql.Statement;
import java.time.YearMonth;
import java.util.*;

import static org.assertj.core.api.Assertions.*;

/**
 * 绩效等级比例配置（V85）：按周期类型全局默认 + 批次覆盖，命中顺序「批次 → 全局 → 20/70/10」。
 * <p>用例覆盖三件事：命中顺序、发布结算是否真的用了配置、配置本身的口径校验与权限。
 * <p>需要独立 MySQL 库：设置 PERFORMANCE_RATIO_TEST_DB_URL 后运行。
 */
@SpringBootTest
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named="PERFORMANCE_RATIO_TEST_DB_URL",matches=".+")
class PerformanceRatioConfigIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("PERFORMANCE_RATIO_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired PerformanceRatioService ratios;
  @Autowired PerformanceRatioController controller;
  @Autowired PerformanceSettlementService settlement;
  @Autowired QuarterlyPerformanceService quarterly;
  @Autowired PermissionService permissions;
  @Autowired org.springframework.test.web.servlet.MockMvc mvc;

  String tag;
  long admin,batch,scheme;
  final YearMonth month=YearMonth.of(2027,9),nextMonth=YearMonth.of(2027,10);

  BigDecimal d(String value){return new BigDecimal(value);}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  void login(long id){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  PerformanceRatioController.Configuration config(String periodType,Long batchId,String a,String b,String c){return new PerformanceRatioController.Configuration(periodType,batchId,d(a),d(b),d(c));}

  @BeforeEach void fixture(){
    tag="prc-"+UUID.randomUUID().toString().substring(0,8);admin=user("SUPER_ADMIN");login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    scheme=insert("insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,station_enabled,station_weight,training_enabled,training_weight,created_by) values(?,'MONTH',2,1,'PUBLISHED','2027-01-01',false,0,false,0,false,0,false,0,false,0,?)",batch,admin);
    // 全局默认行是全库共享的：每个用例先清空，避免上一次运行的残留把「兜底 20/70/10」的断言带偏。
    db.update("delete from performance_ratio_config where talent_batch_id=0");
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();}

  long user(String role){
    long id=insert("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+role+UUID.randomUUID().toString().substring(0,6),tag+role,role);
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);
    return id;
  }

  long insert(String sql,Object...args){
    var key=new GeneratedKeyHolder();
    db.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s;},key);
    return key.getKey().longValue();
  }

  long person(String suffix){
    db.update("insert into employee(employee_no,name,batch_id,status) values(?,?,?,'ACTIVE')",tag+suffix,tag+"-姓名"+suffix,batch);
    return last();
  }

  /** 直接落一条已发布成绩：结算只认 PUBLISHED + 有效综合分，不需要走完整评分链路。 */
  void published(long employee,String type,String period,String score){
    db.update("insert into score_summary(employee_id,summary_type,period_key,version,scheme_id,final_score,status,published_at) values(?,?,?,1,?,?,'PUBLISHED',now())",employee,type,period,scheme,d(score));
  }

  BigDecimal groupRatio(String periodType,Object periodValue,String column){
    String table="QUARTER".equals(periodType)?"quarterly_performance_group":"monthly_performance_group";
    String periodColumn="QUARTER".equals(periodType)?"quarter_key":"period_month";
    return db.queryForObject("select "+column+" from "+table+" where talent_batch_id=? and "+periodColumn+"=? and version=1",BigDecimal.class,batch,periodValue);
  }

  @Test void batchOverrideThenGlobalThenFallbackDecideTheSettledGroup(){
    var people=List.of(person("01"),person("02"),person("03"),person("04"));
    String[] scores={"90","80","70","60"};
    for(int i=0;i<people.size();i++)published(people.get(i),"MONTH",month.toString(),scores[i]);

    // 没有任何配置：仍按历史默认 20/70/10 结算，老行为不退化。
    assertThat(ratios.ratiosOf("MONTH",batch)).containsExactly(d("20"),d("70"),d("10"));
    assertThat(settlement.settleMonth(batch,month,false,null)).containsEntry("targets",List.of(1,3,0));
    assertThat(groupRatio("MONTH",month.atDay(1),"ratio_a")).isEqualByComparingTo("20");

    // 全局默认改 50/50/0：下一个月新建的组按新比例，已发布的 9 月不动。
    controller.save(config("MONTH",null,"50","50","0"));
    for(int i=0;i<people.size();i++)published(people.get(i),"MONTH",nextMonth.toString(),scores[i]);
    assertThat(settlement.settleMonth(batch,nextMonth,false,null)).containsEntry("targets",List.of(2,2,0)).containsEntry("actual",List.of(2,2,0));
    assertThat(groupRatio("MONTH",nextMonth.atDay(1),"ratio_a")).isEqualByComparingTo("50");
    assertThat(groupRatio("MONTH",month.atDay(1),"ratio_a")).isEqualByComparingTo("20");

    // 批次覆盖优先于全局，季度走自己的配置而不是借用月度。
    var quarter="2027-Q4";
    controller.save(config("QUARTER",batch,"30","60","10"));
    assertThat(ratios.resolve("QUARTER",batch)).containsEntry("source","BATCH");
    assertThat((BigDecimal)ratios.resolve("QUARTER",batch).get("ratio_a")).isEqualByComparingTo("30");
    assertThat(quarterly.defaults(batch,quarter)).containsEntry("source","BATCH");
    assertThat((BigDecimal)quarterly.defaults(batch,quarter).get("ratio_b")).isEqualByComparingTo("60");
    for(long employee:people)published(employee,"QUARTER",quarter,"80");
    settlement.settleQuarter(batch,quarter,false,null);
    assertThat(groupRatio("QUARTER",quarter,"ratio_b")).isEqualByComparingTo("60");
  }

  @Test void removingAnOverrideFallsBackToTheGlobalDefaultAndIsAudited(){
    controller.save(config("MONTH",null,"40","50","10"));
    controller.save(config("MONTH",batch,"10","80","10"));
    assertThat(ratios.resolve("MONTH",batch)).containsEntry("source","BATCH");
    assertThat((BigDecimal)ratios.resolve("MONTH",batch).get("ratio_a")).isEqualByComparingTo("10");

    controller.remove("MONTH",batch);
    assertThat(ratios.resolve("MONTH",batch)).containsEntry("source","CONFIG");
    assertThat((BigDecimal)ratios.resolve("MONTH",batch).get("ratio_a")).isEqualByComparingTo("40");
    assertThat(db.queryForObject("select count(*) from operation_log where action='SAVE_PERFORMANCE_RATIO' and target_id=?",Integer.class,batch)).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from operation_log where action='DELETE_PERFORMANCE_RATIO' and target_id=?",Integer.class,batch)).isEqualTo(1);
    assertThatThrownBy(()->controller.remove("MONTH",batch)).isInstanceOf(BusinessException.class).hasMessageContaining("没有单独的绩效比例配置");
  }

  @Test void ratiosMustAddUpToHundredAndOnlyManagersMayChangeThem()throws Exception{
    assertThatThrownBy(()->controller.save(config("MONTH",null,"40","40","10")))
      .isInstanceOf(BusinessException.class).hasMessageContaining("合计为 100%");
    assertThatThrownBy(()->controller.save(config("MONTH",null,"-10","100","10")))
      .isInstanceOf(BusinessException.class).hasMessageContaining("合计为 100%");
    assertThatThrownBy(()->controller.save(config("YEAR",null,"20","70","10")))
      .isInstanceOf(BusinessException.class).hasMessageContaining("周期类型只能是");
    assertThatThrownBy(()->controller.save(config("MONTH",99999999L,"20","70","10")))
      .isInstanceOf(BusinessException.class).hasMessageContaining("培养批次不存在");
    assertThatThrownBy(()->controller.remove("MONTH",0))
      .isInstanceOf(BusinessException.class).hasMessageContaining("全局默认比例不能删除");

    long mentor=user("MENTOR");login(mentor);
    assertThatThrownBy(()->controller.overview()).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThatThrownBy(()->controller.save(config("MONTH",null,"20","70","10"))).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    login(admin);
    assertThat(ratios.ratiosOf("MONTH",batch)).containsExactly(d("20"),d("70"),d("10"));
    // 走一次真实 HTTP：确认 /performance/ratios 不会被 /performance/{id} 这条路径抢走。
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/evaluation/performance/ratios")
        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(SecurityContextHolder.getContext().getAuthentication())))
      .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
  }
}
