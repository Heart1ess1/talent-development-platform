package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 考试来源前缀解析：PLAN/LEGACY 区分撞号 id，旧数据的纯数字 id 必须仍按 exam_plan 解析。 */
class ExamSourceRefTest {
  @Test
  void parsesPrefixedCodes() {
    assertThat(ExamSourceRef.parse("PLAN:16")).isEqualTo(new ExamSourceRef(ExamSourceRef.PLAN, 16L));
    assertThat(ExamSourceRef.parse("LEGACY:16")).isEqualTo(new ExamSourceRef(ExamSourceRef.LEGACY, 16L));
    assertThat(ExamSourceRef.parse(" legacy:17 ")).isEqualTo(new ExamSourceRef(ExamSourceRef.LEGACY, 17L));
  }

  @Test
  void plainNumericIdFallsBackToOnlineExamPlan() {
    assertThat(ExamSourceRef.parse(16L)).isEqualTo(new ExamSourceRef(ExamSourceRef.PLAN, 16L));
    assertThat(ExamSourceRef.parse("16")).isEqualTo(new ExamSourceRef(ExamSourceRef.PLAN, 16L));
    assertThat(ExamSourceRef.parse(" 16 ")).isEqualTo(new ExamSourceRef(ExamSourceRef.PLAN, 16L));
  }

  @Test
  void rejectsUnknownKindMissingIdAndBadFormats() {
    assertThatThrownBy(() -> ExamSourceRef.parse("OTHER:1")).isInstanceOf(BusinessException.class).hasMessageContaining("不支持的考试来源");
    assertThatThrownBy(() -> ExamSourceRef.parse("PLAN:abc")).isInstanceOf(BusinessException.class).hasMessageContaining("考试来源格式");
    assertThatThrownBy(() -> ExamSourceRef.parse("LEGACY:0")).isInstanceOf(BusinessException.class).hasMessageContaining("考试来源格式");
    assertThatThrownBy(() -> ExamSourceRef.parse(null)).isInstanceOf(BusinessException.class).hasMessageContaining("请选择考试来源");
    assertThatThrownBy(() -> ExamSourceRef.parse(" ")).isInstanceOf(BusinessException.class).hasMessageContaining("请选择考试来源");
  }

  @Test
  void codeRoundTripsAndGuardsMissingId() {
    assertThat(new ExamSourceRef(ExamSourceRef.LEGACY, 16L).code()).isEqualTo("LEGACY:16");
    assertThat(new ExamSourceRef(ExamSourceRef.PLAN, 16L).code()).isEqualTo("PLAN:16");
    assertThat(ExamSourceRef.code(null, 5L)).isEqualTo("PLAN:5");
    assertThat(ExamSourceRef.code("LEGACY", 5L)).isEqualTo("LEGACY:5");
    assertThat(ExamSourceRef.code("LEGACY", null)).isNull();
  }
}
