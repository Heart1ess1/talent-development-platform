package com.talent.platform.exam;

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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 考试删除的跨来源回归：权重表用 {@code source_kind} 区分在线计划（PLAN）与历史导入考试（LEGACY），
 * 两张来源表的 id 会撞号，所以删除在线计划只能匹配 PLAN——既不能因同号 LEGACY 被误阻断，也不能删掉 LEGACY 的权重行。
 * 这些语义只有真库上的唯一键与行数才能验证，Mockito 打桩会掩盖。
 * 需要独立 MySQL 库：设置 {@code EXAM_DELETE_TEST_DB_URL} 后运行；用例在事务内执行并回滚，不留脏数据。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="EXAM_DELETE_TEST_DB_URL",matches=".+")
@Transactional
class ExamPlanSourceKindDeletionIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry properties){
    properties.add("spring.datasource.url",()->System.getenv("EXAM_DELETE_TEST_DB_URL"));
    properties.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired ExamController exams;
  @Autowired PermissionService permissions;
  long admin,paper,batch;
  String tag;

  @BeforeEach void fixture(){
    tag="exd-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused','ADMIN',false)",tag,tag);
    admin=last();
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",admin,"ADMIN",admin);
    db.update("insert into exam_paper(name,created_by) values(?,?)",tag+"-paper",admin);paper=last();
    db.update("insert into history_import_batch(import_type,status,original_filename,file_sha256,created_by) values('EXAM','PUBLISHED',?,?,?)",tag+".xlsx","a".repeat(64),admin);batch=last();
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(admin),null,List.of()));
  }

  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  @Test void deletesPlanWithoutTouchingLegacyWeightsOfSameId(){
    long sharedId=sharedId();
    plan(sharedId,"PUBLISHED");
    legacyExam(sharedId);
    long liveTemplate=template(tag+"-live","ACTIVE");
    weight(liveTemplate,"LEGACY",sharedId);
    long deletedTemplate=template(tag+"-deleted","DELETED");
    weight(deletedTemplate,"LEGACY",sharedId);
    weight(deletedTemplate,"PLAN",sharedId);

    exams.deletePlan(sharedId);

    assertThat(count("select count(*) from exam_plan where id=?",sharedId)).isZero();
    // 同号的历史导入考试权重属于另一场考试，必须原样保留（在线模板与已软删模板各一条）。
    assertThat(count("select count(*) from evaluation_template_source_weight where component_type='EXAM' and source_kind='LEGACY' and source_id=?",sharedId)).isEqualTo(2);
    // 已软删模板里指向本考试（PLAN）的残留权重仍按 #106 的口径清理。
    assertThat(count("select count(*) from evaluation_template_source_weight where component_type='EXAM' and source_kind='PLAN' and source_id=?",sharedId)).isZero();
    assertThat(count("select count(*) from evaluation_template where id in (?,?)",liveTemplate,deletedTemplate)).isEqualTo(2);
  }

  @Test void refusesDeletingPlanReferencedByPlanSourceWeight(){
    long planId=sharedId();
    plan(planId,"PUBLISHED");
    long template=template(tag+"-plan-ref","ACTIVE");
    weight(template,"PLAN",planId);
    // 同号的 LEGACY 引用不构成阻断，只有 PLAN 引用才阻断，因此这里必须真的抛出。
    long legacyTemplate=template(tag+"-legacy-only","ACTIVE");
    weight(legacyTemplate,"LEGACY",planId);

    assertThatThrownBy(()->exams.deletePlan(planId))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining(tag+"-plan-ref")
        .hasMessageContaining("已被评价模板");
    assertThat(count("select count(*) from exam_plan where id=?",planId)).isEqualTo(1);
    assertThat(count("select count(*) from evaluation_template_source_weight where source_id=? and component_type='EXAM'",planId)).isEqualTo(2);
  }

  private long last(){return db.queryForObject("select last_insert_id()",Long.class);}

  private long count(String sql,Object... args){
    Integer value=db.queryForObject(sql,Integer.class,args);
    return value==null?0:value;
  }

  /** 让在线计划与历史导入考试共用同一个 id，复现来源撞号。 */
  private long sharedId(){return db.queryForObject("select greatest(coalesce((select max(id) from exam_plan),0),coalesce((select max(id) from legacy_exam),0))+1",Long.class);}

  private void plan(long id,String status){
    db.update("insert into exam_plan(id,paper_id,name,starts_at,ends_at,duration_minutes,max_attempts,score_month,status,created_by) values(?,?,?,?,?,?,?,?,?,?)",
        id,paper,tag+"-plan","2026-12-01 09:00:00","2026-12-01 10:00:00",60,1,"2026-12-01",status,admin);
  }

  private void legacyExam(long id){
    db.update("insert into legacy_exam(id,batch_id,external_exam_key,name,exam_date,score_month,max_score,active) values(?,?,?,?,?,?,?,true)",
        id,batch,tag+"-legacy",tag+"-legacy-exam","2026-12-10","2026-12-01",100);
  }

  private long template(String name,String status){
    db.update("insert into evaluation_template(name,status,created_by,updated_by,dimension_version,period_type) values(?,?,?,?,2,'MONTH')",name,status,admin,admin);
    return last();
  }

  private void weight(long templateId,String sourceKind,long sourceId){
    db.update("insert into evaluation_template_source_weight(template_id,component_type,source_kind,source_id,weight) values(?,'EXAM',?,?,20)",templateId,sourceKind,sourceId);
  }
}
