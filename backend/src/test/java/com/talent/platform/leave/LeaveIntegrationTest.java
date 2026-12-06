package com.talent.platform.leave;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.*;
import com.talent.platform.user.UserController;
import com.talent.platform.station.StationResponsibilityService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.core.Authentication;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.ByteArrayInputStream;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Requires a disposable MySQL database, never a production schema. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named="LEAVE_TEST_DB_URL",matches=".+")
class LeaveIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url",()->System.getenv("LEAVE_TEST_DB_URL"));
    properties.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired MockMvc mvc;
  @Autowired LeaveService service;
  @Autowired PermissionService permissions;
  @Autowired UserController accounts;
  @Autowired StationResponsibilityService responsibilities;
  @Autowired com.talent.platform.task.TaskScoringService scoring;
  @MockitoSpyBean AuditService audit;
  long employeeUser,employee,station,otherStation,stationManager,areaManager,director,admin,otherArea;
  String tag;
  LocalDate day(){return LocalDate.now(ZoneId.of("Asia/Shanghai"));}
  long user(String suffix,String role){String username=tag+suffix;db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",username,username,role);long id=db.queryForObject("select id from sys_user where username=?",Long.class,username);db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);return id;}
  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  @BeforeEach void fixture(){
    tag="leave-"+UUID.randomUUID().toString().substring(0,8);
    db.update("insert into service_station(name) values(?),(?)",tag,tag+"-other");
    station=db.queryForObject("select id from service_station where name=?",Long.class,tag);
    otherStation=db.queryForObject("select id from service_station where name=?",Long.class,tag+"-other");
    employeeUser=user("-employee","EMPLOYEE");stationManager=user("-station","STATION_MANAGER");areaManager=user("-area","AREA_MANAGER");director=user("-director","TRAINING_ADMIN");admin=user("-admin","ADMIN");otherArea=user("-outsider","AREA_MANAGER");
    db.update("insert into employee(user_id,employee_no,name,station_id,status) values(?,?,?,?,'ACTIVE')",employeeUser,tag,tag,station);
    employee=db.queryForObject("select id from employee where user_id=?",Long.class,employeeUser);
    db.update("insert into station_manager_scope(user_id,station_id) values(?,?)",stationManager,station);
    db.update("insert into area_manager_scope(user_id,station_id) values(?,?),(?,?)",areaManager,station,otherArea,otherStation);
    login(employeeUser);
  }
  @AfterEach void reset(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();clearInvocations(audit);}
  LeaveService.Form form(LocalDateTime start,LocalDateTime end,long approver,Integer expected){return new LeaveService.Form("RETURN_HOME","PERSONAL",start,end,"测试返家地点","测试回段地点","集成测试请假","紧急情况补提说明",approver,true,UUID.randomUUID().toString(),expected);}
  long submitPast(){return service.submit(form(day().minusDays(1).atTime(8,0),day().minusDays(1).atTime(12,0),stationManager,null),null);}
  void approve(long id,int version,long reviewer){login(reviewer);service.review(id,version,new LeaveService.ReviewForm("APPROVE","同意"));}
  int count(String sql,Object... args){return db.queryForObject(sql,Integer.class,args);}

  @Test void trainingAdminTransferCreatesPersonalTaskAndAllowsApproveAndReject() {
    db.update("update employee set station_id=null where id=?",employee);
    long receiver=user("-receiver","TRAINING_ADMIN");
    var start=day().plusDays(2).atTime(8,0);
    long approved=service.submit(form(start,start.withHour(12),director,null),null);
    long rejected=service.submit(form(start.plusDays(1),start.plusDays(1).withHour(12),director,null),null);
    login(receiver);
    assertThat(service.list("pending",tag,null,null,null,null,null,null,null,1,20).total()).isZero();
    assertThatThrownBy(()->service.review(approved,1,new LeaveService.ReviewForm("APPROVE","")))
        .isInstanceOf(BusinessException.class).hasMessageContaining("指定审批人");
    login(admin);
    service.transfer(approved,1,new LeaveService.TransferForm(receiver,"培训管理员接收"));
    service.transfer(rejected,1,new LeaveService.TransferForm(receiver,"培训管理员接收"));
    login(director);
    assertThat(service.list("pending",tag,null,null,null,null,null,null,null,1,20).total()).isZero();
    login(receiver);
    assertThat(service.list("pending",tag,null,null,null,null,null,null,null,1,20).records())
        .extracting(r->((Number)r.get("request_id")).longValue()).containsExactlyInAnyOrder(approved,rejected);
    service.review(approved,1,new LeaveService.ReviewForm("APPROVE","同意"));
    service.review(rejected,1,new LeaveService.ReviewForm("REJECT","补充说明"));
    assertThat(service.list("pending",tag,null,null,null,null,null,null,null,1,20).total()).isZero();
    assertThat(service.list("reviewed",tag,null,null,null,null,null,null,null,1,20).total()).isEqualTo(2);
    assertThat(service.export("reviewed",tag,null,null,null,null,null,null,null))
        .allMatch(row->row.getReviewer().equals(tag+"-receiver"));
  }

  @Test void systemAdminIsNotATrainingApproverAndCannotTransferToSelf() {
    db.update("update employee set station_id=null where id=?",employee);
    var start=day().plusDays(2).atTime(8,0);
    long id=service.submit(form(start,start.withHour(12),director,null),null);
    login(admin);
    assertThat(service.list("pending",tag,null,null,null,null,null,null,null,1,20).total()).isZero();
    assertThat(service.list("all",tag,null,null,null,null,null,null,null,1,20).total()).isEqualTo(1);
    assertThat(service.transferCandidates(id,1)).noneMatch(row->((Number)row.get("id")).longValue()==admin);
    assertThatThrownBy(()->service.transfer(id,1,new LeaveService.TransferForm(admin,"转交给自己")))
        .isInstanceOf(BusinessException.class).hasMessageContaining("资格");
    assertThatThrownBy(()->service.review(id,1,new LeaveService.ReviewForm("APPROVE","")))
        .isInstanceOf(BusinessException.class).hasMessageContaining("指定审批人");
  }

  @Test void exportIncludesAllPagesAndRespectsEveryFilterAndDataScope() {
    var start=day().plusDays(2).atTime(8,0);
    for(int i=0;i<105;i++) {
      var date=start.plusDays(i);
      service.submit(form(date,date.withHour(12),stationManager,null),null);
    }
    login(admin);
    assertThat(service.list("all",tag,null,null,null,null,null,null,null,1,20).records()).hasSize(20);
    assertThat(service.export("all",tag,null,null,null,null,null,null,null)).hasSize(105);
    var filtered=service.export("all",tag,"PENDING",station,"RETURN_HOME","PENDING",null,start.toLocalDate(),start.plusDays(1).toLocalDate());
    assertThat(filtered).hasSize(2).allMatch(row->row.getEmployeeNo().equals(tag))
        .allMatch(row->row.getDays().compareTo(new java.math.BigDecimal("0.5"))==0)
        .allMatch(row->row.getApprovalStatus().equals("待审批"));
    assertThat(service.export("all",tag,null,otherStation,null,null,null,null,null)).isEmpty();
    assertThat(service.export("all",tag,null,null,"OTHER",null,null,null,null)).isEmpty();
    assertThat(service.export("all",tag,null,null,null,"REJECTED",null,null,null)).isEmpty();
    assertThat(service.export("all",tag,null,null,null,null,"RETURNED",null,null)).isEmpty();
    assertThatThrownBy(()->service.export("all",tag,null,null,null,null,null,start.toLocalDate(),start.minusDays(1).toLocalDate()))
        .isInstanceOf(BusinessException.class).hasMessageContaining("日期范围");
    login(otherArea);
    assertThat(service.export("all",tag,null,null,null,null,null,null,null)).isEmpty();
    long otherEmployee=user("-otherEmployee","EMPLOYEE");
    login(otherEmployee);
    assertThat(service.export("all",tag,null,null,null,null,null,null,null)).isEmpty();
    login(employeeUser);
    assertThat(service.export("mine",tag,null,null,null,null,null,null,null)).hasSize(105);
    long mentor=user("-mentor","MENTOR");login(mentor);
    assertThatThrownBy(()->service.export("all",tag,null,null,null,null,null,null,null))
        .isInstanceOf(BusinessException.class).hasMessageContaining("无权查看");
  }

  @Test void exportHttpRequiresAuthenticationAndProducesReadableWorkbook() throws Exception {
    long id=submitPast();approve(id,1,stationManager);login(employeeUser);
    service.returnFromLeave(id,new LeaveService.ReturnForm(day().minusDays(1).atTime(11,0),"测试回段地点","",1));
    Authentication authentication=SecurityContextHolder.getContext().getAuthentication();
    SecurityContextHolder.clearContext();
    mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/leave-requests/export"))
        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
    var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/leave-requests/export")
        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(authentication))
        .param("view","returned").param("keyword",tag))
        .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn().getResponse();
    assertThat(response.getHeader("Content-Disposition")).contains("filename*=UTF-8''");
    try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
      var sheet=workbook.getSheetAt(0);
      assertThat(sheet.getLastRowNum()).isEqualTo(1);
      assertThat(sheet.getRow(1).getCell(2).getStringCellValue()).isEqualTo(tag);
      assertThat(sheet.getRow(1).getCell(9).getNumericCellValue()).isEqualTo(0.5);
      assertThat(sheet.getRow(1).getCell(18).getStringCellValue()).isEqualTo("已销假");
      assertThat(sheet.getRow(1).getCell(22).getStringCellValue()).isNotBlank();
      assertThat(sheet.getRow(1).getCell(23).getStringCellValue()).isEqualTo("测试回段地点");
    }
  }

  @Test void unassignedEmployeeChoosesExistingTrainingAdminForEveryDuration(){
    db.update("update employee set station_id=null where id=?",employee);
    for(int days:new int[]{0,1,3}) {
      var start=day().plusDays(10+days*5).atTime(8,0);
      var end=days==0?start.withHour(12):start.plusDays(days-1).withHour(18);
      var preview=service.preview(start,end);
      assertThat(preview).containsEntry("level","TRAINING_DIRECTOR");
      @SuppressWarnings("unchecked") var people=(List<Map<String,Object>>)preview.get("approvers");
      assertThat(people).anyMatch(p->((Number)p.get("id")).longValue()==director)
          .allMatch(p->"TRAINING_ADMIN".equals(p.get("role")));
      long id=service.submit(form(start,end,director,null),null);
      assertThat(db.queryForMap("select station_id,approver_level,approver_user_id from leave_request_version where request_id=?",id))
          .containsEntry("station_id",null).containsEntry("approver_level","TRAINING_DIRECTOR").containsEntry("approver_user_id",director);
      approve(id,1,director);
      login(employeeUser);
    }
  }

  @Test void unassignedEmployeeCannotChooseStationOrAreaManager(){
    db.update("update employee set station_id=null where id=?",employee);
    var start=day().plusDays(1).atTime(8,0);
    for(long approver:new long[]{stationManager,areaManager})
      assertThatThrownBy(()->service.submit(form(start,start.withHour(12),approver,null),null))
          .isInstanceOf(BusinessException.class).hasMessageContaining("审批人");
  }

  @Test void unassignedLeaveCanTransferChangeApproveAndReturn(){
    db.update("update employee set station_id=null where id=?",employee);
    long secondDirector=user("-director2","TRAINING_ADMIN");
    long id=service.submit(form(day().minusDays(1).atTime(8,0),day().minusDays(1).atTime(12,0),director,null),null);
    login(admin);
    assertThat(service.transferCandidates(id,1)).anyMatch(p->((Number)p.get("id")).longValue()==secondDirector);
    service.transfer(id,1,new LeaveService.TransferForm(secondDirector,"责任转交"));
    approve(id,1,secondDirector);
    login(employeeUser);
    service.submit(form(day().minusDays(1).atTime(8,0),day().plusDays(1).atTime(12,0),director,1),id);
    approve(id,2,director);
    login(employeeUser);
    service.returnFromLeave(id,new LeaveService.ReturnForm(day().minusDays(1).atTime(11,0),"测试回段地点","",2));
    assertThat(db.queryForObject("select status from leave_request where id=?",String.class,id)).isEqualTo("RETURNED");
  }

  @Test void assignedEmployeeUsesStationFirstThenAreaTrainingOrSign(){
    var start=day().plusDays(1).atTime(8,0);
    assertThat(service.preview(start,start.withHour(12))).containsEntry("level","STATION_MANAGER").containsEntry("multiStage",false);
    assertThat(service.preview(start,start.withHour(18))).containsEntry("level","STATION_MANAGER").containsEntry("multiStage",true);
    assertThat(service.preview(start,start.plusDays(1).withHour(18))).containsEntry("level","STATION_MANAGER").containsEntry("multiStage",true);
    long id=service.submit(form(start,start.plusDays(1).withHour(18),stationManager,null),null);
    approve(id,1,stationManager);
    assertThat(db.queryForObject("select status from leave_request_version where request_id=? and version_no=1",String.class,id)).isEqualTo("PENDING");
    assertThat(db.queryForObject("select approver_level from leave_request_version where request_id=? and version_no=1",String.class,id)).isEqualTo("FINAL_REVIEW");
    login(areaManager);
    var areaPending=service.list("pending",tag,null,null,null,null,null,null,null,1,20).records();
    assertThat(areaPending).extracting(r->((Number)r.get("request_id")).longValue()).contains(id);
    assertThat(areaPending).allMatch(r->Boolean.TRUE.equals(r.get("can_review")));
    login(director);
    var directorPending=service.list("pending",tag,null,null,null,null,null,null,null,1,20).records();
    assertThat(directorPending).extracting(r->((Number)r.get("request_id")).longValue()).contains(id);
    assertThat(directorPending).allMatch(r->Boolean.TRUE.equals(r.get("can_review")));
    approve(id,1,director);
    assertThat(db.queryForObject("select status from leave_request where id=?",String.class,id)).isEqualTo("APPROVED");
    assertThat(db.queryForObject("select approver_level from leave_request_version where request_id=?",String.class,id)).isEqualTo("TRAINING_DIRECTOR");
    login(areaManager);
    assertThat(service.list("pending",tag,null,null,null,null,null,null,null,1,20).total()).isZero();
  }

  @Test void trainingApprovalExcludesDisabledAndUnrelatedRoles(){
    db.update("update employee set station_id=null where id=?",employee);
    long disabled=user("-disabled","TRAINING_ADMIN");
    db.update("update sys_user set enabled=false where id=?",disabled);
    long legacy=user("-legacy","TRAINING_DIRECTOR");
    var start=day().plusDays(1).atTime(8,0);
    assertThat(service.candidates("TRAINING_DIRECTOR",null))
        .allMatch(p->"TRAINING_ADMIN".equals(p.get("role")))
        .noneMatch(p->List.of(disabled,legacy,admin).contains(((Number)p.get("id")).longValue()));
    for(long rejected:new long[]{disabled,legacy,admin})
      assertThatThrownBy(()->service.submit(form(start,start.withHour(12),rejected,null),null))
          .isInstanceOf(BusinessException.class).hasMessageContaining("审批人");
  }

  @Test void trainingAdminCannotApproveAnotherSelectedAdminsLeaveAndMustTransferBeforeDisabling(){
    db.update("update employee set station_id=null where id=?",employee);
    long other=user("-training2","TRAINING_ADMIN");
    var start=day().plusDays(1).atTime(8,0);
    long id=service.submit(form(start,start.withHour(12),director,null),null);
    login(other);
    assertThatThrownBy(()->service.review(id,1,new LeaveService.ReviewForm("APPROVE","")))
        .isInstanceOf(BusinessException.class).hasMessageContaining("指定审批人");
    login(admin);
    assertThatThrownBy(()->accounts.enabled(director,new UserController.EnableRequest(false)))
        .isInstanceOf(BusinessException.class).hasMessageContaining("请先转交");
    service.transfer(id,1,new LeaveService.TransferForm(other,"培训管理员交接"));
    accounts.enabled(director,new UserController.EnableRequest(false));
    approve(id,1,other);
  }

  @Test void approvalPlansReturnAndLateFilingAreDistinct(){
    long id=submitPast();approve(id,1,stationManager);
    assertThat(count("select count(*) from employee_location_report where leave_request_id=?",id)).isZero();
    assertThat(count("select count(*) from leave_reminder where request_id=? and status='OPEN'",id)).isEqualTo(2);
    login(employeeUser);assertThat(service.plans(null)).anyMatch(x->((Number)x.get("request_id")).longValue()==id);
    var returned=new LeaveService.ReturnForm(day().minusDays(1).atTime(11,0),"测试回段地点","",1);
    service.returnFromLeave(id,returned);service.returnFromLeave(id,returned);
    assertThat(count("select count(*) from employee_location_report where leave_request_id=?",id)).isEqualTo(1);
    service.scanOverdue();assertThat(count("select count(*) from leave_reminder where request_id=? and status='OPEN'",id)).isZero();
    @SuppressWarnings("unchecked") var actions=(List<Map<String,Object>>)service.detail(id).get("actions");
    assertThat(actions).anyMatch(x->List.of("true","1").contains(String.valueOf(x.get("late_filing"))));
  }

  @Test void exactApprovalLevelAndScopeAreEnforced(){
    var start=day().plusDays(2).atTime(8,0);var end=start.withHour(18);
    assertThatThrownBy(()->service.submit(form(start,end,areaManager,null),null)).isInstanceOf(BusinessException.class).hasMessageContaining("审批人");
    assertThatThrownBy(()->service.submit(form(start,end,otherArea,null),null)).isInstanceOf(BusinessException.class);
    long id=service.submit(form(start,end,stationManager,null),null);
    login(areaManager);assertThatThrownBy(()->service.review(id,1,new LeaveService.ReviewForm("APPROVE",""))).isInstanceOf(BusinessException.class);
    approve(id,1,stationManager);
    login(otherArea);assertThatThrownBy(()->service.review(id,1,new LeaveService.ReviewForm("APPROVE",""))).isInstanceOf(BusinessException.class);
    approve(id,1,areaManager);
    login(employeeUser);assertThatThrownBy(()->service.submit(form(start.plusHours(1),end.plusHours(1),stationManager,null),null)).isInstanceOf(BusinessException.class).hasMessageContaining("时间段");
    assertThat(permissions.permissions("AREA_MANAGER")).doesNotContain(Permissions.TASK_SCORE,Permissions.EVALUATION_MANAGE,Permissions.EXAM_MANAGE,Permissions.COURSE_MANAGE);
    assertThat(permissions.permissions("UNRECOGNIZED")).isEmpty();
  }

  @Test void finalStageOrSignRejectClosesRequestAndClearsOtherTodo(){
    var start=day().plusDays(4).atTime(8,0);
    long id=service.submit(form(start,start.withHour(18),stationManager,null),null);
    approve(id,1,stationManager);
    login(director);
    assertThat(service.list("pending",tag,null,null,null,null,null,null,null,1,20).total()).isEqualTo(1);
    service.review(id,1,new LeaveService.ReviewForm("REJECT","不同意"));
    assertThat(db.queryForObject("select status from leave_request where id=?",String.class,id)).isEqualTo("REJECTED");
    login(areaManager);
    assertThat(service.list("pending",tag,null,null,null,null,null,null,null,1,20).total()).isZero();
  }

  @Test void legacyInFlightSingleApproverFlowStillWorks(){
    var start=day().plusDays(5).atTime(8,0);
    long id=service.submit(form(start,start.withHour(18),stationManager,null),null);
    db.update("update leave_request_version set rule_version='HALFDAY_V1',approver_level='AREA_MANAGER',approver_user_id=? where request_id=? and version_no=1",areaManager,id);
    db.update("delete from leave_approval_stage where request_id=?",id);
    approve(id,1,areaManager);
    assertThat(db.queryForObject("select status from leave_request where id=?",String.class,id)).isEqualTo("APPROVED");
  }

  @Test void changeKeepsOldDeadlineUntilApprovalAndRejectDoesNotReplaceIt(){
    long id=submitPast();approve(id,1,stationManager);login(employeeUser);
    service.submit(form(day().minusDays(1).atTime(8,0),day().plusDays(2).atTime(12,0),stationManager,1),id);
    assertThat(count("select current_version from leave_request where id=?",id)).isEqualTo(1);
    assertThat(count("select count(*) from leave_reminder where request_id=? and status='OPEN'",id)).isEqualTo(2);
    approve(id,2,stationManager);
    login(director);service.review(id,2,new LeaveService.ReviewForm("REJECT","理由不充分"));
    assertThat(count("select current_version from leave_request where id=?",id)).isEqualTo(1);
    login(employeeUser);service.submit(form(day().minusDays(1).atTime(8,0),day().plusDays(2).atTime(12,0),stationManager,1),id);
    approve(id,3,stationManager);
    approve(id,3,director);
    assertThat(count("select current_version from leave_request where id=?",id)).isEqualTo(3);
    assertThat(count("select count(*) from leave_reminder where request_id=? and status='OPEN'",id)).isZero();
    login(employeeUser);assertThatThrownBy(()->service.returnFromLeave(id,new LeaveService.ReturnForm(day().minusDays(1).atTime(11,0),"测试回段地点","",1))).isInstanceOf(BusinessException.class).hasMessageContaining("版本");
  }

  @Test void returnClosesPendingChange(){
    long id=submitPast();approve(id,1,stationManager);login(employeeUser);
    service.submit(form(day().minusDays(1).atTime(8,0),day().plusDays(2).atTime(12,0),stationManager,1),id);
    service.returnFromLeave(id,new LeaveService.ReturnForm(day().minusDays(1).atTime(13,0),"测试回段地点","延迟返回",1));
    assertThat(db.queryForObject("select status from leave_request_version where request_id=? and version_no=2",String.class,id)).isEqualTo("WITHDRAWN");
    login(director);assertThatThrownBy(()->service.review(id,2,new LeaveService.ReviewForm("APPROVE",""))).isInstanceOf(BusinessException.class);
  }

  @Test void draftAndNoticeAreProtected(){
    service.saveDraft(Map.of("reason","未完成草稿"));assertThat(service.draft()).containsEntry("reason","未完成草稿");
    var original=form(day().plusDays(1).atTime(8,0),day().plusDays(1).atTime(12,0),stationManager,null);
    var invalid=new LeaveService.Form(original.scenario(),original.leaveType(),original.startAt(),original.endAt(),original.destination(),original.returnLocation(),original.reason(),null,stationManager,false,original.requestKey(),null);
    assertThatThrownBy(()->service.submit(invalid,null)).isInstanceOf(BusinessException.class).hasMessageContaining("须知");
    login(otherArea);assertThatThrownBy(()->service.draft()).isInstanceOf(BusinessException.class);
    login(employeeUser);service.deleteDraft();assertThat(service.draft()).isEmpty();
  }

  @Test void concurrentIdenticalSubmissionCreatesOneRequest() throws Exception {
    var f=form(day().plusDays(1).atTime(8,0),day().plusDays(1).atTime(12,0),stationManager,null);
    var executor=Executors.newFixedThreadPool(2);
    try{
      Callable<Long> command=()->{login(employeeUser);return service.submit(f,null);};
      var first=executor.submit(command);var second=executor.submit(command);
      assertThat(first.get(15,TimeUnit.SECONDS)).isEqualTo(second.get(15,TimeUnit.SECONDS));
      assertThat(count("select count(*) from leave_request where employee_id=?",employee)).isEqualTo(1);
    }finally{executor.shutdownNow();}
  }

  @Test void responsibilityMustBeTransferredBeforeAccountChange(){
    long id=submitPast();login(admin);
    assertThatThrownBy(()->accounts.enabled(stationManager,new UserController.EnableRequest(false))).isInstanceOf(BusinessException.class).hasMessageContaining("先转交");
    long replacement=user("-replacement","STATION_MANAGER");db.update("insert into station_manager_scope values(?,?)",replacement,station);
    service.transfer(id,1,new LeaveService.TransferForm(replacement,"人员职责调整"));
    accounts.enabled(stationManager,new UserController.EnableRequest(false));
    approve(id,1,replacement);
    assertThat(count("select count(*) from leave_reminder where request_id=? and recipient_user_id=? and status='OPEN'",id,replacement)).isEqualTo(1);
  }

  @Test void stationManagerCanBeDisabledAfterCompletingFirstStage(){
    var start=day().plusDays(2).atTime(8,0);
    long id=service.submit(form(start,start.withHour(18),stationManager,null),null);
    approve(id,1,stationManager);
    long superAdmin=user("-super","SUPER_ADMIN");login(superAdmin);
    accounts.enabled(stationManager,new UserController.EnableRequest(false));
    assertThat(count("select count(*) from sys_user where id=? and enabled=false",stationManager)).isEqualTo(1);
    login(areaManager);
    service.review(id,1,new LeaveService.ReviewForm("APPROVE","同意"));
    assertThat(db.queryForObject("select status from leave_request where id=?",String.class,id)).isEqualTo("APPROVED");
  }

  @Test void firstStageCannotAdvanceWhenNoFinalApproverRemains(){
    var start=day().plusDays(2).atTime(8,0);
    long id=service.submit(form(start,start.withHour(18),stationManager,null),null);
    db.update("delete from area_manager_scope where station_id=?",station);
    db.update("update sys_user set enabled=false where id in (select user_id from sys_user_role where role_code='TRAINING_ADMIN')");
    login(stationManager);
    assertThatThrownBy(()->service.review(id,1,new LeaveService.ReviewForm("APPROVE","同意")))
        .isInstanceOf(BusinessException.class).hasMessageContaining("末级审批人");
    assertThat(count("select count(*) from leave_approval_stage where request_id=? and stage_no=1 and status='PENDING'",id)).isEqualTo(1);
    assertThat(count("select count(*) from leave_approval_stage where request_id=? and stage_no=2 and status='WAITING'",id)).isEqualTo(1);
    assertThat(count("select count(*) from leave_request_version where request_id=? and approver_level='STATION_MANAGER' and status='PENDING'",id)).isEqualTo(1);
  }

  @Test void outsidersCannotReadAndRejectedHistoryRemainsVisible(){
    long id=submitPast();login(otherArea);
    assertThatThrownBy(()->service.detail(id)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    assertThat(service.list("all",null,null,null,null,null,null,null,null,1,20).total()).isZero();
    login(stationManager);service.review(id,1,new LeaveService.ReviewForm("REJECT","请完善原因"));
    assertThat(service.list("reviewed",tag,null,null,null,null,null,null,null,1,20).total()).isEqualTo(1);
  }

  @Test void auditFailureRollsBackSubmission(){
    doThrow(new IllegalStateException("audit unavailable")).when(audit).log(eq("LEAVE_SUBMIT"),anyString(),any(),any(),any());
    try{
      assertThatThrownBy(this::submitPast).isInstanceOf(IllegalStateException.class);
      assertThat(count("select count(*) from leave_request where employee_id=?",employee)).isZero();
      assertThat(count("select count(*) from leave_submission_key where user_id=?",employeeUser)).isZero();
    }finally{doCallRealMethod().when(audit).log(anyString(),anyString(),any(),any(),any());}
  }

  StationResponsibilityService.Change change(long replacement,Map<String,Long> transfers,String baseline){
    return new StationResponsibilityService.Change(List.of(new StationResponsibilityService.Assignment(station,"STATION_MANAGER",List.of(replacement))),transfers,"服务站站长交接",baseline);
  }

  @Test void maintenanceTransfersEffectiveAndPendingVersionsAtomically(){
    long id=submitPast();approve(id,1,stationManager);login(admin);
    long replacement=user("-replacement","STATION_MANAGER");
    var preview=responsibilities.preview(change(replacement,null,null));
    assertThat(preview.get("affectedVersions")).isEqualTo(1);
    String key="STATION_MANAGER:"+station+":"+stationManager;
    responsibilities.save(change(replacement,Map.of(key,replacement),(String)preview.get("baselineHash")));
    assertThat(count("select count(*) from station_manager_scope where user_id=? and station_id=?",stationManager,station)).isZero();
    assertThat(count("select count(*) from station_manager_scope where user_id=? and station_id=?",replacement,station)).isEqualTo(1);
    assertThat(db.queryForObject("select approver_user_id from leave_request_version where request_id=?",Long.class,id)).isEqualTo(replacement);
    assertThat(count("select count(*) from leave_reminder where request_id=? and recipient_user_id=? and status='OPEN'",id,replacement)).isEqualTo(1);
    assertThat(count("select count(*) from leave_action where request_id=? and actor_user_id=? and action='APPROVED'",id,stationManager)).isEqualTo(1);
    assertThat(count("select count(*) from area_manager_scope where user_id=? and station_id=?",areaManager,station)).isEqualTo(1);
  }

  @Test void maintenanceRejectsMissingSuccessorAndStalePreview(){
    long id=submitPast();login(admin);long replacement=user("-replacement","STATION_MANAGER");
    var preview=responsibilities.preview(change(replacement,null,null));
    String hash=(String)preview.get("baselineHash");
    assertThatThrownBy(()->responsibilities.save(change(replacement,Map.of(),hash))).isInstanceOf(BusinessException.class).hasMessageContaining("负责人");
    assertThat(count("select count(*) from station_manager_scope where user_id=? and station_id=?",stationManager,station)).isEqualTo(1);
    approve(id,1,stationManager);login(admin);
    assertThatThrownBy(()->responsibilities.save(change(replacement,Map.of("STATION_MANAGER:"+station+":"+stationManager,replacement),hash))).isInstanceOf(BusinessException.class).hasMessageContaining("重新预览");
    assertThat(count("select count(*) from station_manager_scope where user_id=?",replacement)).isZero();
  }

  @Test void maintenanceFailureRollsBackScopeAndTransfersAndDeniesOperators(){
    long id=submitPast();login(areaManager);
    assertThatThrownBy(()->responsibilities.context()).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    login(admin);long replacement=user("-replacement","STATION_MANAGER");
    var preview=responsibilities.preview(change(replacement,null,null));
    doThrow(new IllegalStateException("audit unavailable")).when(audit).log(eq("UPDATE_STATION_RESPONSIBILITIES"),anyString(),any(),any(),any());
    try{
      assertThatThrownBy(()->responsibilities.save(change(replacement,Map.of("STATION_MANAGER:"+station+":"+stationManager,replacement),(String)preview.get("baselineHash")))).isInstanceOf(IllegalStateException.class);
      assertThat(count("select count(*) from station_manager_scope where user_id=?",replacement)).isZero();
      assertThat(db.queryForObject("select approver_user_id from leave_request_version where request_id=?",Long.class,id)).isEqualTo(stationManager);
      assertThat(count("select count(*) from leave_action where request_id=? and action='TRANSFER'",id)).isZero();
    }finally{doCallRealMethod().when(audit).log(anyString(),anyString(),any(),any(),any());}
  }

  @Test void bulkRoleChangeMovesScopeToCorrectTableAndExcludesNewScoringRoles(){
    long superAdmin=user("-super","SUPER_ADMIN");login(superAdmin);
    db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?, 'MENTOR',false,?)",stationManager,superAdmin);
    var selection=new UserController.BulkSelection("IDS",List.of(stationManager),Map.of(),List.of());
    accounts.bulkExecute(new UserController.BulkRequest(selection,Map.of("roleAction","REVOKE","role","STATION_MANAGER"),false,null,null,UUID.randomUUID().toString()));
    accounts.bulkExecute(new UserController.BulkRequest(selection,Map.of("roleAction","GRANT","role","AREA_MANAGER","stationIds",List.of(station)),false,null,null,UUID.randomUUID().toString()));
    assertThat(count("select count(*) from station_manager_scope where user_id=?",stationManager)).isZero();
    assertThat(count("select count(*) from area_manager_scope where user_id=? and station_id=?",stationManager,station)).isEqualTo(1);
    assertThat(scoring.reviewerOptions()).noneMatch(x->List.of("AREA_MANAGER","TRAINING_DIRECTOR").contains(x.get("role")));
  }

  @Test void concurrentScanAndReturnNeverReopenClosedLeave() throws Exception {
    long id=submitPast();approve(id,1,stationManager);
    db.update("delete from leave_reminder where request_id=?",id);
    var executor=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
    try{
      var scan=executor.submit(()->{start.await();service.scanOverdue();return true;});
      var returned=executor.submit(()->{start.await();login(employeeUser);service.returnFromLeave(id,new LeaveService.ReturnForm(day().minusDays(1).atTime(11,0),"测试回段地点","",1));return true;});
      start.countDown();assertThat(scan.get(30,TimeUnit.SECONDS)).isTrue();assertThat(returned.get(30,TimeUnit.SECONDS)).isTrue();
      service.scanOverdue();
      assertThat(count("select count(*) from leave_reminder where request_id=? and status='OPEN'",id)).isZero();
      assertThat(count("select count(*) from employee_location_report where leave_request_id=?",id)).isEqualTo(1);
    }finally{executor.shutdownNow();}
  }
}
