package com.talent.platform.employee;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in：PORTRAIT_TEST_DB_URL 必须指向一次性 MySQL 库（迁移已执行）。
 * 覆盖画像考试名次“同一场考试 + 同一板块”的库内聚合口径：同场不同板块分别排名、同板块并列占位、板块为空的降级分组，
 * 以及在线考试与历史导入成绩两条 SQL 的一致性。
 */
@SpringBootTest
@Transactional
@EnabledIfEnvironmentVariable(named = "PORTRAIT_TEST_DB_URL", matches = ".+")
class EmployeePortraitRankingIntegrationTest {
  @DynamicPropertySource
  static void database(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", () -> System.getenv("PORTRAIT_TEST_DB_URL"));
    properties.add("app.bootstrap.demo-users-enabled", () -> false);
  }

  @Autowired JdbcTemplate db;
  @Autowired EmployeePortraitQuery query;

  String tag;
  long admin, motorUnit, railUnit, plan, legacyBatch, legacyExam;
  long motorHigh, motorLow, railTieA, railTieB, railThird, noUnit;

  @BeforeEach
  void fixture() {
    tag = "rank-" + UUID.randomUUID().toString().substring(0, 8);
    db.update("insert into sys_user(username,password_hash,display_name,role) values(?,?,?,?)", tag, "x", tag, "ADMIN");
    admin = id("select id from sys_user where username=?", tag);
    db.update("insert into business_unit(name,sort_order) values(?,0)", tag + "-机动车");
    motorUnit = id("select id from business_unit where name=?", tag + "-机动车");
    db.update("insert into business_unit(name,sort_order) values(?,0)", tag + "-城轨");
    railUnit = id("select id from business_unit where name=?", tag + "-城轨");
    motorHigh = employee("机动车高", motorUnit);
    motorLow = employee("机动车低", motorUnit);
    railTieA = employee("城轨并列甲", railUnit);
    railTieB = employee("城轨并列乙", railUnit);
    railThird = employee("城轨第三", railUnit);
    noUnit = employee("未分配板块", null);

    db.update("insert into exam_question_bank(name,created_by) values(?,?)", tag, admin);
    long bank = id("select id from exam_question_bank where name=?", tag);
    db.update("insert into question_bank(bank_id,question_type,stem,default_score,created_by) values(?,'SINGLE',?,100,?)", bank, tag, admin);
    long question = id("select id from question_bank where stem=?", tag);
    db.update("insert into exam_paper(name,created_by) values(?,?)", tag, admin);
    long paper = id("select id from exam_paper where name=?", tag);
    db.update("insert into exam_paper_question(paper_id,question_id,score,sort_order) values(?,?,100,1)", paper, question);
    db.update("""
      insert into exam_plan(paper_id,name,starts_at,ends_at,duration_minutes,score_month,status,created_by)
      values(?,?,now(),date_add(now(),interval 1 day),60,?,'PUBLISHED',?)
      """, paper, tag, Date.valueOf(LocalDate.of(2026, 8, 1)), admin);
    plan = id("select id from exam_plan where name=?", tag);
  }

  @Test
  void ranksWithinSamePlanAndSameBusinessUnit() {
    attempt(motorHigh, "92.00", true);
    attempt(motorLow, "86.00", true);
    attempt(railTieA, "95.00", true);
    attempt(railTieB, "95.00", true);
    attempt(railThird, "70.00", true);
    attempt(noUnit, "86.00", true);
    // 未发布成绩不参与排名，只影响本人展示口径，不影响板块内参考人数
    attempt(motorLow, "100.00", false);

    // 机动车板块各自排名：92 第 1、86 第 2，参考人数是两个机动车考生而不是全场
    assertThat(rankOf(published(motorHigh))).isEqualTo(1);
    assertThat(participantsOf(published(motorHigh))).isEqualTo(2);
    assertThat(rankOf(published(motorLow))).isEqualTo(2);
    assertThat(participantsOf(published(motorLow))).isEqualTo(2);

    // 城轨板块并列同名次且后续名次占位：95 并列第 1，70 第 3，参考人数 3
    assertThat(rankOf(published(railTieA))).isEqualTo(1);
    assertThat(rankOf(published(railTieB))).isEqualTo(1);
    assertThat(rankOf(published(railThird))).isEqualTo(3);
    assertThat(participantsOf(published(railThird))).isEqualTo(3);

    // 板块为空降级为“未分配板块”单独成组，不与任何已有板块混排
    assertThat(rankOf(published(noUnit))).isEqualTo(1);
    assertThat(participantsOf(published(noUnit))).isEqualTo(1);
  }

  @Test
  void legacyResultsUseSameBusinessUnitScope() {
    db.update("""
      insert into history_import_batch(import_type,status,original_filename,file_sha256,created_by)
      values('EXAM','PUBLISHED',?,?,?)
      """, tag + ".xlsx", "0".repeat(64), admin);
    legacyBatch = id("select id from history_import_batch where original_filename=?", tag + ".xlsx");
    db.update("""
      insert into legacy_exam(batch_id,external_exam_key,name,exam_date,score_month,max_score)
      values(?,?,?,?,?,100)
      """, legacyBatch, tag, tag, Date.valueOf(LocalDate.of(2025, 12, 1)), Date.valueOf(LocalDate.of(2025, 12, 1)));
    legacyExam = id("select id from legacy_exam where external_exam_key=?", tag);

    legacyResult(motorHigh, 1, "90.00");
    legacyResult(motorLow, 1, "60.00");
    legacyResult(motorLow, 2, "50.00");
    legacyResult(railTieA, 1, "80.00");
    legacyResult(noUnit, 1, "80.00");

    // 机动车板块内按本人最好一次折算：90 第 1/2 人，60 第 2/2 人（全场口径下 60 会掉到第 4）
    assertThat(rankOf(legacy(motorHigh))).isEqualTo(1);
    assertThat(participantsOf(legacy(motorHigh))).isEqualTo(2);
    assertThat(rankOf(legacy(motorLow))).isEqualTo(2);
    assertThat(participantsOf(legacy(motorLow))).isEqualTo(2);

    // 城轨板块只有本人：第 1/1 人，不与机动车合并成 1/4
    assertThat(rankOf(legacy(railTieA))).isEqualTo(1);
    assertThat(participantsOf(legacy(railTieA))).isEqualTo(1);

    // 历史成绩同样没有板块归属的员工单独成组
    assertThat(rankOf(legacy(noUnit))).isEqualTo(1);
    assertThat(participantsOf(legacy(noUnit))).isEqualTo(1);
  }

  private Map<String,Object> published(long employeeId) {
    var rows = query.publishedExamRanking(List.of(plan), employeeId);
    assertThat(rows).as("员工 %s 应有一条在线考试名次", employeeId).hasSize(1);
    return rows.get(0);
  }

  private Map<String,Object> legacy(long employeeId) {
    var rows = query.legacyExamRanking(List.of(legacyExam), employeeId);
    assertThat(rows).as("员工 %s 应有一条历史考试名次", employeeId).hasSize(1);
    return rows.get(0);
  }

  private static long rankOf(Map<String,Object> row) { return ((Number) row.get("rank_no")).longValue(); }
  private static long participantsOf(Map<String,Object> row) { return ((Number) row.get("participants")).longValue(); }

  private long employee(String name, Long businessUnitId) {
    db.update("insert into employee(employee_no,name,business_unit_id) values(?,?,?)", tag + "-" + name, name, businessUnitId);
    return id("select id from employee where employee_no=?", tag + "-" + name);
  }

  private void attempt(long employeeId, String totalScore, boolean published) {
    db.update("""
      insert into exam_attempt(plan_id,employee_id,attempt_no,status,deadline_at,total_score,published)
      values(?,?,(select coalesce(max(x.attempt_no),0)+1 from exam_attempt x where x.plan_id=? and x.employee_id=?),'GRADED',now(),?,?)
      """, plan, employeeId, plan, employeeId, totalScore, published);
  }

  private void legacyResult(long employeeId, int attemptNo, String score) {
    db.update("""
      insert into legacy_exam_result(exam_id,batch_id,employee_id,employee_no_snapshot,employee_name_snapshot,result_status,score,attempt_no)
      values(?,?,?,?,?,'COMPLETED',?,?)
      """, legacyExam, legacyBatch, employeeId, String.valueOf(employeeId), "考生" + employeeId, score, attemptNo);
  }

  private long id(String sql, Object... args) {
    return Objects.requireNonNull(db.queryForObject(sql, Long.class, args));
  }
}
