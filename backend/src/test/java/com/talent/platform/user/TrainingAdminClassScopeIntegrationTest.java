package com.talent.platform.user;

import com.talent.platform.common.BusinessException;
import com.talent.platform.security.PermissionService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 培训管理员带班班级绑定的接口校验：权限、角色、一人多班/一班多人。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK)
@EnabledIfEnvironmentVariable(named="ADJUSTMENT_TEST_DB_URL",matches=".+")
class TrainingAdminClassScopeIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("ADJUSTMENT_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }
  @Autowired JdbcTemplate db;
  @Autowired UserController users;
  @Autowired PermissionService permissions;
  long admin,superAdmin,mentor,headTeacherA,headTeacherB,classA,classB;
  String tag;

  void login(long id){RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(permissions.load(id),null,List.of()));}
  long last(){return db.queryForObject("select last_insert_id()",Long.class);}
  long user(String suffix,String role){
    db.update("insert into sys_user(username,display_name,password_hash,role,must_change_password) values(?,?,'unused',?,false)",tag+suffix,tag+suffix,role);
    long id=last();db.update("insert into sys_user_role(user_id,role_code,is_primary,assigned_by) values(?,?,true,?)",id,role,id);return id;
  }
  long classItem(String suffix){
    db.update("insert into dictionary_item(type_code,item_value,label,sort_order,enabled) values('CLASS',?,?,1,true)",tag+suffix,tag+suffix);
    return last();
  }

  @BeforeEach void fixture(){
    tag="cs-"+UUID.randomUUID().toString().substring(0,8);
    admin=user("admin","ADMIN");superAdmin=user("sa","SUPER_ADMIN");mentor=user("mentor","MENTOR");
    headTeacherA=user("ha","TRAINING_ADMIN");headTeacherB=user("hb","TRAINING_ADMIN");
    classA=classItem("-C1");classB=classItem("-C2");
    login(admin);
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();}

  @Test void bindingRequiresAccountManagementPermission(){
    login(mentor);
    assertThatThrownBy(()->users.saveClassScope(headTeacherA,new UserController.ClassScopeRequest(List.of(classA)))).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(()->users.classScope(headTeacherA)).isInstanceOf(AccessDeniedException.class);
  }

  @Test void onlyTrainingAdministratorsCanBeBoundToClasses(){
    login(admin);
    assertThatThrownBy(()->users.saveClassScope(mentor,new UserController.ClassScopeRequest(List.of(classA))))
      .isInstanceOf(BusinessException.class).hasMessageContaining("仅具备培训管理员角色");
    assertThatThrownBy(()->users.saveClassScope(headTeacherA,new UserController.ClassScopeRequest(List.of(Long.MAX_VALUE))))
      .isInstanceOf(BusinessException.class).hasMessageContaining("班级不存在");
  }

  @Test void oneTeacherCanLeadMultipleClassesAndOneClassCanHaveMultipleTeachers(){
    login(admin);
    users.saveClassScope(headTeacherA,new UserController.ClassScopeRequest(List.of(classA,classB)));
    users.saveClassScope(headTeacherB,new UserController.ClassScopeRequest(List.of(classA)));

    Map<String,Object> account=users.classScope(headTeacherA).data();
    assertThat(((List<?>)account.get("classIds")).stream().map(x->((Number)x).longValue()).toList()).containsExactly(classA,classB);

    List<Map<String,Object>> byClass=users.classScopeByClass(classA).data();
    assertThat(byClass.stream().map(x->((Number)x.get("userId")).longValue()).toList()).containsExactlyInAnyOrder(headTeacherA,headTeacherB);
    assertThat(users.classScopeByClass(classB).data().stream().map(x->((Number)x.get("userId")).longValue()).toList()).containsExactly(headTeacherA);

    users.saveClassScope(headTeacherA,new UserController.ClassScopeRequest(List.of()));
    assertThat((List<?>)users.classScope(headTeacherA).data().get("classIds")).isEmpty();
    assertThat(users.classScopeByClass(classA).data().stream().map(x->((Number)x.get("userId")).longValue()).toList()).containsExactly(headTeacherB);
  }

  @Test void removingTrainingAdministratorRoleClearsClassBindings(){
    login(superAdmin);
    users.saveClassScope(headTeacherA,new UserController.ClassScopeRequest(List.of(classA)));
    users.roleSet(headTeacherA,new UserController.RolesRequest(List.of("MENTOR"),"MENTOR",List.of(),List.of(),List.of()));
    assertThat(db.queryForObject("select count(*) from training_admin_class_scope where user_id=?",Integer.class,headTeacherA)).isZero();
  }
}
