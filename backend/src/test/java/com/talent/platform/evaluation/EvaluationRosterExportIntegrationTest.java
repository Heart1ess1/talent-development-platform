package com.talent.platform.evaluation;

import com.talent.platform.master.QualitativeTagDictionary;
import com.talent.platform.security.PermissionService;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M6 结果导出（真实链路 + 真实迁移）：结果中心按场次导出时，定性评价的 raw / 板块均值 / k / 平衡后得分
 * 与正反向标签都必须出现在 Excel 里，且导出沿用评价管理权限（管理员 / 培训管理员）。
 * 需要独立 MySQL 库：设置 QUALITATIVE_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUALITATIVE_TEST_DB_URL",matches=".+")
class EvaluationRosterExportIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUALITATIVE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired EvaluationController controller;
  @Autowired PermissionService permissions;

  String tag;
  long admin,mentor,batch,unit,employee,positiveTag,negativeTag;
  final YearMonth month=YearMonth.of(2027,9);

  void login(long id){
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
  }

  long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  long user(String suffix,String role){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+suffix,tag+suffix,role);
    long id=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);
    return id;
  }

  @BeforeEach void fixture(){
    tag="qm6-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("-a","ADMIN");
    mentor=user("-m","MENTOR");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-板块");unit=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status) values(?,?,?,?,'ACTIVE')",tag+"-01",tag+"-01",batch,unit);
    employee=last();
    positiveTag=dictionaryItem(QualitativeTagDictionary.POSITIVE_TYPE,tag+"-主动担当",10);
    negativeTag=dictionaryItem(QualitativeTagDictionary.NEGATIVE_TYPE,tag+"-安全待加强",20);
    scheme();
    long task=task();
    db.update("insert into evaluation_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?)",task,mentor,admin);
    db.update("insert into qualitative_review(task_type,task_id,reviewer_user_id,total_score,revision) values('MONTH',?,?,'80.00',1)",task,mentor);
    long reviewId=last();
    db.update("insert into qualitative_review_tag(review_id,tag_item_id,tag_kind) values(?,?,'POSITIVE')",reviewId,positiveTag);
    db.update("insert into qualitative_review_tag(review_id,tag_item_id,tag_kind) values(?,?,'NEGATIVE')",reviewId,negativeTag);
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  private long dictionaryItem(String typeCode,String label,int sortOrder){
    db.update("insert into dictionary_item(type_code,item_value,label,sort_order,enabled) values(?,?,?,?,true)",typeCode,label,label,sortOrder);
    return last();
  }

  private void scheme(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,false,0,100,false,0,100,false,0,100,'MONTH',0,0,true,100,100,0.30,?)
      """,batch,month.atDay(1),admin);
  }

  private long task(){
    db.update("insert into evaluation_rating_task(employee_id,period_month,component_type,scope_id,status,created_by,updated_by) values(?,?,'QUALITATIVE',0,'ACTIVE',?,?)",employee,month.atDay(1),admin,admin);
    return last();
  }

  @Test void exportContainsQualitativeColumnsAndTags() throws Exception{
    evaluation.generateMonth(employee,month,evaluation.schemeFor(employee,month),null);
    var response=new MockHttpServletResponse();
    controller.exportRoster("MONTH",month,null,batch,null,null,null,response);

    assertThat(response.getContentType()).isEqualTo("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    assertThat(response.getHeader("Content-Disposition")).contains("filename*=UTF-8''").contains("2027-09.xlsx");
    try(var book=new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))){
      var sheet=book.getSheetAt(0);
      var head=sheet.getRow(0);
      var titles=new ArrayList<String>();
      for(int index=0;index<head.getLastCellNum();index++)titles.add(head.getCell(index).getStringCellValue());
      assertThat(titles).contains("综合分","豁免","核定标注","定性评价得分","定性评价权重(%)","定性原始分(raw)","定性板块均值","定性调整系数k","定性平衡后得分","正向标签","反向标签");
      // 九维 × 得分/权重 两组列 + 基础 12 列（含「豁免」「核定标注」） + 结尾 6 列
      assertThat(titles).hasSize(12+EvaluationService.EVALUATION_COMPONENTS.size()*2+6);

      var row=sheet.getRow(1);
      Map<String,Integer> index=new java.util.HashMap<>();
      for(int i=0;i<titles.size();i++)index.put(titles.get(i),i);
      var formatter=new DataFormatter();
      assertThat(formatter.formatCellValue(row.getCell(index.get("工号")))).isEqualTo(tag+"-01");
      // 单选一位评分人 80 分、板块仅此一人：raw = 板块均值 = 80，k=0.30 时平衡后仍为 80.00。
      assertThat(formatter.formatCellValue(row.getCell(index.get("定性原始分(raw)")))).isEqualTo("80");
      assertThat(formatter.formatCellValue(row.getCell(index.get("定性板块均值")))).isEqualTo("80");
      assertThat(formatter.formatCellValue(row.getCell(index.get("定性平衡后得分")))).isEqualTo("80");
      assertThat(formatter.formatCellValue(row.getCell(index.get("正向标签")))).isEqualTo(tag+"-主动担当");
      assertThat(formatter.formatCellValue(row.getCell(index.get("反向标签")))).isEqualTo(tag+"-安全待加强");
    }
  }

  @Test void exportRejectsReviewersWithoutManagePermission(){
    login(mentor);
    var response=new MockHttpServletResponse();
    assertThatThrownBy(()->controller.exportRoster("MONTH",month,null,batch,null,null,null,response))
      .isInstanceOf(AccessDeniedException.class);
    assertThat(response.getContentAsByteArray()).isEmpty();
  }

  /**
   * 反证用例：定性原始分 80 被人工核定为 66 后，导出九维得分列必须保持来源分 80，
   * 核定值只出现在新增的「核定标注」列（定性评价核定 66），综合分按核定后的 66 输出。
   * 修前没有该列，核定信息只能从综合分倒推。
   */
  @Test void exportAnnotatesManualOverrideWithoutChangingSourceScore() throws Exception{
    login(admin);
    evaluation.generateMonth(employee,month,evaluation.schemeFor(employee,month),null);
    controller.override("QUALITATIVE",new EvaluationController.OverrideRequest(employee,month,new BigDecimal("66"),"板块口径调整，人工核定"));
    long draft=db.queryForObject("select id from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",Long.class,employee,month.toString());
    controller.publish(draft,new EvaluationController.PublishRequest(null,null));

    var row=exportRow();
    assertThat(row.get("定性评价得分")).isEqualTo("80");
    assertThat(row.get("核定标注")).isEqualTo("定性评价核定 66");
    assertThat(new BigDecimal(row.get("综合分"))).isEqualByComparingTo("66");
  }

  /**
   * 反证用例：只有 V4 及更早的历史快照（组件没有 sourceScore 键）才回退读 effectiveScore；
   * 新快照只要存在 sourceScore 键就严格用它，哪怕值为空也不回退。
   */
  @Test void historicalSnapshotFallsBackToEffectiveScoreOnlyWhenSourceScoreKeyIsMissing() throws Exception{
    insertPublishedSummary(employee,"{\"legacy\":true,\"components\":[{\"code\":\"QUALITATIVE\",\"enabled\":true,\"weight\":100,\"effectiveScore\":88,\"weightedScore\":88}]}",new BigDecimal("88"));
    assertThat(exportRow().get("定性评价得分")).isEqualTo("88");

    db.update("update score_summary set component_snapshot=cast(? as json) where employee_id=? and summary_type='MONTH' and period_key=?",
      "{\"components\":[{\"code\":\"QUALITATIVE\",\"enabled\":true,\"weight\":100,\"sourceScore\":null,\"effectiveScore\":99}]}",employee,month.toString());
    assertThat(exportRow().get("定性评价得分")).isEmpty();
  }

  /** 直接落一份已发布汇总（模拟历史导入的旧快照），跳过后台算分链路。 */
  private void insertPublishedSummary(long target,String snapshot,BigDecimal finalScore){
    db.update("insert into score_summary(employee_id,summary_type,period_key,version,status,final_score,component_snapshot) values(?,'MONTH',?,1,'PUBLISHED',?,cast(? as json))",target,month.toString(),finalScore,snapshot);
  }

  /** 导出后按工号取出测试员工那一行。 */
  private Map<String,String> exportRow() throws Exception{
    var response=new MockHttpServletResponse();
    controller.exportRoster("MONTH",month,null,batch,null,null,null,response);
    try(var book=new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))){
      var sheet=book.getSheetAt(0);
      var head=sheet.getRow(0);
      List<String> titles=new ArrayList<>();
      for(int index=0;index<head.getLastCellNum();index++)titles.add(head.getCell(index).getStringCellValue());
      var formatter=new DataFormatter();
      for(int rowIndex=1;rowIndex<=sheet.getLastRowNum();rowIndex++){
        var row=sheet.getRow(rowIndex);
        if(row==null)continue;
        Map<String,String> item=new java.util.LinkedHashMap<>();
        for(int index=0;index<titles.size();index++)item.put(titles.get(index),formatter.formatCellValue(row.getCell(index)));
        if((tag+"-01").equals(item.get("工号")))return item;
      }
    }
    throw new IllegalStateException("导出结果里没有找到测试员工");
  }
}
