package com.talent.platform.exam;

import com.alibaba.excel.EasyExcel;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.talent.platform.common.*;
import com.talent.platform.security.*;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.math.*;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/exams")
public class ExamController {
  private final JdbcTemplate db;private final PermissionService permissions;private final AuditService audit;private final ObjectMapper mapper;private final ExamScoringService scoring;
  public ExamController(JdbcTemplate db,PermissionService permissions,AuditService audit,ObjectMapper mapper,ExamScoringService scoring){this.db=db;this.permissions=permissions;this.audit=audit;this.mapper=mapper;this.scoring=scoring;}
  @org.springframework.beans.factory.annotation.Autowired private com.talent.platform.schedule.ScheduleService schedules;
  @org.springframework.beans.factory.annotation.Value("${app.exam.import-max-rows:20000}") private int importMaxRows;
  private static final Set<String> QUESTION_TYPES=Set.of("SINGLE","MULTIPLE","TRUE_FALSE");
  private static final ZoneId EXAM_ZONE=ZoneId.of("Asia/Shanghai");
  private static final int IMPORT_BATCH_SIZE=500;
  private static final int IMPORT_MAX_ERRORS=100;
  public record QuestionBankRequest(@NotBlank @Size(max=128) String name,@Size(max=500) String description,Boolean enabled){}
  public record QuestionRequest(@NotNull Long bankId,@Pattern(regexp="SINGLE|MULTIPLE|TRUE_FALSE") String type,@NotBlank String stem,JsonNode options,@NotNull JsonNode answer,String explanation,@DecimalMin(value="0",inclusive=false) @jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal score,List<@NotBlank @Size(max=32) String> tags){}
  public record PaperQuestion(@NotNull Long questionId,@NotNull @DecimalMin(value="0",inclusive=false) @jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal score,@NotNull Integer sortOrder){}
  public record RandomRule(@Pattern(regexp="SINGLE|MULTIPLE|TRUE_FALSE") String type,@Min(0) int count,@NotNull @DecimalMin(value="0",inclusive=false) @jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal score,List<@NotBlank @Size(max=32) String> tags,List<Long> bankIds){}
  public record PaperRequest(@NotBlank String name,String description,boolean randomAssembly,boolean dynamicAssembly,boolean randomizeQuestions,boolean randomizeOptions,List<@Valid PaperQuestion> questions,List<@Valid RandomRule> randomRules){}
  public record RowError(int row,String field,String message){} public record ImportResult(int imported,int errorCount,int skipped,List<RowError> errors){}
  public record PlanRequest(@NotNull Long paperId,@NotBlank String name,List<Long> batchIds,List<Long> businessUnitIds,LocalDateTime startsAt,@NotNull LocalDateTime endsAt,@Min(1) int durationMinutes,@Min(1) int maxAttempts,@Min(1) @Max(20) Integer violationLimit,@Min(5) @Max(300) Integer violationGraceSeconds,@NotEmpty List<Long> employeeIds,String scheduleMode,LocalDate baseDate,Integer offsetDays){}
  public record StartAttemptRequest(@Pattern(regexp="FULLSCREEN_STRICT|MOBILE_COMPATIBLE") String proctorMode,Boolean fullscreenCapable,@Size(max=255) String clientContext){}
  public record AnswerRequest(@NotNull Long questionId,JsonNode answer){} public record GradeRequest(@NotNull @DecimalMin("0") @jakarta.validation.constraints.Digits(integer=5,fraction=2) BigDecimal score,@Size(max=500) String comment){} public record EventRequest(@NotBlank @Pattern(regexp="BLUR|HIDDEN|EXIT_FULLSCREEN|RECONNECT") String type,@NotBlank @Size(max=64) String eventId,@Size(max=500) String detail){} public record RecoverViolationRequest(@NotBlank @Size(max=64) String eventId){} public record EventResult(int violationCount,int violationLimit,int violationGraceSeconds,Long violationDeadlineEpochMillis,boolean autoSubmitted,String status){} public record AttemptStatusResult(String status,int violationCount,int violationLimit,int violationGraceSeconds,Long violationDeadlineEpochMillis,long serverNowEpochMillis,long deadlineEpochMillis){}

  @GetMapping("/question-banks") public ApiResponse<List<Map<String,Object>>> questionBanks(){permissions.require(Permissions.EXAM_MANAGE);return ApiResponse.ok(db.queryForList("""
      select b.id,b.name,b.description,b.enabled,b.created_at,b.folder_id,
             count(q.id) question_count,
             coalesce(sum(case when q.enabled then 1 else 0 end),0) enabled_count
      from exam_question_bank b left join question_bank q on q.bank_id=b.id
      group by b.id,b.name,b.description,b.enabled,b.created_at,b.folder_id order by b.id
      """));}
  @PostMapping("/question-banks") public ApiResponse<Long> createQuestionBank(@Valid @RequestBody QuestionBankRequest q){permissions.require(Permissions.EXAM_MANAGE);try{db.update("insert into exam_question_bank(name,description,enabled,created_by) values(?,?,true,?)",q.name().trim(),trim(q.description()),SecurityUtils.current().id());}catch(Exception e){throw new BusinessException(400,"题库名称已存在");}Long id=lastId();audit.log("CREATE_QUESTION_BANK","QUESTION_BANK",id,null,q);return ApiResponse.ok(id);}
  @PutMapping("/question-banks/{id}") public ApiResponse<Void> updateQuestionBank(@PathVariable Long id,@Valid @RequestBody QuestionBankRequest q){permissions.require(Permissions.EXAM_MANAGE);boolean enabled=q.enabled()==null||q.enabled();try{if(db.update("update exam_question_bank set name=?,description=?,enabled=? where id=?",q.name().trim(),trim(q.description()),enabled,id)==0)throw new BusinessException(404,"题库不存在");}catch(BusinessException e){throw e;}catch(Exception e){throw new BusinessException(400,"题库名称已存在");}audit.log("UPDATE_QUESTION_BANK","QUESTION_BANK",id,null,q);return ApiResponse.ok(null);}
  @PostMapping("/questions") public ApiResponse<Long> question(@Valid @RequestBody QuestionRequest q)throws Exception{permissions.require(Permissions.EXAM_MANAGE);requireEnabledBank(q.bankId());validateQuestion(q.type(),q.options(),q.answer());db.update("insert into question_bank(bank_id,question_type,stem,options_json,answer_json,explanation,default_score,created_by,tags) values(?,?,?,?,?,?,?,?,?)",q.bankId(),q.type(),q.stem().trim(),json(q.options()),json(q.answer()),trim(q.explanation()),q.score(),SecurityUtils.current().id(),jsonTags(q.tags()));Long id=lastId();audit.log("CREATE_QUESTION","QUESTION",id,null,q);return ApiResponse.ok(id);}
  @PutMapping("/questions/{id}") public ApiResponse<Void> updateQuestion(@PathVariable Long id,@Valid @RequestBody QuestionRequest q)throws Exception{permissions.require(Permissions.EXAM_MANAGE);requireEnabledBank(q.bankId());validateQuestion(q.type(),q.options(),q.answer());if(db.update("update question_bank set bank_id=?,question_type=?,stem=?,options_json=?,answer_json=?,explanation=?,default_score=?,tags=? where id=?",q.bankId(),q.type(),q.stem().trim(),json(q.options()),json(q.answer()),trim(q.explanation()),q.score(),jsonTags(q.tags()),id)==0)throw new BusinessException(404,"题目不存在");audit.log("UPDATE_QUESTION","QUESTION",id,null,q);return ApiResponse.ok(null);}
  @GetMapping("/questions") public ApiResponse<List<Map<String,Object>>> questions(@RequestParam(required=false)Long bankId,@RequestParam(required=false)String type,@RequestParam(required=false)String keyword){permissions.require(Permissions.EXAM_MANAGE);StringBuilder sql=new StringBuilder("select q.id,q.bank_id,b.name bank_name,b.enabled bank_enabled,q.question_type,q.stem,q.options_json,q.answer_json,q.explanation,q.default_score,q.enabled,q.created_at,q.tags from question_bank q join exam_question_bank b on b.id=q.bank_id where q.question_type in ('SINGLE','MULTIPLE','TRUE_FALSE')");var args=new ArrayList<Object>();if(bankId!=null){sql.append(" and q.bank_id=?");args.add(bankId);}if(type!=null&&!type.isBlank()){sql.append(" and q.question_type=?");args.add(type);}if(keyword!=null&&!keyword.isBlank()){sql.append(" and q.stem like ?");args.add("%"+keyword.trim()+"%");}sql.append(" order by q.id desc");return ApiResponse.ok(db.queryForList(sql.toString(),args.toArray()));}
  /**
   * 题库管理页专用分页接口：题库可达上万题，一次性返回全量会把浏览器渲染拖死。
   * 保留上面的 /questions 全量接口供试卷选择等场景使用。
   */
  @GetMapping("/questions/page") public ApiResponse<PageResult<Map<String,Object>>> questionPage(@RequestParam(required=false)Long bankId,@RequestParam(required=false)String type,@RequestParam(required=false)String keyword,@RequestParam(required=false)String status,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int size){
    permissions.require(Permissions.EXAM_MANAGE);
    int safePage=Math.max(1,page),safeSize=Math.min(100,Math.max(1,size));
    StringBuilder where=new StringBuilder(" from question_bank q join exam_question_bank b on b.id=q.bank_id where q.question_type in ('SINGLE','MULTIPLE','TRUE_FALSE')");
    var args=new ArrayList<Object>();
    if(bankId!=null){where.append(" and q.bank_id=?");args.add(bankId);}
    if(type!=null&&!type.isBlank()){where.append(" and q.question_type=?");args.add(type);}
    if(keyword!=null&&!keyword.isBlank()){where.append(" and (q.stem like ? or b.name like ?)");var kw="%"+keyword.trim()+"%";args.add(kw);args.add(kw);}
    if("ENABLED".equalsIgnoreCase(status))where.append(" and q.enabled=1 and b.enabled=1");
    else if("DISABLED".equalsIgnoreCase(status))where.append(" and (q.enabled=0 or b.enabled=0)");
    Long total=db.queryForObject("select count(*)"+where,Long.class,args.toArray());
    var pageArgs=new ArrayList<>(args);
    pageArgs.add(safeSize);pageArgs.add((safePage-1)*safeSize);
    var rows=db.queryForList("select q.id,q.bank_id,b.name bank_name,b.enabled bank_enabled,q.question_type,q.stem,q.options_json,q.answer_json,q.explanation,q.default_score,q.enabled,q.created_at,q.tags"+where+" order by q.id desc limit ? offset ?",pageArgs.toArray());
    return ApiResponse.ok(new PageResult<>(rows,total==null?0L:total,safePage,safeSize));
  }
  /** 题库管理页顶部的全局统计与标签选项，避免为算总数而拉取全量题目。 */
  @GetMapping("/questions/stats") public ApiResponse<Map<String,Object>> questionStats(){
    permissions.require(Permissions.EXAM_MANAGE);
    var row=db.queryForMap("""
        select count(*) total,coalesce(sum(case when q.enabled and b.enabled then 1 else 0 end),0) enabled
        from question_bank q join exam_question_bank b on b.id=q.bank_id
        where q.question_type in ('SINGLE','MULTIPLE','TRUE_FALSE')
        """);
    long total=((Number)row.get("total")).longValue(),enabled=((Number)row.get("enabled")).longValue();
    List<String> tags=db.queryForList("""
        select distinct jt.tag from question_bank q
        join exam_question_bank b on b.id=q.bank_id
        join json_table(q.tags,'$[*]' columns(tag varchar(64) path '$')) jt
        where q.question_type in ('SINGLE','MULTIPLE','TRUE_FALSE') and jt.tag is not null and jt.tag<>''
        order by jt.tag
        """,String.class);
    var result=new LinkedHashMap<String,Object>();
    result.put("total",total);result.put("enabled",enabled);result.put("disabled",total-enabled);result.put("tags",tags);
    return ApiResponse.ok(result);
  }
  @PutMapping("/questions/{id}/enabled") public ApiResponse<Void> questionEnabled(@PathVariable Long id,@RequestBody Map<String,Boolean> body){permissions.require(Permissions.EXAM_MANAGE);if(db.update("update question_bank set enabled=? where id=?",Boolean.TRUE.equals(body.get("enabled")),id)==0)throw new BusinessException(404,"题目不存在");return ApiResponse.ok(null);}
  @DeleteMapping("/questions/{id}") public ApiResponse<Void> deleteQuestion(@PathVariable Long id){permissions.require(Permissions.EXAM_MANAGE);Integer used=db.queryForObject("select (select count(*) from exam_paper_question where question_id=?)+(select count(*) from exam_attempt_question where question_id=?)+(select count(*) from exam_daily_session_question where question_id=?)",Integer.class,id,id,id);if(used!=null&&used>0)throw new BusinessException(400,"题目已被试卷、答卷或每日练习使用，请停用后保留历史");if(db.update("delete from question_bank where id=?",id)==0)throw new BusinessException(404,"题目不存在");audit.log("DELETE_QUESTION","QUESTION",id,null,null);return ApiResponse.ok(null);}
  @GetMapping("/questions/template")
  public void questionTemplate(HttpServletResponse response)throws Exception{
    permissions.require(Permissions.EXAM_MANAGE);
    response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    response.setHeader("Content-Disposition","attachment; filename*=UTF-8''"+URLEncoder.encode("题库导入模板.xlsx",StandardCharsets.UTF_8));
    try(var input=new ClassPathResource("templates/question-bank-template.xlsx").getInputStream()){
      input.transferTo(response.getOutputStream());
    }
  }
  @PostMapping("/questions/import") @Transactional public ApiResponse<ImportResult> importQuestions(@RequestParam Long bankId,@RequestParam MultipartFile file)throws Exception{
    permissions.require(Permissions.EXAM_MANAGE);
    requireEnabledBank(bankId);
    List<QuestionImportRow> rows=EasyExcel.read(file.getInputStream()).head(QuestionImportRow.class).sheet(0).doReadSync();
    if(rows.isEmpty())throw new BusinessException(400,"导入文件没有题目数据");
    if(rows.size()>importMaxRows)throw new BusinessException(400,"单次最多导入 "+importMaxRows+" 行，当前 "+rows.size()+" 行，请拆分文件后分批导入");
    var errors=new ArrayList<RowError>();
    int errorCount=0;
    var parsed=new ArrayList<QuestionRequest>();
    for(int i=0;i<rows.size();i++){
      try{parsed.add(parseImportRow(bankId,rows.get(i)));}
      catch(IllegalArgumentException e){errorCount++;if(errors.size()<IMPORT_MAX_ERRORS)errors.add(new RowError(i+2,"题目",e.getMessage()));}
    }
    if(errorCount>0)return ApiResponse.ok(new ImportResult(0,errorCount,0,errors));
    var existing=new HashSet<String>();
    for(var row:db.queryForList("select question_type,stem from question_bank where bank_id=?",bankId))
      existing.add(dedupeKey(String.valueOf(row.get("question_type")),String.valueOf(row.get("stem"))));
    var fresh=new ArrayList<QuestionRequest>();
    int skipped=0;
    for(var q:parsed){if(existing.add(dedupeKey(q.type(),q.stem())))fresh.add(q);else skipped++;}
    Long createdBy=SecurityUtils.current().id();
    for(int from=0;from<fresh.size();from+=IMPORT_BATCH_SIZE){
      var chunk=fresh.subList(from,Math.min(from+IMPORT_BATCH_SIZE,fresh.size()));
      var args=new ArrayList<Object[]>(chunk.size());
      for(var q:chunk)args.add(new Object[]{q.bankId(),q.type(),q.stem(),json(q.options()),json(q.answer()),q.explanation(),q.score(),createdBy,jsonTags(q.tags())});
      db.batchUpdate("insert into question_bank(bank_id,question_type,stem,options_json,answer_json,explanation,default_score,created_by,tags) values(?,?,?,?,?,?,?,?,?)",args);
    }
    audit.log("IMPORT_QUESTIONS","QUESTION",null,null,Map.of("bankId",bankId,"imported",fresh.size(),"skipped",skipped));
    return ApiResponse.ok(new ImportResult(fresh.size(),0,skipped,List.of()));
  }
  @PostMapping("/papers")
  @Transactional
  public ApiResponse<Long> paper(@Valid @RequestBody PaperRequest q) throws Exception {
    permissions.require(Permissions.EXAM_MANAGE);
    if (q.dynamicAssembly() && !q.randomAssembly())
      throw new BusinessException(400, "一人一卷必须使用随机组卷");

    if (q.dynamicAssembly()) {
      var rules = validateRandomRules(q.randomRules());
      BigDecimal total = rules.stream()
              .map(rule -> rule.score().multiply(BigDecimal.valueOf(rule.count())))
              .reduce(BigDecimal.ZERO, BigDecimal::add);
      requireHundredPoints(total);
      db.update("insert into exam_paper(name,description,assembly_mode,dynamic_assembly,randomize_questions,randomize_options,created_by) values(?,?,'RANDOM',true,?,?,?)",
              q.name().trim(), q.description(), q.randomizeQuestions(), q.randomizeOptions(), SecurityUtils.current().id());
      Long id = lastId();
      for (var rule : rules)
        db.update("insert into exam_paper_random_rule(paper_id,question_type,count,score,tags,bank_ids) values(?,?,?,?,?,?)",
                id, rule.type(), rule.count(), rule.score(), jsonTags(rule.tags()), jsonIds(rule.bankIds()));
      audit.log("CREATE_DYNAMIC_EXAM_PAPER", "EXAM_PAPER", id, null, q);
      return ApiResponse.ok(id);
    }

    List<PaperQuestion> selected = q.randomAssembly()
            ? randomQuestions(q.randomRules()) : manualQuestions(q.questions());
    BigDecimal total = selected.stream().map(PaperQuestion::score).reduce(BigDecimal.ZERO, BigDecimal::add);
    requireHundredPoints(total);
    db.update("insert into exam_paper(name,description,assembly_mode,dynamic_assembly,randomize_questions,randomize_options,created_by) values(?,?,?,?,?,?,?)",
            q.name().trim(), q.description(), q.randomAssembly() ? "RANDOM" : "MANUAL", false,
            q.randomizeQuestions(), q.randomizeOptions(), SecurityUtils.current().id());
    Long id = lastId();
    for (var question : selected)
      db.update("insert into exam_paper_question(paper_id,question_id,score,sort_order) values(?,?,?,?)",
              id, question.questionId(), question.score(), question.sortOrder());
    audit.log("CREATE_EXAM_PAPER", "EXAM_PAPER", id, null, q);
    return ApiResponse.ok(id);
  }

  @GetMapping("/papers")
  public ApiResponse<List<Map<String,Object>>> papers(){
    permissions.require(Permissions.EXAM_MANAGE);
    return ApiResponse.ok(db.queryForList("""
        select p.id,p.name,p.description,p.assembly_mode,p.dynamic_assembly,
               p.randomize_questions,p.randomize_options,
               p.created_at,(select count(*) from exam_plan x where x.paper_id=p.id) plan_count,
               case when p.dynamic_assembly then
                 coalesce((select sum(r.count) from exam_paper_random_rule r where r.paper_id=p.id),0)
               else coalesce((select count(*) from exam_paper_question q where q.paper_id=p.id),0) end question_count,
               case when p.dynamic_assembly then
                 coalesce((select sum(r.count*r.score) from exam_paper_random_rule r where r.paper_id=p.id),0)
               else coalesce((select sum(q.score) from exam_paper_question q where q.paper_id=p.id),0) end total_score
        from exam_paper p
        order by p.id desc
        """));
  }
  @GetMapping("/papers/{id}") public ApiResponse<Map<String,Object>> paperDetail(@PathVariable Long id){permissions.require(Permissions.EXAM_MANAGE);var rows=db.queryForList("select p.* from exam_paper p where p.id=?",id);if(rows.isEmpty())throw new BusinessException(404,"试卷不存在");var result=new LinkedHashMap<String,Object>(rows.get(0));boolean dynamic=truthy(result.get("dynamic_assembly"));if(dynamic)result.put("rules",db.queryForList("select question_type,count,score,tags,bank_ids from exam_paper_random_rule where paper_id=? order by id",id));else result.put("questions",db.queryForList("select q.id,q.stem,q.question_type,b.name bank_name,pq.score,pq.sort_order from exam_paper_question pq join question_bank q on q.id=pq.question_id join exam_question_bank b on b.id=q.bank_id where pq.paper_id=? order by pq.sort_order",id));return ApiResponse.ok(result);}
  @DeleteMapping("/papers/{id}") @Transactional public ApiResponse<Void> deletePaper(@PathVariable Long id){permissions.require(Permissions.EXAM_MANAGE);Integer used=db.queryForObject("select count(*) from exam_plan where paper_id=?",Integer.class,id);if(used!=null&&used>0)throw new BusinessException(400,"试卷已用于考试计划，不能删除，可保留作为历史版本");db.update("delete from exam_paper_random_rule where paper_id=?",id);db.update("delete from exam_paper_question where paper_id=?",id);if(db.update("delete from exam_paper where id=?",id)==0)throw new BusinessException(404,"试卷不存在");audit.log("DELETE_EXAM_PAPER","EXAM_PAPER",id,null,null);return ApiResponse.ok(null);}
  @PostMapping("/plans")
  @Transactional
  public ApiResponse<Long> plan(@Valid @RequestBody PlanRequest q){
    permissions.require(Permissions.EXAM_MANAGE);
    var window=com.talent.platform.schedule.TimeWindow.resolve(q.scheduleMode()==null?"MANUAL":q.scheduleMode(),q.startsAt(),q.endsAt(),q.baseDate(),q.offsetDays(),com.talent.platform.schedule.TimeWindow.now());
    if(!window.endsAt().isAfter(window.startsAt()))throw new BusinessException(400,"考试结束时间必须晚于开始时间");
    if(Duration.between(window.startsAt(),window.endsAt()).toMinutes()<q.durationMinutes())throw new BusinessException(400,"考试开放时段不能短于考试时长");
    if(db.queryForObject("select count(*) from exam_paper where id=?",Integer.class,q.paperId())==0)throw new BusinessException(400,"所选试卷不存在");
    var ids=new LinkedHashSet<>(q.employeeIds());
    var batchIds=new LinkedHashSet<>(q.batchIds()==null?List.<Long>of():q.batchIds());
    var businessUnitIds=new LinkedHashSet<>(q.businessUnitIds()==null?List.<Long>of():q.businessUnitIds());
    validateEnabledIds("talent_batch",batchIds,"参考批次");
    validateEnabledIds("business_unit",businessUnitIds,"参考板块");
    String marks=String.join(",",Collections.nCopies(ids.size(),"?"));
    Integer active=db.queryForObject("select count(*) from employee where status='ACTIVE' and id in ("+marks+")",Integer.class,ids.toArray());
    if(active==null||active!=ids.size())throw new BusinessException(400,"参考人员中包含不存在或已停用的员工，请重新筛选");
    LocalDate scoreMonth=YearMonth.from(window.endsAt()).atDay(1);
    Long legacyBatchId=batchIds.size()==1?batchIds.iterator().next():null;
    int violationLimit=q.violationLimit()==null?ExamProctorPolicy.DEFAULT_VIOLATION_LIMIT:q.violationLimit();
    int violationGraceSeconds=q.violationGraceSeconds()==null?ExamProctorPolicy.DEFAULT_VIOLATION_GRACE_SECONDS:q.violationGraceSeconds();
    db.update("insert into exam_plan(paper_id,name,batch_id,starts_at,ends_at,duration_minutes,max_attempts,violation_limit,violation_grace_seconds,score_month,created_by) values(?,?,?,?,?,?,?,?,?,?,?)",q.paperId(),q.name().trim(),legacyBatchId,window.startsAt(),window.endsAt(),q.durationMinutes(),q.maxAttempts(),violationLimit,violationGraceSeconds,scoreMonth,SecurityUtils.current().id());
    Long id=lastId();
    db.update("update exam_plan set schedule_mode=?,base_date=?,offset_days=? where id=?",window.mode(),q.baseDate(),q.offsetDays(),id);
    for(Long batchId:batchIds)db.update("insert into exam_plan_target_batch(plan_id,batch_id) values(?,?)",id,batchId);
    for(Long businessUnitId:businessUnitIds)db.update("insert into exam_plan_target_business_unit(plan_id,business_unit_id) values(?,?)",id,businessUnitId);
    for(Long eid:ids)db.update("insert into exam_assignment(plan_id,employee_id,assigned_by,score_month) values(?,?,?,?)",id,eid,SecurityUtils.current().id(),scoreMonth);
    audit.log("CREATE_EXAM_PLAN","EXAM_PLAN",id,null,Map.of("request",q,"scoreMonth",scoreMonth,"assignedCount",ids.size()));
    return ApiResponse.ok(id);
  }

  @GetMapping("/plans/candidates")
  public ApiResponse<List<Map<String,Object>>> planCandidates(@RequestParam(required=false)String batchIds,@RequestParam(required=false)String businessUnitIds,@RequestParam(required=false)Long classId,@RequestParam(required=false)Long classPositionId,@RequestParam(required=false)String keyword){
    permissions.require(Permissions.EXAM_MANAGE);
    var batches=parseIds(batchIds,"批次");
    var businessUnits=parseIds(businessUnitIds,"板块");
    StringBuilder sql=new StringBuilder("select e.id,e.employee_no,e.name,e.class_id,e.class_position_id,b.name batch_name,cls.label class_name,cp.label class_position_name,bu.name business_unit_name from employee e left join talent_batch b on b.id=e.batch_id left join dictionary_item cls on cls.id=e.class_id and cls.type_code='CLASS' left join dictionary_item cp on cp.id=e.class_position_id and cp.type_code='CLASS_POSITION' left join business_unit bu on bu.id=e.business_unit_id where e.status='ACTIVE'");
    var args=new ArrayList<Object>();
    if(!batches.isEmpty()){sql.append(" and e.batch_id in (").append(String.join(",",Collections.nCopies(batches.size(),"?"))).append(")");args.addAll(batches);}
    if(!businessUnits.isEmpty()){sql.append(" and e.business_unit_id in (").append(String.join(",",Collections.nCopies(businessUnits.size(),"?"))).append(")");args.addAll(businessUnits);}
    if(classId!=null){sql.append(" and e.class_id=?");args.add(classId);}
    if(classPositionId!=null){sql.append(" and e.class_position_id=?");args.add(classPositionId);}
    if(keyword!=null&&!keyword.isBlank()){sql.append(" and (e.name like ? or e.employee_no like ?)");String value="%"+keyword.trim()+"%";args.add(value);args.add(value);}
    sql.append(" order by b.name,bu.name,e.employee_no,e.id");
    return ApiResponse.ok(db.queryForList(sql.toString(),args.toArray()));
  }
  @PostMapping("/plans/{id}/publish") @Transactional public ApiResponse<Void> publishPlan(@PathVariable Long id){
    permissions.require(Permissions.EXAM_MANAGE);var plan=db.queryForMap("select * from exam_plan where id=? and status='DRAFT' for update",id);
    var window=com.talent.platform.schedule.TimeWindow.resolve(plan.get("schedule_mode").toString(),time(plan,"starts_at"),time(plan,"ends_at"),plan.get("base_date")==null?null:LocalDate.parse(plan.get("base_date").toString()),(Integer)plan.get("offset_days"),com.talent.platform.schedule.TimeWindow.now());
    if(!window.endsAt().isAfter(com.talent.platform.schedule.TimeWindow.now())||Duration.between(window.startsAt(),window.endsAt()).toMinutes()<((Number)plan.get("duration_minutes")).longValue())throw new BusinessException(400,"请先调整截止时间，保证开放时段不少于考试时长");
    db.update("update exam_plan set status='PUBLISHED',starts_at=?,ends_at=?,score_month=? where id=?",window.startsAt(),window.endsAt(),YearMonth.from(window.endsAt()).atDay(1),id);
    db.update("update exam_assignment set score_month=? where plan_id=?",YearMonth.from(window.endsAt()).atDay(1),id);audit.log("PUBLISH_EXAM_PLAN","EXAM_PLAN",id,null,null);return ApiResponse.ok(null);
  }
  @DeleteMapping("/plans/{id}") @Transactional public ApiResponse<Void> deletePlan(@PathVariable Long id){
    permissions.require(Permissions.EXAM_MANAGE);
    var rows=db.queryForList("select id,name,status from exam_plan where id=? for update",id);
    if(rows.isEmpty())throw new BusinessException(404,"考试不存在");
    var before=rows.get(0);String name=String.valueOf(before.get("name"));String status=String.valueOf(before.get("status"));
    int assignments=examCount("select count(*) from exam_assignment where plan_id=?",id);
    int attempts=examCount("select count(*) from exam_attempt where plan_id=?",id);
    // 权重表按 source_kind 区分在线考试（PLAN）与历史导入考试（LEGACY），两者 id 会撞号，引用判定必须限定 PLAN。
    var templateRefs=db.queryForList("select t.name from evaluation_template_source_weight w join evaluation_template t on t.id=w.template_id where w.component_type='EXAM' and w.source_kind='PLAN' and w.source_id=? and t.status<>'DELETED' order by t.name",String.class,id);
    var schemeRefs=db.queryForList("select concat(coalesce(t.name,concat('评分方案#',s.id)),'（',case when s.period_type='MONTH' then date_format(s.effective_month,'%Y-%m') else s.effective_quarter end,'）') from score_scheme_source_weight w join score_scheme s on s.id=w.scheme_id left join evaluation_template t on t.id=s.template_id where w.component_type='EXAM' and w.source_kind='PLAN' and w.source_id=? and s.status<>'DELETED' order by 1",String.class,id);
    String blocked=ExamDeletionPolicy.blockingReason(name,status,assignments,attempts,templateRefs,schemeRefs);
    if(blocked!=null)throw new BusinessException(409,blocked);
    // 已软删的评价模板／评分方案不再作为计分口径，其残留引用行随考试一并清理，避免留下指向不存在考试的悬空权重；清理同样只针对 PLAN，不能误删同号 LEGACY 考试。
    db.update("delete from evaluation_template_source_weight where component_type='EXAM' and source_kind='PLAN' and source_id=? and template_id in (select id from evaluation_template where status='DELETED')",id);
    db.update("delete from score_scheme_source_weight where component_type='EXAM' and source_kind='PLAN' and source_id=? and scheme_id in (select id from score_scheme where status='DELETED')",id);
    db.update("delete from exam_assignment where plan_id=?",id);
    db.update("delete from exam_plan_target_batch where plan_id=?",id);
    db.update("delete from exam_plan_target_business_unit where plan_id=?",id);
    db.update("delete from exam_plan_target_station where plan_id=?",id);
    db.update("delete from submission_opportunity where resource_type='EXAM' and resource_id=?",id);
    db.update("delete from exam_plan where id=?",id);
    audit.log("DELETE_EXAM_PLAN","EXAM_PLAN",id,before,Map.of("name",name,"status",status,"assignments",assignments,"attempts",attempts));
    return ApiResponse.ok(null);
  }
  @PostMapping("/plans/{id}/assign") public ApiResponse<Integer> assign(@PathVariable Long id,@RequestBody Map<String,List<Long>> body){permissions.require(Permissions.EXAM_MANAGE);int n=0;for(Long eid:new LinkedHashSet<>(body.getOrDefault("employeeIds",List.of())))n+=db.update("insert ignore into exam_assignment(plan_id,employee_id,assigned_by) values(?,?,?)",id,eid,SecurityUtils.current().id());audit.log("ASSIGN_EXAM","EXAM_PLAN",id,null,Map.of("count",n));return ApiResponse.ok(n);}
  @GetMapping("/plans") public ApiResponse<List<Map<String,Object>>> plans(){var u=SecurityUtils.current();if("ALL".equals(u.dataScope()))return ApiResponse.ok(db.queryForList("select p.*,ep.name paper_name,(select count(*) from exam_assignment a where a.plan_id=p.id) assigned_count,coalesce((select group_concat(b.name order by b.name separator '、') from exam_plan_target_batch x join talent_batch b on b.id=x.batch_id where x.plan_id=p.id),'全部') target_batch_names,coalesce((select group_concat(bu.name order by bu.name separator '、') from exam_plan_target_business_unit x join business_unit bu on bu.id=x.business_unit_id where x.plan_id=p.id),'全部') target_business_unit_names,case when p.status='DRAFT' then 'DRAFT' when p.ends_at<now() then 'ENDED' when p.starts_at>now() then 'UPCOMING' else 'OPEN' end plan_phase from exam_plan p join exam_paper ep on ep.id=p.paper_id order by p.starts_at desc"));var f=permissions.employeeFilter("e");String latest="(select x.status from exam_attempt x where x.plan_id=p.id and x.employee_id=e.id order by x.attempt_no desc limit 1)";String sql="select p.id,p.name,coalesce(a.window_starts_at,p.starts_at) starts_at,coalesce(a.window_ends_at,p.ends_at) ends_at,p.duration_minutes,p.max_attempts,p.violation_limit,p.violation_grace_seconds,p.status,(select count(*) from submission_opportunity o where o.resource_type='EXAM' and o.resource_id=p.id and o.participant_id=e.id and o.status='ACTIVE' and o.starts_at<=now() and o.ends_at>now()) personal_opportunity,ep.name paper_name,case when coalesce(a.window_ends_at,p.ends_at)<now() then 'ENDED' when coalesce(a.window_starts_at,p.starts_at)>now() then 'UPCOMING' else 'OPEN' end plan_phase,(select count(*) from exam_attempt x where x.plan_id=p.id and x.employee_id=e.id) attempt_count,case when exists(select 1 from exam_attempt x where x.plan_id=p.id and x.employee_id=e.id and x.status='IN_PROGRESS' and x.deadline_at>=now()) then 'IN_PROGRESS' when "+latest+"='PENDING_REVIEW' then 'PENDING_REVIEW' when "+latest+"='GRADED' then 'COMPLETED' when coalesce(a.window_ends_at,p.ends_at)<now() and not exists(select 1 from exam_attempt x where x.plan_id=p.id and x.employee_id=e.id) then 'ABSENT' when coalesce(a.window_starts_at,p.starts_at)>now() then 'NOT_STARTED' else 'READY' end participation_status from exam_plan p join exam_paper ep on ep.id=p.paper_id join exam_assignment a on a.plan_id=p.id join employee e on e.id=a.employee_id where p.status='PUBLISHED'"+f.sql()+" order by p.starts_at desc";return ApiResponse.ok(db.queryForList(sql,f.args().toArray()));}
  @PostMapping("/plans/{id}/attempts")
  @Transactional
  public ApiResponse<Map<String,Object>> start(@PathVariable Long id,@Valid @RequestBody(required=false) StartAttemptRequest request) throws Exception {
    var user = SecurityUtils.current();
    if (!"EMPLOYEE".equals(user.role())) throw new BusinessException(403, "仅员工可参加考试");
    String requestedMode = ExamProctorPolicy.normalizeMode(request == null ? null : request.proctorMode());
    boolean fullscreenCapable = request == null || !Boolean.FALSE.equals(request.fullscreenCapable());
    String clientContext = request == null ? null : trim(request.clientContext());
    Long employeeId = db.queryForObject("select id from employee where user_id=?", Long.class, user.id());
    var plans = db.queryForList("""
        select p.*,ep.id paper_id,ep.dynamic_assembly
        from exam_plan p join exam_paper ep on ep.id=p.paper_id
        where p.id=? and p.status='PUBLISHED'
        """, id);
    if (plans.isEmpty()) throw new BusinessException(404, "考试计划不存在或尚未发布");
    var plan = plans.get(0);
    var assignmentRows=db.queryForList("select * from exam_assignment where plan_id=? and employee_id=? for update",id,employeeId);
    if(assignmentRows.isEmpty())throw new BusinessException(403,"未被安排参加该考试");
    var opportunity=schedules.activeOpportunity("EXAM",id,employeeId);
    LocalDateTime now=com.talent.platform.schedule.TimeWindow.now(),from=opportunity==null?time(plan,"starts_at"):time(opportunity,"starts_at"),to=opportunity==null?time(plan,"ends_at"):time(opportunity,"ends_at");
    var active = db.queryForList("select id,proctor_mode from exam_attempt where plan_id=? and employee_id=? and status='IN_PROGRESS' and deadline_at>now() order by attempt_no desc limit 1",
            id, employeeId);
    if (!active.isEmpty()) {
      var current = active.get(0);
      Long attemptId = ((Number)current.get("id")).longValue();
      String resolvedMode = ExamProctorPolicy.resolveAttemptMode(String.valueOf(current.get("proctor_mode")), requestedMode);
      db.update("update exam_attempt set proctor_mode=?,fullscreen_capable=?,client_context=? where id=?",
          resolvedMode, fullscreenCapable, clientContext, attemptId);
      return ApiResponse.ok(attemptPayload(attemptId, true));
    }

    if(opportunity==null&&assignmentRows.get(0).get("window_ends_at")!=null)throw new BusinessException(400,"个人补考机会已使用、尚未开始或已到期");
    new com.talent.platform.schedule.TimeWindow(from,to,"MANUAL").requireOpen();
    Integer attemptNo = db.queryForObject("select count(*)+1 from exam_attempt where plan_id=? and employee_id=?",
            Integer.class, id, employeeId);
    if (opportunity==null && db.queryForObject("select count(*) from exam_attempt where plan_id=? and employee_id=? and opportunity_id is null",Integer.class,id,employeeId) >= ((Number)plan.get("max_attempts")).intValue())
      throw new BusinessException(400, "考试次数已用完");
    LocalDateTime deadline = now.plusMinutes(((Number)plan.get("duration_minutes")).longValue());
    if (deadline.isAfter(to)) deadline = to;
    db.update("insert into exam_attempt(plan_id,employee_id,attempt_no,deadline_at,proctor_mode,fullscreen_capable,client_context,opportunity_id) values(?,?,?,?,?,?,?,?)",
            id, employeeId, attemptNo, deadline, requestedMode, fullscreenCapable, clientContext,opportunity==null?null:opportunity.get("id"));
    Long attemptId = lastId();
    schedules.consume(opportunity==null?null:opportunity.get("id"));
    if (truthy(plan.get("dynamic_assembly")))
      assembleDynamicAttempt(attemptId, ((Number)plan.get("paper_id")).longValue(), employeeId);
    return ApiResponse.ok(attemptPayload(attemptId, true));
  }
  @GetMapping("/attempts/{id}") public ApiResponse<Map<String,Object>> attempt(@PathVariable Long id){assertAttempt(id);return ApiResponse.ok(attemptPayload(id,true));}
  @GetMapping("/attempts/{id}/status")
  @Transactional
  public ApiResponse<AttemptStatusResult> attemptStatus(@PathVariable Long id)throws Exception{
    assertOwnAttempt(id);
    var attempt=db.queryForMap("select a.status,a.deadline_at,a.violation_deadline_at,p.violation_limit,p.violation_grace_seconds from exam_attempt a join exam_plan p on p.id=a.plan_id where a.id=? for update",id);
    String status=String.valueOf(attempt.get("status"));LocalDateTime now=LocalDateTime.now(),violationDeadline=nullableTime(attempt,"violation_deadline_at");
    if("IN_PROGRESS".equals(status)&&ExamProctorPolicy.deadlineReached(time(attempt,"deadline_at"),now)){var result=scoring.score(id,"TIMEOUT");status=String.valueOf(result.get("status"));violationDeadline=null;audit.log("AUTO_SUBMIT_EXAM_TIMEOUT","EXAM_ATTEMPT",id,null,result);}
    else if("IN_PROGRESS".equals(status)&&ExamProctorPolicy.violationGraceExpired(violationDeadline,now)){var result=scoring.score(id,"ANTI_CHEAT_TIMEOUT");status=String.valueOf(result.get("status"));violationDeadline=null;audit.log("AUTO_SUBMIT_EXAM_VIOLATION_TIMEOUT","EXAM_ATTEMPT",id,null,result);}
    return ApiResponse.ok(attemptStatusResult(id,status,violationDeadline,attempt));
  }
  @PutMapping("/attempts/{id}/answers") public ApiResponse<Void> save(@PathVariable Long id,@RequestBody AnswerRequest q)throws Exception{assertOwnActiveAttempt(id);if(attemptQuestionScore(id,q.questionId())==null)throw new BusinessException(400,"题目不属于该试卷");db.update("insert into exam_answer(attempt_id,question_id,answer_json) values(?,?,?) on duplicate key update answer_json=values(answer_json),saved_at=now()",id,q.questionId(),json(q.answer()));return ApiResponse.ok(null);}
  @PostMapping("/attempts/{id}/events")
  @Transactional
  public ApiResponse<EventResult> event(@PathVariable Long id,@Valid @RequestBody EventRequest q)throws Exception{
    assertOwnAttempt(id);
    var attempt=db.queryForMap("select a.status,a.deadline_at,a.proctor_mode,a.active_violation_key,a.violation_deadline_at,p.violation_limit,p.violation_grace_seconds from exam_attempt a join exam_plan p on p.id=a.plan_id where a.id=? for update",id);
    String status=String.valueOf(attempt.get("status"));
    int count=violationCount(id),limit=intValue(attempt,"violation_limit",ExamProctorPolicy.DEFAULT_VIOLATION_LIMIT),graceSeconds=intValue(attempt,"violation_grace_seconds",ExamProctorPolicy.DEFAULT_VIOLATION_GRACE_SECONDS);
    LocalDateTime now=LocalDateTime.now(),violationDeadline=nullableTime(attempt,"violation_deadline_at");
    if(!"IN_PROGRESS".equals(status))return ApiResponse.ok(eventResult(count,limit,graceSeconds,violationDeadline,true,status));
    if(ExamProctorPolicy.deadlineReached(time(attempt,"deadline_at"),now))return ApiResponse.ok(autoSubmitEvent(id,count,limit,graceSeconds,"TIMEOUT","AUTO_SUBMIT_EXAM_TIMEOUT",null));
    if(ExamProctorPolicy.violationGraceExpired(violationDeadline,now))return ApiResponse.ok(autoSubmitEvent(id,count,limit,graceSeconds,"ANTI_CHEAT_TIMEOUT","AUTO_SUBMIT_EXAM_VIOLATION_TIMEOUT",null));
    int inserted=db.update("insert ignore into exam_proctor_event(attempt_id,event_type,detail,violation_key) values(?,?,?,?)",id,q.type(),q.detail(),q.eventId());
    count=violationCount(id);
    if(ExamProctorPolicy.shouldAutoSubmit(count,limit))return ApiResponse.ok(autoSubmitEvent(id,count,limit,graceSeconds,"ANTI_CHEAT","AUTO_SUBMIT_EXAM_ANTI_CHEAT",Map.of("violationCount",count,"lastEvent",q)));
    if(inserted>0&&ExamProctorPolicy.isViolation(String.valueOf(attempt.get("proctor_mode")),q.type())&&attempt.get("active_violation_key")==null){
      violationDeadline=ExamProctorPolicy.violationDeadline(now,graceSeconds);
      db.update("update exam_attempt set active_violation_key=?,violation_deadline_at=? where id=? and active_violation_key is null",q.eventId(),violationDeadline,id);
    }
    return ApiResponse.ok(eventResult(count,limit,graceSeconds,violationDeadline,false,status));
  }
  @PostMapping("/attempts/{id}/violations/recover")
  @Transactional
  public ApiResponse<AttemptStatusResult> recoverViolation(@PathVariable Long id,@Valid @RequestBody RecoverViolationRequest q)throws Exception{
    assertOwnAttempt(id);
    var attempt=db.queryForMap("select a.status,a.deadline_at,a.active_violation_key,a.violation_deadline_at,p.violation_limit,p.violation_grace_seconds from exam_attempt a join exam_plan p on p.id=a.plan_id where a.id=? for update",id);
    String status=String.valueOf(attempt.get("status"));
    LocalDateTime deadline=nullableTime(attempt,"violation_deadline_at"),now=LocalDateTime.now();
    if("IN_PROGRESS".equals(status)&&ExamProctorPolicy.violationGraceExpired(deadline,now)){
      var result=scoring.score(id,"ANTI_CHEAT_TIMEOUT");status=String.valueOf(result.get("status"));audit.log("AUTO_SUBMIT_EXAM_VIOLATION_TIMEOUT","EXAM_ATTEMPT",id,null,result);
    }else if("IN_PROGRESS".equals(status)&&Objects.equals(String.valueOf(attempt.get("active_violation_key")),q.eventId())){
      db.update("update exam_attempt set active_violation_key=null,violation_deadline_at=null where id=?",id);deadline=null;
    }
    return ApiResponse.ok(attemptStatusResult(id,status,deadline));
  }
  @PostMapping("/attempts/{id}/timeout") @Transactional public ApiResponse<Map<String,Object>> timeout(@PathVariable Long id)throws Exception{assertOwnAttempt(id);var attempt=db.queryForMap("select status,deadline_at from exam_attempt where id=? for update",id);String status=String.valueOf(attempt.get("status"));if(!"IN_PROGRESS".equals(status))return ApiResponse.ok(Map.of("status",status));if(!ExamProctorPolicy.deadlineReached(time(attempt,"deadline_at"),LocalDateTime.now()))throw new BusinessException(400,"考试尚未到达截止时间");var result=scoring.score(id,"TIMEOUT");audit.log("AUTO_SUBMIT_EXAM_TIMEOUT","EXAM_ATTEMPT",id,null,result);return ApiResponse.ok(result);}
  @PostMapping("/attempts/{id}/submit") @Transactional public ApiResponse<Map<String,Object>> submit(@PathVariable Long id)throws Exception{assertOwnAttempt(id);var attempt=db.queryForMap("select a.status,a.deadline_at,p.ends_at from exam_attempt a join exam_plan p on p.id=a.plan_id where a.id=? for update",id);String status=String.valueOf(attempt.get("status"));LocalDateTime availableAt=time(attempt,"ends_at");var response=new LinkedHashMap<String,Object>();if(!"IN_PROGRESS".equals(status)){response.put("status",status);response.put("scoreAvailableAt",availableAt);response.put("alreadySubmitted",true);return ApiResponse.ok(response);}boolean timedOut=ExamProctorPolicy.deadlineReached(time(attempt,"deadline_at"),LocalDateTime.now());var result=scoring.score(id,timedOut?"TIMEOUT":"MANUAL");audit.log(timedOut?"AUTO_SUBMIT_EXAM_TIMEOUT":"SUBMIT_EXAM","EXAM_ATTEMPT",id,null,result);response.put("status",result.get("status"));response.put("scoreAvailableAt",availableAt);response.put("autoSubmitted",timedOut);return ApiResponse.ok(response);}
  @GetMapping("/review") public ApiResponse<List<Map<String,Object>>> reviewQueue(){permissions.require(Permissions.EXAM_MANAGE);var f=permissions.employeeFilter("e");return ApiResponse.ok(db.queryForList("select a.id,a.plan_id,a.status,a.objective_score,a.total_score,a.published,a.proctor_mode,a.started_at,a.submitted_at,e.name employee_name,p.name exam_name,(select count(*) from exam_proctor_event x where x.attempt_id=a.id and (x.event_type='HIDDEN' or (a.proctor_mode='FULLSCREEN_STRICT' and x.event_type in ('BLUR','EXIT_FULLSCREEN')))) event_count from exam_attempt a join employee e on e.id=a.employee_id join exam_plan p on p.id=a.plan_id where a.status in ('PENDING_REVIEW','GRADED')"+f.sql()+" order by a.submitted_at",f.args().toArray()));}
  @PutMapping("/attempts/{attemptId}/questions/{questionId}/grade")
  public ApiResponse<Void> grade(@PathVariable Long attemptId,@PathVariable Long questionId,@Valid @RequestBody GradeRequest q){
    permissions.require(Permissions.EXAM_MANAGE);
    BigDecimal max = subjectiveQuestionScore(attemptId, questionId);
    if (max == null) throw new BusinessException(404, "主观题不存在或不属于该答卷");
    if (q.score().compareTo(max) > 0) throw new BusinessException(400, "得分不能超过题目分值");
    db.update("update exam_answer set score=?,reviewer_comment=?,reviewed_by=? where attempt_id=? and question_id=?",
            q.score(),q.comment(),SecurityUtils.current().id(),attemptId,questionId);
    Integer pending = db.queryForObject("""
        select count(*) from (
          select q.id from exam_attempt a
            join exam_plan p on p.id=a.plan_id
            join exam_paper ep on ep.id=p.paper_id and ep.dynamic_assembly=false
            join exam_paper_question pq on pq.paper_id=ep.id
            join question_bank q on q.id=pq.question_id
            where a.id=? and q.question_type='SHORT'
          union all
          select q.id from exam_attempt_question aq
            join question_bank q on q.id=aq.question_id
            where aq.attempt_id=? and q.question_type='SHORT'
        ) questions
        left join exam_answer x on x.attempt_id=? and x.question_id=questions.id
        where x.score is null
        """, Integer.class,attemptId,attemptId,attemptId);
    if(pending==0)
      db.update("update exam_attempt a set subjective_score=(select coalesce(sum(score),0) from exam_answer where attempt_id=a.id)-coalesce(a.objective_score,0),total_score=(select coalesce(sum(score),0) from exam_answer where attempt_id=a.id),status='GRADED' where a.id=?",attemptId);
    audit.log("GRADE_EXAM_ANSWER","EXAM_ATTEMPT",attemptId,null,q);
    return ApiResponse.ok(null);
  }
  @PostMapping("/attempts/{id}/publish") public ApiResponse<Void> publishResult(@PathVariable Long id){permissions.require(Permissions.EXAM_MANAGE);throw new BusinessException(400,"成绩将在整场考试结束后由系统自动发布，无需人工审批");}
  @PostMapping("/results/manage/plans/{planId}/publish") public ApiResponse<Integer> publishPlanResults(@PathVariable Long planId){permissions.require(Permissions.EXAM_MANAGE);throw new BusinessException(400,"成绩将在整场考试结束后由系统自动发布，无需人工审批");}
  @GetMapping("/results/manage") public ApiResponse<List<Map<String,Object>>> managedResults(){permissions.require(Permissions.EXAM_MANAGE);var f=permissions.employeeFilter("e");String online="select a.id,a.attempt_no,a.total_score,a.submitted_at,a.published,a.proctor_mode,e.id employee_id,e.name employee_name,p.name exam_name,coalesce((select ea2.score_month from exam_assignment ea2 where ea2.plan_id=p.id and ea2.employee_id=e.id),p.score_month) score_month,(select count(*) from exam_proctor_event x where x.attempt_id=a.id and (x.event_type='HIDDEN' or (a.proctor_mode='FULLSCREEN_STRICT' and x.event_type in ('BLUR','EXIT_FULLSCREEN')))) event_count,'ONLINE' source_type,false read_only from exam_attempt a join employee e on e.id=a.employee_id join exam_plan p on p.id=a.plan_id where a.status='GRADED'"+f.sql();String history="select r.id,r.attempt_no,r.score total_score,r.taken_at submitted_at,true published,null proctor_mode,e.id employee_id,e.name employee_name,x.name exam_name,x.score_month,0 event_count,'HISTORICAL' source_type,true read_only from legacy_exam_result r join legacy_exam x on x.id=r.exam_id join employee e on e.id=r.employee_id join history_import_batch b on b.id=r.batch_id where r.active=true and b.status='PUBLISHED'"+f.sql();var args=new ArrayList<Object>();args.addAll(f.args());args.addAll(f.args());return ApiResponse.ok(db.queryForList("select * from ("+online+" union all "+history+") x order by submitted_at desc",args.toArray()));}
  @GetMapping("/results/manage/plans") public ApiResponse<List<Map<String,Object>>> managedResultPlans(){permissions.require(Permissions.EXAM_MANAGE);String base="select p.id,p.name,ep.name paper_name,p.starts_at,p.ends_at,p.status,p.score_month,(select count(*) from exam_assignment ea where ea.plan_id=p.id) assigned_count,(select count(distinct a.employee_id) from exam_attempt a where a.plan_id=p.id) participant_count,(select count(*) from exam_assignment ea where ea.plan_id=p.id and exists(select 1 from exam_attempt a where a.plan_id=p.id and a.employee_id=ea.employee_id and a.status='GRADED')) completed_count,(select count(*) from exam_assignment ea where ea.plan_id=p.id and p.ends_at<now() and not exists(select 1 from exam_attempt a where a.plan_id=p.id and a.employee_id=ea.employee_id)) absent_count,(select count(*) from exam_assignment ea where ea.plan_id=p.id and exists(select 1 from exam_attempt a where a.plan_id=p.id and a.employee_id=ea.employee_id and a.status='GRADED' and a.published=true)) published_count,case when p.ends_at<now() then 'ENDED' when p.starts_at>now() then 'UPCOMING' else 'OPEN' end plan_phase from exam_plan p join exam_paper ep on ep.id=p.paper_id where p.status='PUBLISHED'";String sql="select x.*,(x.assigned_count-x.completed_count-x.absent_count) incomplete_count,case when x.completed_count=0 then 'NOT_READY' when x.published_count=0 then 'UNPUBLISHED' when x.published_count<x.completed_count then 'PARTIAL' else 'PUBLISHED' end publication_status from ("+base+") x order by x.starts_at desc";return ApiResponse.ok(db.queryForList(sql));}
  @GetMapping("/results/manage/plans/{planId}") public ApiResponse<List<Map<String,Object>>> managedPlanResults(@PathVariable Long planId){permissions.require(Permissions.EXAM_MANAGE);Integer exists=db.queryForObject("select count(*) from exam_plan where id=?",Integer.class,planId);if(exists==0)throw new BusinessException(404,"考试计划不存在");String sql="select e.id employee_id,e.employee_no,e.name employee_name,e.class_id,cls.label class_name,e.class_position_id,cp.label class_position_name,a.id,a.attempt_no,a.status attempt_status,a.proctor_mode,a.started_at,a.submitted_at,a.total_score,a.published,(select count(*) from exam_proctor_event x where x.attempt_id=a.id and (x.event_type='HIDDEN' or (a.proctor_mode='FULLSCREEN_STRICT' and x.event_type in ('BLUR','EXIT_FULLSCREEN')))) event_count,case when a.status='GRADED' then 'COMPLETED' when coalesce(ea.window_ends_at,p.ends_at)<now() and a.id is null then 'ABSENT' when a.status='IN_PROGRESS' then 'IN_PROGRESS' when a.id is null then 'NOT_STARTED' else 'INCOMPLETE' end participation_status from exam_assignment ea join employee e on e.id=ea.employee_id left join dictionary_item cls on cls.id=e.class_id and cls.type_code='CLASS' left join dictionary_item cp on cp.id=e.class_position_id and cp.type_code='CLASS_POSITION' join exam_plan p on p.id=ea.plan_id left join exam_attempt a on a.id=(select aa.id from exam_attempt aa where aa.plan_id=ea.plan_id and aa.employee_id=ea.employee_id order by (aa.status='GRADED') desc,aa.attempt_no desc limit 1) where ea.plan_id=? order by e.employee_no,e.id";return ApiResponse.ok(db.queryForList(sql,planId));}
  @GetMapping("/results")
  public ApiResponse<List<Map<String,Object>>> results(@RequestParam(required=false) Long employeeId) {
    if (employeeId != null) permissions.requireEmployee(employeeId);
    var scope = permissions.employeeFilter("e");
    String filter = scope.sql() + (employeeId == null ? "" : " and e.id=?");
    String published = """
        select a.id,a.attempt_no,a.total_score,a.submitted_at,e.id employee_id,e.name employee_name,
               e.employee_no,p.name exam_name,date(a.started_at) exam_date,
               coalesce(ea.score_month,p.score_month) score_month,
               'COMPLETED' result_status,'ONLINE' source_type,false read_only
        from exam_attempt a join employee e on e.id=a.employee_id
        join exam_plan p on p.id=a.plan_id
        left join exam_assignment ea on ea.plan_id=p.id and ea.employee_id=e.id
        where a.published=true
        """ + filter;
    String absent = """
        select null id,0 attempt_no,cast(0 as decimal(5,2)) total_score,null submitted_at,
               e.id employee_id,e.name employee_name,e.employee_no,p.name exam_name,
               date(coalesce(ea.window_starts_at,p.starts_at)) exam_date,
               coalesce(ea.score_month,p.score_month) score_month,
               'ABSENT' result_status,'ONLINE' source_type,false read_only
        from exam_assignment ea join employee e on e.id=ea.employee_id
        join exam_plan p on p.id=ea.plan_id
        where p.status='PUBLISHED' and coalesce(ea.window_ends_at,p.ends_at)<now()
          and not exists(select 1 from exam_attempt a where a.plan_id=p.id and a.employee_id=e.id)
        """ + filter;
    String historical = """
        select r.id,r.attempt_no,case when r.result_status='COMPLETED' then r.score else 0 end total_score,
               r.taken_at submitted_at,e.id employee_id,e.name employee_name,e.employee_no,x.name exam_name,
               x.exam_date,x.score_month,r.result_status,'HISTORICAL' source_type,true read_only
        from legacy_exam_result r join legacy_exam x on x.id=r.exam_id
        join employee e on e.id=r.employee_id join history_import_batch b on b.id=r.batch_id
        where r.active=true and b.status='PUBLISHED'
        """ + filter;
    var filters = new ArrayList<Object>(scope.args());
    if (employeeId != null) filters.add(employeeId);
    var args = new ArrayList<Object>();
    for (int i = 0; i < 3; i++) args.addAll(filters);
    return ApiResponse.ok(db.queryForList(
        "select * from (" + String.join(" union all ", published, absent, historical)
            + ") exam_result order by score_month desc,exam_name", args.toArray()));
  }

  @GetMapping("/results/export")
  public void exportResults(@RequestParam(required=false) Long planId,
                            @RequestParam(required=false) String month,
                            @RequestParam(required=false) String major,
                            HttpServletResponse response) throws Exception {
    permissions.require(Permissions.EXAM_MANAGE);
    var scope = permissions.employeeFilter("e");
    StringBuilder sql = new StringBuilder("""
        select e.name employee_name,e.employee_no,b.name batch_name,bu.name business_unit_name,cls.label class_name,coalesce(e.major,'') major,p.name exam_name,coalesce((select ea2.score_month from exam_assignment ea2 where ea2.plan_id=p.id and ea2.employee_id=e.id),p.score_month) score_month,
               a.attempt_no,a.objective_score,a.subjective_score,a.total_score,a.status,a.proctor_mode,a.submitted_at
        from exam_attempt a
        join employee e on e.id=a.employee_id
        join exam_plan p on p.id=a.plan_id
        left join talent_batch b on b.id=e.batch_id
        left join business_unit bu on bu.id=e.business_unit_id
        left join dictionary_item cls on cls.id=e.class_id and cls.type_code='CLASS'
        where a.published=true
        """).append(scope.sql());
    var args = new ArrayList<Object>(scope.args());
    if (planId != null) {
      sql.append(" and a.plan_id=?");
      args.add(planId);
    }
    if (month != null && !month.isBlank()) {
      LocalDate scoreMonth;
      try {
        scoreMonth = YearMonth.parse(month.trim()).atDay(1);
      } catch (Exception ignored) {
        throw new BusinessException(400, "成绩月份格式应为 yyyy-MM");
      }
      sql.append(" and coalesce((select ea2.score_month from exam_assignment ea2 where ea2.plan_id=p.id and ea2.employee_id=e.id),p.score_month)=?");
      args.add(scoreMonth);
    }
    if (major != null && !major.isBlank()) {
      sql.append(" and e.major=?");
      args.add(major.trim());
    }
    sql.append(" order by p.score_month desc,p.name,e.name,a.attempt_no");

    var rows = new ArrayList<ResultExportRow>(db.query(sql.toString(), (rs,rowNum) -> {
      var row = new ResultExportRow();
      row.setEmployeeName(rs.getString("employee_name"));
      row.setEmployeeNo(rs.getString("employee_no"));
      row.setBatchName(rs.getString("batch_name"));
      row.setBusinessUnitName(rs.getString("business_unit_name"));
      row.setClassName(rs.getString("class_name"));

      row.setMajor(rs.getString("major"));
      row.setExamName(rs.getString("exam_name"));
      var scoreMonth = rs.getDate("score_month");
      row.setScoreMonth(scoreMonth == null ? "" : scoreMonth.toLocalDate().toString());
      row.setAttemptNo(rs.getInt("attempt_no"));
      row.setObjectiveScore(defaultScore(rs.getBigDecimal("objective_score")));
      row.setSubjectiveScore(defaultScore(rs.getBigDecimal("subjective_score")));
      row.setTotalScore(defaultScore(rs.getBigDecimal("total_score")));
      row.setStatus("GRADED".equals(rs.getString("status")) ? "已阅卷" : rs.getString("status"));
      row.setProctorMode(ExamProctorPolicy.MOBILE_COMPATIBLE.equals(rs.getString("proctor_mode")) ? "移动端兼容" : "严格全屏");
      var submitted = rs.getTimestamp("submitted_at");
      row.setSubmittedAt(submitted == null ? "" : submitted.toLocalDateTime().toString());
      return row;
    }, args.toArray()));
    if (planId == null) {
      StringBuilder hs = new StringBuilder("""
          select e.name employee_name,e.employee_no,b.name batch_name,bu.name business_unit_name,cls.label class_name,coalesce(e.major,'') major,
                 x.name exam_name,x.score_month,r.attempt_no,r.objective_score,r.subjective_score,r.score total_score,r.result_status status,
                 r.taken_at submitted_at
          from legacy_exam_result r join legacy_exam x on x.id=r.exam_id
          join employee e on e.id=r.employee_id join history_import_batch hb on hb.id=r.batch_id
          left join talent_batch b on b.id=e.batch_id left join business_unit bu on bu.id=e.business_unit_id
          left join dictionary_item cls on cls.id=e.class_id and cls.type_code='CLASS'
          where r.active=true and hb.status='PUBLISHED'
          """);
      var ha = new ArrayList<Object>();
      hs.append(scope.sql()); ha.addAll(scope.args());
      if (month != null && !month.isBlank()) { LocalDate scoreMonth; try { scoreMonth = YearMonth.parse(month.trim()).atDay(1); } catch (Exception ignored) { throw new BusinessException(400, "成绩月份格式应为 yyyy-MM"); } hs.append(" and x.score_month=?"); ha.add(scoreMonth); }
      if (major != null && !major.isBlank()) { hs.append(" and e.major=?"); ha.add(major.trim()); }
      hs.append(" order by x.score_month desc,x.name,e.name,r.attempt_no");
      rows.addAll(db.query(hs.toString(), (rs,rowNum) -> {
        var row = new ResultExportRow(); row.setEmployeeName(rs.getString("employee_name")); row.setEmployeeNo(rs.getString("employee_no"));
        row.setBatchName(rs.getString("batch_name")); row.setBusinessUnitName(rs.getString("business_unit_name")); row.setClassName(rs.getString("class_name")); row.setMajor(rs.getString("major")); row.setExamName(rs.getString("exam_name"));
        var m=rs.getDate("score_month"); row.setScoreMonth(m==null?"":m.toLocalDate().toString()); row.setAttemptNo(rs.getInt("attempt_no")); row.setObjectiveScore(defaultScore(rs.getBigDecimal("objective_score"))); row.setSubjectiveScore(defaultScore(rs.getBigDecimal("subjective_score"))); row.setTotalScore(defaultScore(rs.getBigDecimal("total_score"))); row.setStatus("COMPLETED".equals(rs.getString("status"))?"历史已发布":rs.getString("status")); row.setProctorMode("历史导入"); var t=rs.getTimestamp("submitted_at"); row.setSubmittedAt(t==null?"":t.toLocalDateTime().toString()); return row;
      }, ha.toArray()));
    }

    response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" +
            URLEncoder.encode("考试成绩.xlsx", StandardCharsets.UTF_8));
    EasyExcel.write(response.getOutputStream(), ResultExportRow.class).sheet("成绩").doWrite(rows);
  }
  private Map<String,Object> attemptPayload(Long id,boolean includeQuestions){
    var attempt = new LinkedHashMap<>(db.queryForMap("""
        select a.id,a.plan_id,a.attempt_no,a.status,a.started_at,a.deadline_at,
               a.proctor_mode,a.fullscreen_capable,a.client_context,a.active_violation_key,a.violation_deadline_at,
               a.objective_score,a.total_score,a.published,p.name exam_name,p.violation_limit,p.violation_grace_seconds,
               ep.randomize_questions,ep.randomize_options,ep.dynamic_assembly
        from exam_attempt a
        join exam_plan p on p.id=a.plan_id
        join exam_paper ep on ep.id=p.paper_id
        where a.id=?
        """,id));
    attempt.put("violation_count",violationCount(id));
    attempt.put("violation_limit",intValue(attempt,"violation_limit",ExamProctorPolicy.DEFAULT_VIOLATION_LIMIT));
    attempt.put("violation_grace_seconds",intValue(attempt,"violation_grace_seconds",ExamProctorPolicy.DEFAULT_VIOLATION_GRACE_SECONDS));
    attempt.put("violation_deadline_epoch_ms",epochMillis(nullableTime(attempt,"violation_deadline_at")));
    attempt.put("server_now_epoch_ms",Instant.now().toEpochMilli());
    attempt.put("deadline_epoch_ms",time(attempt,"deadline_at").atZone(EXAM_ZONE).toInstant().toEpochMilli());
    if(!includeQuestions)return attempt;

    boolean dynamic = truthy(attempt.get("dynamic_assembly"));
    boolean randomizeQuestions = truthy(attempt.get("randomize_questions"));
    String order = randomizeQuestions ? " order by rand(?)" : dynamic ? " order by aq.sort_order" : " order by pq.sort_order";
    String sql = dynamic ? """
        select q.id,q.question_type,q.stem,q.options_json,aq.score,x.answer_json saved_answer,x.score answer_score,x.reviewer_comment
        from exam_attempt_question aq
        join question_bank q on q.id=aq.question_id
        left join exam_answer x on x.attempt_id=aq.attempt_id and x.question_id=q.id
        where aq.attempt_id=?
        """ : """
        select q.id,q.question_type,q.stem,q.options_json,pq.score,x.answer_json saved_answer,x.score answer_score,x.reviewer_comment
        from exam_attempt a
        join exam_plan p on p.id=a.plan_id
        join exam_paper_question pq on pq.paper_id=p.paper_id
        join question_bank q on q.id=pq.question_id
        left join exam_answer x on x.attempt_id=a.id and x.question_id=q.id
        where a.id=?
        """;
    Object[] args = randomizeQuestions ? new Object[]{id,id} : new Object[]{id};
    var questions = db.queryForList(sql+order,args);
    for(var question:questions) {
      try {
        Object raw=question.get("options_json");
        if(raw!=null){
          JsonNode options=mapper.readTree(String.valueOf(raw));
          if(truthy(attempt.get("randomize_options"))&&options.isArray()){
            var values=new ArrayList<JsonNode>();
            options.forEach(values::add);
            Collections.shuffle(values,new Random(id^((Number)question.get("id")).longValue()));
            ArrayNode shuffled=mapper.createArrayNode();
            values.forEach(shuffled::add);
            question.put("options_json",shuffled);
          }else question.put("options_json",options);
        }
        Object saved=question.get("saved_answer");
        if(saved!=null)question.put("saved_answer",mapper.readTree(String.valueOf(saved)));
      }catch(Exception ignored){}
    }
    if (shouldHideScores(SecurityUtils.current().can(Permissions.EXAM_MANAGE),
        attempt.get("published"))) {
      hideUnpublishedScores(attempt, questions);
    }
    attempt.put("questions",questions);
    return attempt;
  }
  static void hideUnpublishedScores(Map<String,Object> attempt,List<Map<String,Object>> questions){
    attempt.remove("objective_score");
    attempt.remove("total_score");
    for(var question:questions){
      question.remove("answer_score");
      question.remove("reviewer_comment");
    }
  }
  static boolean shouldHideScores(boolean canManage,Object published){
    return !canManage&&!truthy(published);
  }
  private int examCount(String sql,Object... args){Integer value=db.queryForObject(sql,Integer.class,args);return value==null?0:value;}
  private int violationCount(Long attemptId){return db.queryForObject("select count(*) from exam_proctor_event x join exam_attempt a on a.id=x.attempt_id where x.attempt_id=? and (x.event_type='HIDDEN' or (a.proctor_mode='FULLSCREEN_STRICT' and x.event_type in ('BLUR','EXIT_FULLSCREEN')))",Integer.class,attemptId);}
  private AttemptStatusResult attemptStatusResult(Long id,String status,LocalDateTime violationDeadline){var attempt=db.queryForMap("select a.deadline_at,p.violation_limit,p.violation_grace_seconds from exam_attempt a join exam_plan p on p.id=a.plan_id where a.id=?",id);return attemptStatusResult(id,status,violationDeadline,attempt);}
  private AttemptStatusResult attemptStatusResult(Long id,String status,LocalDateTime violationDeadline,Map<String,Object> attempt){return new AttemptStatusResult(status,violationCount(id),intValue(attempt,"violation_limit",ExamProctorPolicy.DEFAULT_VIOLATION_LIMIT),intValue(attempt,"violation_grace_seconds",ExamProctorPolicy.DEFAULT_VIOLATION_GRACE_SECONDS),epochMillis(violationDeadline),Instant.now().toEpochMilli(),time(attempt,"deadline_at").atZone(EXAM_ZONE).toInstant().toEpochMilli());}
  private EventResult eventResult(int count,int limit,int graceSeconds,LocalDateTime deadline,boolean autoSubmitted,String status){return new EventResult(count,limit,graceSeconds,epochMillis(deadline),autoSubmitted,status);}
  private EventResult autoSubmitEvent(Long id,int count,int limit,int graceSeconds,String reason,String action,Map<String,Object> details)throws Exception{var result=scoring.score(id,reason);audit.log(action,"EXAM_ATTEMPT",id,null,details==null?result:details);return eventResult(count,limit,graceSeconds,null,true,String.valueOf(result.get("status")));}
  private int intValue(Map<String,Object> values,String key,int fallback){Object raw=values.get(key);return raw instanceof Number number?number.intValue():fallback;}
  private LocalDateTime nullableTime(Map<String,Object> values,String key){Object raw=values.get(key);return raw==null?null:time(values,key);}
  private Long epochMillis(LocalDateTime value){return value==null?null:value.atZone(EXAM_ZONE).toInstant().toEpochMilli();}
  private List<Long> parseIds(String raw,String field){if(raw==null||raw.isBlank())return List.of();try{return Arrays.stream(raw.split(",")).map(String::trim).filter(x->!x.isEmpty()).map(Long::valueOf).distinct().toList();}catch(NumberFormatException e){throw new BusinessException(400,field+"筛选条件无效");}}
  private void validateEnabledIds(String table,Set<Long> ids,String field){if(ids.isEmpty())return;String marks=String.join(",",Collections.nCopies(ids.size(),"?"));Integer count=db.queryForObject("select count(*) from "+table+" where enabled=true and id in ("+marks+")",Integer.class,ids.toArray());if(count==null||count!=ids.size())throw new BusinessException(400,field+"中包含不存在或已停用的选项");}
  private void assertAttempt(Long id){if(SecurityUtils.current().can(Permissions.EXAM_MANAGE))return;if(!"EMPLOYEE".equals(SecurityUtils.current().role()))throw new BusinessException(403,"仅考试管理员或考生本人可查看答卷");var row=db.queryForMap("select employee_id from exam_attempt where id=?",id);permissions.requireEmployee(((Number)row.get("employee_id")).longValue());}
  private void assertOwnAttempt(Long id){var u=SecurityUtils.current();Integer n=db.queryForObject("select count(*) from exam_attempt a join employee e on e.id=a.employee_id where a.id=? and e.user_id=?",Integer.class,id,u.id());if(n==0)throw new BusinessException(403,"无权操作该考试");}
  private void assertOwnActiveAttempt(Long id){var u=SecurityUtils.current();Integer n=db.queryForObject("select count(*) from exam_attempt a join employee e on e.id=a.employee_id where a.id=? and e.user_id=? and a.status='IN_PROGRESS' and a.deadline_at>now()",Integer.class,id,u.id());if(n==0)throw new BusinessException(403,"考试已结束或无权操作");}
  private List<PaperQuestion> manualQuestions(List<PaperQuestion> questions){if(questions==null||questions.isEmpty())throw new BusinessException(400,"手动组卷至少选择一道题");var ids=new HashSet<Long>();for(var q:questions){if(!ids.add(q.questionId()))throw new BusinessException(400,"试卷中不能重复选择同一道题");Integer count=db.queryForObject("select count(*) from question_bank q join exam_question_bank b on b.id=q.bank_id and b.enabled=true where q.id=? and q.enabled=true and q.question_type in ('SINGLE','MULTIPLE','TRUE_FALSE')",Integer.class,q.questionId());if(count==0)throw new BusinessException(400,"自动评分试卷仅支持单选题、多选题和判断题；题目"+q.questionId()+"不可用");}return questions;}
  private List<PaperQuestion> randomQuestions(List<RandomRule> rules) throws Exception {
    var validated = validateRandomRules(rules);
    var result = new ArrayList<PaperQuestion>();
    int order = 1;
    for (var rule : validated) {
      var ids = eligibleQuestionIds(rule, null, false);
      if (ids.size() < rule.count())
        throw new BusinessException(400,typeName(rule.type())+"题库数量不足：需要"+rule.count()+"题，当前可用"+ids.size()+"题");
      Collections.shuffle(ids);
      for(Long id:ids.subList(0,rule.count()))
        result.add(new PaperQuestion(id,rule.score(),order++));
    }
    return result;
  }

  private List<RandomRule> validateRandomRules(List<RandomRule> rules) {
    if(rules==null||rules.isEmpty())throw new BusinessException(400,"请配置随机组卷规则");
    var usedTypes = new HashSet<String>();
    var selected = new ArrayList<RandomRule>();
    for (var rule : rules) {
      if("SHORT".equals(rule.type()))throw new BusinessException(400,"自动评分试卷不支持简答题，请使用单选题、多选题或判断题");
      if(!QUESTION_TYPES.contains(rule.type())||!usedTypes.add(rule.type()))
        throw new BusinessException(400,"随机组卷题型配置无效或重复");
      if(rule.count()>0)selected.add(new RandomRule(rule.type(),rule.count(),rule.score(),normalizeTags(rule.tags()),normalizeIds(rule.bankIds())));
    }
    if(selected.isEmpty())throw new BusinessException(400,"随机组卷至少需要一道题");
    return selected;
  }

  private List<Long> eligibleQuestionIds(RandomRule rule,String major,boolean includeCommon) throws Exception {
    StringBuilder sql = new StringBuilder(
            "select q.id from question_bank q join exam_question_bank b on b.id=q.bank_id and b.enabled=true where q.enabled=true and q.question_type=?");
    var args = new ArrayList<Object>();
    args.add(rule.type());
    var bankIds=normalizeIds(rule.bankIds());
    if(!bankIds.isEmpty()){
      sql.append(" and q.bank_id in (").append(String.join(",",Collections.nCopies(bankIds.size(),"?"))).append(")");
      args.addAll(bankIds);
    }
    var tags = normalizeTags(rule.tags());
    if (!tags.isEmpty()) {
      sql.append(includeCommon
              ? " and (q.tags is null or json_length(q.tags)=0 or json_overlaps(q.tags,cast(? as json)))"
              : " and q.tags is not null and json_overlaps(q.tags,cast(? as json))");
      args.add(jsonTags(tags));
    }
    if (major != null && !major.isBlank()) {
      sql.append(" and (q.tags is null or json_length(q.tags)=0 or json_contains(q.tags,?))");
      args.add(mapper.writeValueAsString(major.trim()));
    } else if (includeCommon) {
      sql.append(" and (q.tags is null or json_length(q.tags)=0)");
    }
    return new ArrayList<>(db.queryForList(sql.toString(),Long.class,args.toArray()));
  }

  private void assembleDynamicAttempt(Long attemptId,Long paperId,Long employeeId) throws Exception {
    String major = db.queryForObject("select major from employee where id=?",String.class,employeeId);
    var rows = db.queryForList(
            "select question_type,count,score,tags,bank_ids from exam_paper_random_rule where paper_id=? order by id",paperId);
    if(rows.isEmpty())throw new BusinessException(400,"动态试卷没有配置抽题规则");
    int sortOrder = 1;
    for (var row : rows) {
      var rule = new RandomRule(
              String.valueOf(row.get("question_type")),
              ((Number)row.get("count")).intValue(),
              new BigDecimal(String.valueOf(row.get("score"))),
              parseJsonTags(row.get("tags")),
              parseJsonIds(row.get("bank_ids")));
      var ids = eligibleQuestionIds(rule,major,true);
      if(ids.size()<rule.count()) {
        String direction = major==null||major.isBlank() ? "未设置专业" : major;
        throw new BusinessException(400,direction+"员工可用的"+typeName(rule.type())+
                "数量不足：需要"+rule.count()+"题，当前可用"+ids.size()+"题");
      }
      Collections.shuffle(ids);
      for(Long questionId:ids.subList(0,rule.count()))
        db.update("insert into exam_attempt_question(attempt_id,question_id,score,sort_order) values(?,?,?,?)",
                attemptId,questionId,rule.score(),sortOrder++);
    }
  }

  private BigDecimal attemptQuestionScore(Long attemptId,Long questionId) {
    var scores = db.queryForList("""
        select score from (
          select pq.score from exam_attempt a
            join exam_plan p on p.id=a.plan_id
            join exam_paper ep on ep.id=p.paper_id and ep.dynamic_assembly=false
            join exam_paper_question pq on pq.paper_id=ep.id
            where a.id=? and pq.question_id=?
          union all
          select aq.score from exam_attempt_question aq
            where aq.attempt_id=? and aq.question_id=?
        ) question_score
        """,BigDecimal.class,attemptId,questionId,attemptId,questionId);
    return scores.isEmpty()?null:scores.get(0);
  }

  private BigDecimal subjectiveQuestionScore(Long attemptId,Long questionId) {
    var scores = db.queryForList("""
        select score from (
          select pq.score from exam_attempt a
            join exam_plan p on p.id=a.plan_id
            join exam_paper ep on ep.id=p.paper_id and ep.dynamic_assembly=false
            join exam_paper_question pq on pq.paper_id=ep.id
            join question_bank q on q.id=pq.question_id and q.question_type='SHORT'
            where a.id=? and q.id=?
          union all
          select aq.score from exam_attempt_question aq
            join question_bank q on q.id=aq.question_id and q.question_type='SHORT'
            where aq.attempt_id=? and q.id=?
        ) question_score
        """,BigDecimal.class,attemptId,questionId,attemptId,questionId);
    return scores.isEmpty()?null:scores.get(0);
  }

  private void requireHundredPoints(BigDecimal total) {
    if(total.compareTo(new BigDecimal("100"))!=0)
      throw new BusinessException(400,"试卷总分必须为100分，当前为"+
              total.stripTrailingZeros().toPlainString()+"分");
  }
  private void validateQuestion(String type,JsonNode options,JsonNode answer){if(!QUESTION_TYPES.contains(type))throw new BusinessException(400,"仅支持单选题、多选题和判断题");if("TRUE_FALSE".equals(type)){if(!answer.isBoolean())throw new BusinessException(400,"判断题答案必须为正确或错误");return;}if(options==null||!options.isArray()||options.size()<2)throw new BusinessException(400,"选择题至少需要两个选项");var values=new HashSet<String>();options.forEach(x->values.add(x.asText()));if(values.size()!=options.size())throw new BusinessException(400,"题目选项不能重复");if("SINGLE".equals(type)){if(!answer.isTextual()||!values.contains(answer.asText()))throw new BusinessException(400,"单选题答案必须是已有选项");}else{if(!answer.isArray()||answer.isEmpty())throw new BusinessException(400,"多选题至少需要一个正确答案");for(JsonNode x:answer)if(!values.contains(x.asText()))throw new BusinessException(400,"多选题答案必须是已有选项");}}
  private QuestionRequest parseImportRow(Long bankId,QuestionImportRow row){
    String type=normalizeType(row.getType());
    String stem=trim(row.getStem());
    if(stem==null)throw new IllegalArgumentException("题干不能为空");
    if(row.getScore()!=null&&row.getScore().compareTo(BigDecimal.ZERO)<=0)throw new IllegalArgumentException("默认分值必须大于0");
    if(row.getScore()!=null&&row.getScore().stripTrailingZeros().scale()>2)throw new IllegalArgumentException("默认分值最多保留两位小数");
    JsonNode options,answer;
    if("TRUE_FALSE".equals(type)){
      options=mapper.valueToTree(List.of(true,false));
      String raw=trim(row.getAnswer());
      if(raw==null)throw new IllegalArgumentException("判断题答案不能为空");
      if(Set.of("正确","对","TRUE","T","1").contains(raw.toUpperCase()))answer=mapper.valueToTree(true);
      else if(Set.of("错误","错","FALSE","F","0").contains(raw.toUpperCase()))answer=mapper.valueToTree(false);
      else throw new IllegalArgumentException("判断题答案应为正确或错误");
    }else{
      var values=new ArrayList<String>();
      for(String value:List.of(orEmpty(row.getOptionA()),orEmpty(row.getOptionB()),orEmpty(row.getOptionC()),orEmpty(row.getOptionD()),orEmpty(row.getOptionE()),orEmpty(row.getOptionF())))if(!value.isBlank())values.add(value.trim());
      if(values.size()<2)throw new IllegalArgumentException("选择题至少填写选项A和选项B");
      options=mapper.valueToTree(values);
      String raw=trim(row.getAnswer());
      if(raw==null)throw new IllegalArgumentException("正确答案不能为空");
      var answerValues=new ArrayList<String>();
      for(String letter:raw.toUpperCase().split("[,，、;；\\s]+")){
        if(letter.length()!=1||letter.charAt(0)<'A'||letter.charAt(0)>='A'+values.size())throw new IllegalArgumentException("正确答案请填写有效选项字母，如A或A,C");
        answerValues.add(values.get(letter.charAt(0)-'A'));
      }
      if("SINGLE".equals(type)){
        if(answerValues.size()!=1)throw new IllegalArgumentException("单选题只能填写一个答案");
        answer=mapper.valueToTree(answerValues.get(0));
      }else{
        if(answerValues.size()<2)throw new IllegalArgumentException("多选题至少填写两个答案");
        answer=mapper.valueToTree(answerValues);
      }
    }
    validateQuestion(type,options,answer);
    return new QuestionRequest(bankId,type,stem,options,answer,trim(row.getExplanation()),row.getScore(),parseTags(row.getTags()));
  }
  private String dedupeKey(String type,String stem){return (type==null?"":type.trim().toUpperCase(Locale.ROOT))+"\u0000"+(stem==null?"":stem.trim());}
  private List<String> parseTags(String raw) {
    if(raw==null||raw.isBlank())return List.of();
    var tags = Arrays.stream(raw.split("[,，、;；]+"))
            .map(String::trim).filter(x->!x.isEmpty()).distinct().toList();
    if(tags.stream().anyMatch(x->x.length()>32))
      throw new IllegalArgumentException("专业标签不能超过32个字符");
    return tags;
  }
  private List<String> normalizeTags(List<String> tags) {
    if(tags==null)return List.of();
    return tags.stream().filter(Objects::nonNull).map(String::trim)
            .filter(x->!x.isEmpty()).distinct().toList();
  }
  private List<String> parseJsonTags(Object raw) throws Exception {
    if(raw==null)return List.of();
    JsonNode node=mapper.readTree(String.valueOf(raw));
    if(!node.isArray())return List.of();
    var tags=new ArrayList<String>();
    node.forEach(x->{if(x.isTextual())tags.add(x.asText());});
    return normalizeTags(tags);
  }
  private String jsonTags(List<String> tags) throws Exception {
    var normalized=normalizeTags(tags);
    return normalized.isEmpty()?null:mapper.writeValueAsString(normalized);
  }
  private List<Long> normalizeIds(List<Long> ids){return ids==null?List.of():ids.stream().filter(Objects::nonNull).distinct().toList();}
  private List<Long> parseJsonIds(Object raw) throws Exception {
    if(raw==null)return List.of();
    JsonNode node=mapper.readTree(String.valueOf(raw));
    if(!node.isArray())return List.of();
    var ids=new ArrayList<Long>();
    node.forEach(x->{if(x.canConvertToLong())ids.add(x.asLong());});
    return normalizeIds(ids);
  }
  private String jsonIds(List<Long> ids) throws Exception {
    var normalized=normalizeIds(ids);
    return normalized.isEmpty()?null:mapper.writeValueAsString(normalized);
  }
  private void requireEnabledBank(Long bankId){Integer count=db.queryForObject("select count(*) from exam_question_bank where id=? and enabled=true",Integer.class,bankId);if(count==null||count==0)throw new BusinessException(400,"所选题库不存在或已停用");}
  private static boolean truthy(Object value) {
    if(value instanceof Boolean bool)return bool;
    if(value instanceof Number number)return number.intValue()!=0;
    return value!=null&&Boolean.parseBoolean(String.valueOf(value));
  }
  private BigDecimal defaultScore(BigDecimal value){return value==null?BigDecimal.ZERO:value;}
  private String normalizeType(String value){String type=trim(value);if(type==null)throw new IllegalArgumentException("题型不能为空");return switch(type.toUpperCase()){case "单选","单选题","SINGLE"->"SINGLE";case "多选","多选题","MULTIPLE"->"MULTIPLE";case "判断","判断题","TRUE_FALSE"->"TRUE_FALSE";default->throw new IllegalArgumentException("题型仅支持单选、多选、判断");};}
  private String typeName(String type){return switch(type){case "SINGLE"->"单选题";case "MULTIPLE"->"多选题";default->"判断题";};}
  private String trim(String value){return value==null||value.isBlank()?null:value.trim();}private String orEmpty(String value){return value==null?"":value;}
  private Long lastId(){return db.queryForObject("select last_insert_id()",Long.class);}private LocalDateTime time(Map<String,Object> m,String key){Object raw=m.get(key);if(raw instanceof LocalDateTime value)return value;if(raw instanceof Timestamp value)return value.toLocalDateTime();if(raw instanceof java.sql.Date value)return value.toLocalDate().atStartOfDay();if(raw instanceof java.util.Date value)return LocalDateTime.ofInstant(value.toInstant(),ZoneId.systemDefault());if(raw instanceof CharSequence value){String text=value.toString().trim();if(text.isEmpty())throw new BusinessException(500,"考试时间数据异常");try{return Timestamp.valueOf(text).toLocalDateTime();}catch(IllegalArgumentException ignored){return LocalDateTime.parse(text.replace(' ','T'));}}throw new BusinessException(500,"考试时间数据异常");}private String json(JsonNode n)throws Exception{return n==null?null:mapper.writeValueAsString(n);}private JsonNode tree(Object x)throws Exception{return x==null?null:mapper.readTree(String.valueOf(x));}
}
