package com.talent.platform.security;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Supplier;

/** 定时任务等无登录上下文的场景，以系统管理员身份执行内部生成逻辑。 */
@Component
public class SystemActor {
  private final JdbcTemplate db;
  private final PermissionService permissions;

  public SystemActor(JdbcTemplate db,PermissionService permissions){this.db=db;this.permissions=permissions;}

  public <T> T runAsSystem(Supplier<T> action){
    Long id=db.queryForObject("select u.id from sys_user u where u.enabled=true and exists(select 1 from sys_user_role r where r.user_id=u.id and r.role_code in ('SUPER_ADMIN','ADMIN')) order by case u.role when 'SUPER_ADMIN' then 0 else 1 end,u.id limit 1",Long.class);
    if(id==null)return null;
    var previous=SecurityContextHolder.getContext().getAuthentication();
    try{
      SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));
      return action.get();
    }finally{
      if(previous==null)SecurityContextHolder.clearContext();else SecurityContextHolder.getContext().setAuthentication(previous);
    }
  }
}
