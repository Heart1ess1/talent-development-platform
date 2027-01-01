package com.talent.platform.evaluation;

import com.talent.platform.common.BusinessException;
import com.talent.platform.master.QualitativeTagDictionary;
import com.talent.platform.security.AuditService;
import com.talent.platform.security.PermissionService;
import com.talent.platform.security.Permissions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 标签字典维护：权限只认 evaluation:manage，且只能改两个定性标签 type_code。 */
class QualitativeTagControllerTest {
  private JdbcTemplate db;
  private PermissionService permissions;
  private AuditService audit;
  private QualitativeTagController controller;

  @BeforeEach
  void setUp(){
    db=mock(JdbcTemplate.class);permissions=mock(PermissionService.class);audit=mock(AuditService.class);
    controller=new QualitativeTagController(db,permissions,audit);
  }

  @Test
  void listsBothDirectionsFromDictionaryItem(){
    when(db.queryForList(any(String.class),eq(QualitativeTagDictionary.POSITIVE_TYPE),eq(QualitativeTagDictionary.NEGATIVE_TYPE)))
      .thenReturn(List.of(
        Map.of("id",1L,"type_code",QualitativeTagDictionary.POSITIVE_TYPE,"label","主动担当","sort_order",10,"enabled",true),
        Map.of("id",2L,"type_code",QualitativeTagDictionary.NEGATIVE_TYPE,"label","安全待加强","sort_order",20,"enabled",false)));

    var items=controller.list(true).data();

    verify(permissions).require(Permissions.EVALUATION_MANAGE);
    verify(permissions,never()).require(Permissions.MASTER_MANAGE);
    assertThat(items).extracting(QualitativeTagController.TagItemView::kind).containsExactly("POSITIVE","NEGATIVE");
    assertThat(items).extracting(QualitativeTagController.TagItemView::label).containsExactly("主动担当","安全待加强");
  }

  @Test
  void createsTagWithLabelAsStableValueAndWritesAuditLog(){
    when(db.queryForObject(startsWith("select count(*)"),eq(Integer.class),eq(QualitativeTagDictionary.POSITIVE_TYPE),eq("主动担当"))).thenReturn(0);
    when(db.queryForObject("select last_insert_id()",Long.class)).thenReturn(8L);

    var response=controller.create(new QualitativeTagController.CreateTagRequest("POSITIVE"," 主动担当 ",10,true));

    assertThat(response.data()).isEqualTo(8L);
    verify(db).update(startsWith("insert into dictionary_item"),eq(QualitativeTagDictionary.POSITIVE_TYPE),eq("主动担当"),eq("主动担当"),eq(10),eq(true));
    verify(audit).log(eq("CREATE_QUALITATIVE_TAG"),eq("DICTIONARY_VALUE"),eq(8L),eq(null),any());
  }

  @Test
  void refusesDuplicateLabelInSameDirection(){
    when(db.queryForObject(startsWith("select count(*)"),eq(Integer.class),eq(QualitativeTagDictionary.NEGATIVE_TYPE),eq("安全待加强"))).thenReturn(1);

    assertThatThrownBy(()->controller.create(new QualitativeTagController.CreateTagRequest("NEGATIVE","安全待加强",0,true)))
      .isInstanceOf(BusinessException.class)
      .hasMessageContaining("已存在同名标签");
    verify(db,never()).update(startsWith("insert into dictionary_item"),any(),any(),any(),any(),any());
  }

  @Test
  void refusesUnknownDirectionAndNonTagRows(){
    assertThatThrownBy(()->controller.create(new QualitativeTagController.CreateTagRequest("NEUTRAL","越界方向",0,true)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("正向或反向");

    // 借标签接口改别的字典类型要拦掉，避免绕过 master:manage。
    when(db.queryForList(startsWith("select id,type_code,item_value"),eq(5L)))
      .thenReturn(List.of(Map.of("id",5L,"type_code","EDUCATION","item_value","本科","label","本科","sort_order",10,"enabled",true)));
    assertThatThrownBy(()->controller.update(5L,new QualitativeTagController.TagValueRequest("大学本科",10,true)))
      .isInstanceOf(BusinessException.class).hasMessageContaining("标签不存在");
  }

  @Test
  void updatesLabelSortAndStatusOfExistingTag(){
    when(db.queryForList(startsWith("select id,type_code,item_value"),eq(3L)))
      .thenReturn(List.of(Map.of("id",3L,"type_code",QualitativeTagDictionary.NEGATIVE_TYPE,"item_value","安全待加强","label","安全待加强","sort_order",10,"enabled",true)));

    controller.update(3L,new QualitativeTagController.TagValueRequest("安全规范待加强",20,false));

    verify(db).update(startsWith("update dictionary_item"),eq("安全规范待加强"),eq(20),eq(false),eq(3L));
    verify(audit).log(eq("UPDATE_QUALITATIVE_TAG"),eq("DICTIONARY_VALUE"),eq(3L),any(),any());
  }
}
