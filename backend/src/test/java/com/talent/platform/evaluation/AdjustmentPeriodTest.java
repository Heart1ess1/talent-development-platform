package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** 加减分任务周期与归集月的解析规则。 */
class AdjustmentPeriodTest {
  @Test void monthlyPeriodKeyKeepsItsOwnMonth() {
    assertEquals("2026-04",AdjustmentService.normalizePeriodKey("MONTH","2026-04"));
    assertEquals(LocalDate.of(2026,4,1),AdjustmentService.settleMonth("MONTH","2026-04"));
  }

  @Test void quarterlyPeriodKeySettlesInQuarterEndMonth() {
    assertEquals("2026-Q2",AdjustmentService.normalizePeriodKey("QUARTER","2026-Q2"));
    assertEquals(LocalDate.of(2026,6,1),AdjustmentService.settleMonth("QUARTER","2026-Q2"));
    assertEquals(LocalDate.of(2026,12,1),AdjustmentService.settleMonth("QUARTER","2026-Q4"));
  }

  @Test void invalidPeriodKeysAreRejected() {
    assertThrows(BusinessException.class,()->AdjustmentService.normalizePeriodKey("MONTH","2026-4"));
    assertThrows(BusinessException.class,()->AdjustmentService.normalizePeriodKey("QUARTER","2026-Q5"));
  }
}
