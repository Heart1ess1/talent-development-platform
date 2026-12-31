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
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * M2 落地验证：定性评价配置在真实 MySQL 上走完「新建 → 回读 → 编辑 → 复制 → 应用成方案」。
 * 需要独立 MySQL 库：设置 QUALITATIVE_TEST_DB_URL 后运行；未设置时与其它集成测试一样跳过。
 * <p>已在真实 MySQL 8.0.35 上验证通过（独立库 talent_it_qualitative，V78/V79 迁移成功）。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUALITATIVE_TEST_DB_URL",matches=".+")
class QualitativeTemplateConfigIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUALITATIVE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired EvaluationController evaluations;
  @Autowired PermissionService permissions;
  long admin,batch;
  String tag;

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  @BeforeEach void fixture(){
    tag="qt-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag,tag);
    admin=last();db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",admin,"ADMIN",admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();login(admin);
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  @Test void qualitativeConfigSurvivesCreateReadUpdateCopyAndApply(){
    long template=evaluations.createTemplate(request(tag,true,new BigDecimal("40"),dims("30","30","20","20"),roles(new String[]{"STATION_MANAGER","AREA_MANAGER"},new boolean[]{true,false}))).data();
    assertThat(db.queryForObject("select qualitative_enabled from evaluation_template where id=?",Boolean.class,template)).isTrue();
    assertThat(db.queryForObject("select qualitative_weight from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("40");
    assertThat(db.queryForObject("select qualitative_adjust_k from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("1.00");
    assertThat(db.queryForObject("select qualitative_due_day from evaluation_template where id=?",Integer.class,template)).isEqualTo(10);
    assertThat(db.queryForObject("select count(*) from evaluation_template_qualitative_dimension where template_id=?",Integer.class,template)).isEqualTo(4);
    assertThat(db.queryForObject("select count(*) from evaluation_template_qualitative_role where template_id=? and tag_enabled=true",Integer.class,template)).isEqualTo(1);

    Map<String,Object> detail=evaluations.template(template).data();
    assertThat((List<?>)detail.get("qualitativeDimensions")).hasSize(4);
    assertThat((List<?>)detail.get("qualitativeRoles")).hasSize(2);
    assertThat((List<?>)evaluations.templates().data().stream().filter(x->template==((Number)x.get("id")).longValue()).findFirst().orElseThrow().get("qualitativeDimensions")).hasSize(4);

    // 编辑为关闭：权重归零、子表清空（"未勾选必须留空"）。
    evaluations.updateTemplate(template,request(tag,false,BigDecimal.ZERO,List.of(),List.of(),false,new BigDecimal("100")));
    assertThat(db.queryForObject("select qualitative_enabled from evaluation_template where id=?",Boolean.class,template)).isFalse();
    assertThat(db.queryForObject("select qualitative_weight from evaluation_template where id=?",BigDecimal.class,template)).isEqualByComparingTo("0");
    assertThat(db.queryForObject("select qualitative_due_day from evaluation_template where id=?",Integer.class,template)).isNull();
    assertThat(db.queryForObject("select count(*) from evaluation_template_qualitative_dimension where template_id=?",Integer.class,template)).isZero();
    assertThat(db.queryForObject("select count(*) from evaluation_template_qualitative_role where template_id=?",Integer.class,template)).isZero();

    // 重新启用后复制模板：子表必须连带复制。
    evaluations.updateTemplate(template,request(tag,true,new BigDecimal("40"),dims("30","30","20","20"),roles(new String[]{"STATION_MANAGER","AREA_MANAGER"},new boolean[]{true,false})));
    long copy=evaluations.copyTemplate(template).data();
    assertThat(db.queryForObject("select qualitative_weight from evaluation_template where id=?",BigDecimal.class,copy)).isEqualByComparingTo("40");
    assertThat(db.queryForObject("select count(*) from evaluation_template_qualitative_dimension where template_id=?",Integer.class,copy)).isEqualTo(4);
    assertThat(db.queryForObject("select count(*) from evaluation_template_qualitative_role where template_id=?",Integer.class,copy)).isEqualTo(2);

    // 应用成方案：方案快照与方案子表都要带上定性配置。
    evaluations.applyTemplate(new EvaluationController.ApplyTemplateRequest(copy,batch,YearMonth.of(2027,5),null,false));
    Long scheme=db.queryForObject("select id from score_scheme where template_id=?",Long.class,copy);
    assertThat(db.queryForObject("select qualitative_enabled from score_scheme where id=?",Boolean.class,scheme)).isTrue();
    assertThat(db.queryForObject("select qualitative_weight from score_scheme where id=?",BigDecimal.class,scheme)).isEqualByComparingTo("40");
    assertThat(db.queryForObject("select qualitative_due_day from score_scheme where id=?",Integer.class,scheme)).isEqualTo(10);
    assertThat(db.queryForObject("select count(*) from score_scheme_qualitative_dimension where scheme_id=?",Integer.class,scheme)).isEqualTo(4);
    assertThat(db.queryForObject("select count(*) from score_scheme_qualitative_role where scheme_id=?",Integer.class,scheme)).isEqualTo(2);
    assertThat((List<?>)evaluations.scheme(scheme).data().get("qualitativeDimensions")).hasSize(4);
    assertThat(EvaluationService.componentsOf(evaluations.scheme(scheme).data())).contains("QUALITATIVE");
  }

  @Test void conflictedOrBadWeightTemplatesAreRejectedBeforeAnyWrite(){
    assertThat(assertThrows(BusinessException.class,()->evaluations.createTemplate(request(tag,true,new BigDecimal("40"),dims("30","30","20","20"),roles(new String[]{"STATION_MANAGER"},new boolean[]{false}),true,new BigDecimal("50")))).getMessage())
      .contains("站长 → 站长评价");
    assertThat(assertThrows(BusinessException.class,()->evaluations.createTemplate(request(tag,true,new BigDecimal("40"),dims("30","30","20","19"),roles(new String[]{"AREA_MANAGER"},new boolean[]{false})))).getMessage())
      .contains("定性评价四项子权重合计必须为100%");
    assertThat(assertThrows(BusinessException.class,()->evaluations.createTemplate(request(tag,true,new BigDecimal("41"),dims("30","30","20","20"),roles(new String[]{"AREA_MANAGER"},new boolean[]{false})))).getMessage())
      .contains("启用项权重之和必须为100");
    assertThat(db.queryForObject("select count(*) from evaluation_template where name like ?",Integer.class,tag+"%")).isZero();
  }

  /** 八维里只启用考试（默认 60%），其余留给定性评价，保证所选维度合计 100。 */
  private EvaluationController.TemplateRequest request(String name,boolean qualitativeEnabled,BigDecimal qualitativeWeight,List<EvaluationController.QualitativeDimensionRequest> dimensions,List<EvaluationController.QualitativeRoleRequest> roles){
    return request(name,qualitativeEnabled,qualitativeWeight,dimensions,roles,false);
  }

  private EvaluationController.TemplateRequest request(String name,boolean qualitativeEnabled,BigDecimal qualitativeWeight,List<EvaluationController.QualitativeDimensionRequest> dimensions,List<EvaluationController.QualitativeRoleRequest> roles,boolean stationEnabled){
    return request(name,qualitativeEnabled,qualitativeWeight,dimensions,roles,stationEnabled,new BigDecimal("60"));
  }

  /** 考试权重可调：关闭定性评价时考试须为 100；打开站长（10%）时考试须降到 50，才能让所选维度合计 100。 */
  private EvaluationController.TemplateRequest request(String name,boolean qualitativeEnabled,BigDecimal qualitativeWeight,List<EvaluationController.QualitativeDimensionRequest> dimensions,List<EvaluationController.QualitativeRoleRequest> roles,boolean stationEnabled,BigDecimal examWeight){
    BigDecimal hundred=new BigDecimal("100"),zero=BigDecimal.ZERO;
    return new EvaluationController.TemplateRequest(name,null,
      true,examWeight,hundred,false,zero,hundred,
      stationEnabled,stationEnabled?new BigDecimal("10"):zero,hundred,"AUTO_BY_DAYS",
      false,zero,hundred,
      null,null,null,hundred,hundred,null,null,"MONTH",hundred,hundred,
      false,zero,hundred,false,zero,hundred,false,zero,hundred,false,zero,hundred,
      qualitativeEnabled,qualitativeWeight,hundred,BigDecimal.ONE,10,dimensions,roles);
  }

  private static List<EvaluationController.QualitativeDimensionRequest> dims(String... weights){
    List<String> codes=QualitativeTemplateRules.dimensionCodes();
    List<EvaluationController.QualitativeDimensionRequest> rows=new java.util.ArrayList<>();
    for(int i=0;i<weights.length;i++)rows.add(new EvaluationController.QualitativeDimensionRequest(codes.get(i),null,new BigDecimal(weights[i])));
    return rows;
  }

  private static List<EvaluationController.QualitativeRoleRequest> roles(String[] codes,boolean[] tags){
    List<EvaluationController.QualitativeRoleRequest> rows=new java.util.ArrayList<>();
    for(int i=0;i<codes.length;i++)rows.add(new EvaluationController.QualitativeRoleRequest(codes[i],tags[i]));
    return rows;
  }
}
