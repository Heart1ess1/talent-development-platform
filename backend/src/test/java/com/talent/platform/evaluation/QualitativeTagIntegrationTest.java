package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.master.DictionaryController;
import com.talent.platform.master.QualitativeTagDictionary;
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

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * M5 画像标签（真实链路 + 真实迁移）：字典白名单、谁能打标签、正/反向各上限 5、覆盖写、
 * 标签不影响四维得分与综合分，以及画像与明细里的来源评分人。
 * 需要独立 MySQL 库：设置 QUALITATIVE_TEST_DB_URL 后运行。
 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="QUALITATIVE_TEST_DB_URL",matches=".+")
class QualitativeTagIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("QUALITATIVE_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EvaluationService evaluation;
  @Autowired QualitativeEvaluationService qualitative;
  @Autowired DictionaryController dictionaries;
  @Autowired PermissionService permissions;

  String tag;
  long admin,mentor,director,batch,unit,employeeA,taskA;
  final YearMonth month=YearMonth.of(2027,11);
  final List<Long> positive=new ArrayList<>(),negative=new ArrayList<>();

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

  /** 标签字典按 label 当 item_value，与「字典值管理」页面新增的口径一致。 */
  long dictionaryItem(String typeCode,String label,int sortOrder){
    db.update("insert into dictionary_item(type_code,item_value,label,sort_order,enabled) values(?,?,?,?,true)",typeCode,label,label,sortOrder);
    return last();
  }

  @BeforeEach void fixture(){
    tag="qm5-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("-a","ADMIN");
    mentor=user("-m","MENTOR");
    director=user("-d","TRAINING_DIRECTOR");
    login(admin);
    db.update("insert into talent_batch(name) values(?)",tag);batch=last();
    db.update("insert into business_unit(name,enabled) values(?,true)",tag+"-板块");unit=last();
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status,skill_mentor_user_id) values(?,?,?,?,'ACTIVE',?)",tag+"-01",tag+"-01",batch,unit,mentor);
    employeeA=last();
    for(int index=1;index<=6;index++){
      positive.add(dictionaryItem(QualitativeTagDictionary.POSITIVE_TYPE,tag+"-正向"+index,index*10));
      negative.add(dictionaryItem(QualitativeTagDictionary.NEGATIVE_TYPE,tag+"-反向"+index,index*10));
    }
    scheme();
    taskA=taskFor(employeeA);
    reviewer(taskA,mentor);reviewer(taskA,director);
    // 只有技能导师命中 tag_enabled=true 的方案角色；另一位评分人只能打四维分。
    review("MONTH",taskA,mentor,"80");
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  /** 只启用定性评价（权重 100、加扣分上限 0），综合分即定性维度得分，便于核对“标签不改分”。 */
  private void scheme(){
    db.update("""
      insert into score_scheme(batch_id,period_type,dimension_version,version,status,effective_month,exam_enabled,exam_weight,task_enabled,task_weight,mentor_enabled,mentor_weight,mentor_max_score,station_enabled,station_weight,training_enabled,training_weight,skill_mentor_enabled,skill_mentor_weight,skill_mentor_max_score,tech_manager_enabled,tech_manager_weight,tech_manager_max_score,defense_enabled,defense_weight,defense_max_score,defense_scope,bonus_cap,deduction_cap,qualitative_enabled,qualitative_weight,qualitative_max_score,qualitative_adjust_k,created_by)
      values(?,'MONTH',2,1,'PUBLISHED',?,false,0,false,0,false,0,100,false,0,false,0,false,0,100,false,0,100,false,0,100,'MONTH',0,0,true,100,100,1.00,?)
      """,batch,month.atDay(1),admin);
    long schemeId=last();
    db.update("insert into score_scheme_qualitative_role(scheme_id,role_code,tag_enabled,sort_order) values(?,'SKILL_MENTOR',true,0)",schemeId);
    db.update("insert into score_scheme_qualitative_role(scheme_id,role_code,tag_enabled,sort_order) values(?,'STATION_MANAGER',false,1)",schemeId);
  }

  private long employee(String suffix){
    db.update("insert into employee(employee_no,name,batch_id,business_unit_id,status) values(?,?,?,?,'ACTIVE')",tag+suffix,tag+suffix,batch,unit);
    return last();
  }

  private long taskFor(long employeeId){
    db.update("insert into evaluation_rating_task(employee_id,period_month,component_type,scope_id,status,created_by,updated_by) values(?,?,'QUALITATIVE',0,'ACTIVE',?,?)",employeeId,month.atDay(1),admin,admin);
    return last();
  }

  private void reviewer(long taskId,long userId){
    db.update("insert into evaluation_rating_reviewer(task_id,reviewer_user_id,status,assigned_by) values(?,?,'ACTIVE',?)",taskId,userId,admin);
  }

  private void review(String taskType,long taskId,long reviewerId,String totalScore){
    db.update("insert into qualitative_review(task_type,task_id,reviewer_user_id,total_score,revision) values(?,?,?,?,1)",taskType,taskId,reviewerId,new BigDecimal(totalScore));
  }

  private List<QualitativeEvaluationService.TagInput> tags(String kind,List<Long> ids){
    return ids.stream().map(id->new QualitativeEvaluationService.TagInput(kind,id)).toList();
  }

  @Test void bothTagDictionaryTypesAreWhitelisted(){
    assertThat(dictionaries.values(QualitativeTagDictionary.POSITIVE_TYPE,false).data())
      .extracting(DictionaryController.DictionaryItemView::label).contains(tag+"-正向1");
    assertThat(dictionaries.values("qualitative_negative_tag",false).data())
      .extracting(DictionaryController.DictionaryItemView::label).contains(tag+"-反向1");
  }

  @Test void taggingKeepsFourDimensionScoresAndCompositeScoreUnchanged(){
    long summary=evaluation.generateMonth(employeeA,month,evaluation.schemeFor(employeeA,month),null);
    Map<String,Object> before=db.queryForMap("select qualitative_score,final_score from score_summary where id=?",summary);
    BigDecimal rawBefore=(BigDecimal)qualitative.detail("MONTH",employeeA,month,null).get("rawScore");

    login(mentor);
    qualitative.saveTags("MONTH",taskA,tags("POSITIVE",positive.subList(0,2)));

    // 重新生成草稿：标签不进任何算分口径，综合分与定性得分逐位不变。
    evaluation.refreshDraftIfPresent(employeeA,month);
    Map<String,Object> after=db.queryForMap("select qualitative_score,final_score from score_summary where employee_id=? and summary_type='MONTH' and period_key=? and status='DRAFT'",employeeA,month.toString());
    assertThat((BigDecimal)after.get("qualitative_score")).isEqualByComparingTo((BigDecimal)before.get("qualitative_score"));
    assertThat((BigDecimal)after.get("final_score")).isEqualByComparingTo((BigDecimal)before.get("final_score"));
    assertThat((BigDecimal)qualitative.detail("MONTH",employeeA,month,null).get("rawScore")).isEqualByComparingTo(rawBefore);
    assertThat(db.queryForMap("select total_score,revision from qualitative_review where task_type='MONTH' and task_id=? and reviewer_user_id=?",taskA,mentor))
      .containsEntry("total_score",new BigDecimal("80.00"));
  }

  @Test void reviewerWithoutTagCapabilityIsRejected(){
    login(director);
    assertThatThrownBy(()->qualitative.saveTags("MONTH",taskA,tags("POSITIVE",List.of(positive.get(0)))))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("不能打画像标签")
      .satisfies(error->assertThat(((BusinessException)error).getCode()).isEqualTo(403));
  }

  @Test void nonReviewerIsRejected(){
    login(admin);
    assertThatThrownBy(()->qualitative.saveTags("MONTH",taskA,tags("POSITIVE",List.of(positive.get(0)))))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("未分配给当前用户");
  }

  @Test void tagsRequireSubmittedScoresFirst(){
    // 换一名还没有人交分的员工：评分人身份成立，但标签无处可挂。
    long unscored=taskFor(employee("-02"));
    reviewer(unscored,mentor);
    login(mentor);
    assertThatThrownBy(()->qualitative.saveTags("MONTH",unscored,tags("POSITIVE",List.of(positive.get(0)))))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("请先提交四维得分");
  }

  @Test void eachDirectionIsCappedAtFive(){
    login(mentor);
    assertThatThrownBy(()->qualitative.saveTags("MONTH",taskA,tags("POSITIVE",positive)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("正向标签最多选择 5 个");
    assertThatThrownBy(()->qualitative.saveTags("MONTH",taskA,tags("NEGATIVE",negative)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("反向标签最多选择 5 个");
    // 正好 5 个放行，且正反向同时打不互斥。
    List<QualitativeEvaluationService.TagInput> mixed=new ArrayList<>(tags("POSITIVE",positive.subList(0,5)));
    mixed.addAll(tags("NEGATIVE",negative.subList(0,5)));
    Map<String,Object> result=qualitative.saveTags("MONTH",taskA,mixed);
    assertThat(((Number)result.get("positive")).intValue()).isEqualTo(5);
    assertThat(((Number)result.get("negative")).intValue()).isEqualTo(5);
  }

  @Test void tagKindMustMatchDictionaryDirection(){
    login(mentor);
    assertThatThrownBy(()->qualitative.saveTags("MONTH",taskA,tags("NEGATIVE",List.of(positive.get(0)))))
      .isInstanceOf(BusinessException.class).hasMessageContaining("方向与所选标签不一致");
  }

  @Test void tagsAreOverwrittenAndAlsoVisibleOnPortraitAndDetail(){
    login(mentor);
    qualitative.saveTags("MONTH",taskA,tags("POSITIVE",positive.subList(0,2)));
    qualitative.saveTags("MONTH",taskA,tags("POSITIVE",List.of(positive.get(2))));

    Map<String,Object> portrait=qualitative.portrait(employeeA,6).get(0);
    assertThat(portrait.get("period")).isEqualTo("MONTH");
    assertThat(portrait.get("periodKey")).isEqualTo(month.toString());
    List<Map<String,Object>> positiveTags=list(portrait.get("positiveTags"));
    assertThat(positiveTags).hasSize(1);
    assertThat(positiveTags.get(0)).containsEntry("label",tag+"-正向3").containsEntry("reviewerName",tag+"-m");
    assertThat(list(portrait.get("negativeTags"))).isEmpty();
    assertThat(list(portrait.get("dimensions"))).isNotNull();

    Map<String,Object> detail=qualitative.detail("MONTH",employeeA,month,null);
    List<Map<String,Object>> reviewers=list(detail.get("reviewers"));
    assertThat(reviewers).hasSize(1);
    assertThat(list(reviewers.get(0).get("tags"))).singleElement().satisfies(row->assertThat(row).containsEntry("tagKind","POSITIVE"));

    // 清空：传空数组即撤销该评分人的全部标签。
    qualitative.saveTags("MONTH",taskA,List.of());
    assertThat(list(qualitative.portrait(employeeA,6).get(0).get("positiveTags"))).isEmpty();
  }

  @SuppressWarnings("unchecked")
  private List<Map<String,Object>> list(Object value){return value==null?List.of():(List<Map<String,Object>>)value;}
}
