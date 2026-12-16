package com.talent.platform.employee;

import com.talent.platform.security.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

class EmployeePortraitControllerTest {
  @AfterEach void clear(){SecurityContextHolder.clearContext();}

  @Test void everyEndpointChecksPortraitPermissionAndEmployeeScope(){
    var service=mock(EmployeePortraitService.class);var permissions=mock(PermissionService.class);
    var controller=new EmployeePortraitController(service,permissions);
    controller.overview(9L);controller.courses(9L,"SESSIONS",1,20,null,null);controller.tasks(9L,null,1,20,null,null);
    controller.exams(9L,1,20,null,null);controller.evaluations(9L,"MONTH",1,20,null,null);controller.stations(9L);
    controller.locations(9L,1,20,null,null);controller.timeline(9L,null,1,20,null,null);
    verify(permissions,times(8)).require(Permissions.EMPLOYEE_PORTRAIT_VIEW);
    verify(permissions,times(8)).requireEmployee(9L);
  }

  /** 真实 PermissionService（只 mock JdbcTemplate）：EMPLOYEE 的 SELF 范围能读本人、读他人直接 403。 */
  @Test void employeeCanOnlyReadOwnPortrait(){
    var db=mock(JdbcTemplate.class,inv->{
      if(!"queryForObject".equals(inv.getMethod().getName()))return null;
      var args=(Object[])inv.getRawArguments()[2];
      return Long.valueOf(1L).equals(args[0])?1:0;
    });
    var permissions=new PermissionService(db);
    var service=mock(EmployeePortraitService.class);
    var controller=new EmployeePortraitController(service,permissions);
    var user=new CurrentUser(7L,"self","本人","EMPLOYEE",false,1,permissions.permissions("EMPLOYEE"),"SELF");
    SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user,null,List.of()));

    assertThat(controller.overview(1L)).isNotNull();
    verify(service).overview(1L);
    for(var call:List.<Runnable>of(()->controller.overview(2L),()->controller.courses(2L,"SESSIONS",1,20,null,null),
        ()->controller.tasks(2L,null,1,20,null,null),()->controller.exams(2L,1,20,null,null),
        ()->controller.evaluations(2L,"MONTH",1,20,null,null),()->controller.stations(2L),
        ()->controller.locations(2L,1,20,null,null),()->controller.timeline(2L,null,1,20,null,null)))
      assertThatThrownBy(call::run).isInstanceOf(AccessDeniedException.class);
    verify(service,times(1)).overview(anyLong());
  }
}
