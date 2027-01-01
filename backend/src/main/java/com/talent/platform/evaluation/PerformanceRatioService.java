package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.SecurityUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * 绩效等级（A/B/C）比例配置：按周期类型各一套全局默认，并允许按批次覆盖，不按板块拆。
 * <p>命中顺序固定为「批次覆盖 → 周期类型全局 → 内置 20/70/10」，因此配置缺省时行为与历史一致。
 * <p>配置只影响之后新建的结算组：已经存在的组继续用自身的 ratio_*，已发布期间以发布快照为准，不回填、不重算。
 */
@Service
@Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
public class PerformanceRatioService {
  /** 周期类型：与 score_summary.summary_type 一致。 */
  public static final List<String> PERIOD_TYPES=List.of("MONTH","QUARTER");
  private static final long GLOBAL=0L;
  public static final List<BigDecimal> FALLBACK=List.of(new BigDecimal("20"),new BigDecimal("70"),new BigDecimal("10"));
  private final JdbcTemplate db;
  public PerformanceRatioService(JdbcTemplate db){this.db=db;}

  private long number(Object x){return ((Number)x).longValue();}
  private void requireType(String periodType){
    if(!PERIOD_TYPES.contains(periodType))throw new BusinessException(400,"周期类型只能是 MONTH 或 QUARTER");
  }
  private Map<String,Object> ratioRow(BigDecimal a,BigDecimal b,BigDecimal c,String source){
    var row=new LinkedHashMap<String,Object>();row.put("ratio_a",a);row.put("ratio_b",b);row.put("ratio_c",c);row.put("source",source);return row;
  }

  /** 命中的比例：批次覆盖优先，其次周期类型全局默认，都没有就用内置 20/70/10。 */
  public Map<String,Object> resolve(String periodType,Long batchId){
    requireType(periodType);
    if(batchId!=null&&batchId>0){
      var rows=db.queryForList("select ratio_a,ratio_b,ratio_c from performance_ratio_config where period_type=? and talent_batch_id=?",periodType,batchId);
      if(!rows.isEmpty()){
        var row=rows.get(0);
        return ratioRow((BigDecimal)row.get("ratio_a"),(BigDecimal)row.get("ratio_b"),(BigDecimal)row.get("ratio_c"),"BATCH");
      }
    }
    var rows=db.queryForList("select ratio_a,ratio_b,ratio_c from performance_ratio_config where period_type=? and talent_batch_id=0",periodType);
    if(!rows.isEmpty()){
      var row=rows.get(0);
      return ratioRow((BigDecimal)row.get("ratio_a"),(BigDecimal)row.get("ratio_b"),(BigDecimal)row.get("ratio_c"),"CONFIG");
    }
    return ratioRow(FALLBACK.get(0),FALLBACK.get(1),FALLBACK.get(2),"DEFAULT");
  }

  public List<BigDecimal> ratiosOf(String periodType,Long batchId){
    var row=resolve(periodType,batchId);
    return List.of((BigDecimal)row.get("ratio_a"),(BigDecimal)row.get("ratio_b"),(BigDecimal)row.get("ratio_c"));
  }

  /** 配置页数据：每个周期类型的全局默认 + 全部批次覆盖。 */
  public Map<String,Object> overview(){
    var defaults=new ArrayList<Map<String,Object>>();
    for(String type:PERIOD_TYPES){
      var row=new LinkedHashMap<>(resolve(type,null));
      row.put("period_type",type);defaults.add(row);
    }
    var overrides=db.queryForList("select c.period_type,c.talent_batch_id,c.ratio_a,c.ratio_b,c.ratio_c,c.updated_at,b.name batch_name from performance_ratio_config c left join talent_batch b on b.id=c.talent_batch_id where c.talent_batch_id<>0 order by c.period_type,b.name");
    var result=new LinkedHashMap<String,Object>();
    result.put("defaults",defaults);result.put("overrides",overrides);
    return result;
  }

  /** 保存比例：batchId 为空表示改该周期类型的全局默认；两者共用同一套校验。 */
  public Map<String,Object> save(String periodType,Long batchId,BigDecimal a,BigDecimal b,BigDecimal c){
    requireType(periodType);
    PerformanceGrading.validate(Arrays.asList(a,b,c));
    long target=GLOBAL;
    if(batchId!=null&&batchId>0){
      if(db.queryForList("select id from talent_batch where id=?",batchId).isEmpty())throw new BusinessException(404,"培养批次不存在");
      target=batchId;
    }
    db.update("insert into performance_ratio_config(period_type,talent_batch_id,ratio_a,ratio_b,ratio_c,updated_by) values(?,?,?,?,?,?) on duplicate key update ratio_a=values(ratio_a),ratio_b=values(ratio_b),ratio_c=values(ratio_c),updated_by=values(updated_by)",
      periodType,target,a,b,c,operator());
    var saved=new LinkedHashMap<>(resolve(periodType,target>0?target:null));
    saved.put("period_type",periodType);saved.put("batch_id",target>0?target:null);
    return saved;
  }

  /** 删除批次覆盖，该批次回到周期类型全局默认；全局默认不能删，只能改成别的比例。 */
  public void remove(String periodType,long batchId){
    requireType(periodType);
    if(batchId<=0)throw new BusinessException(400,"全局默认比例不能删除，请直接修改");
    if(db.update("delete from performance_ratio_config where period_type=? and talent_batch_id=?",periodType,batchId)!=1)
      throw new BusinessException(404,"该批次没有单独的绩效比例配置");
  }

  private Long operator(){
    try{var user=SecurityUtils.current();return user==null?null:user.id();}catch(Exception ignored){return null;}
  }
}
