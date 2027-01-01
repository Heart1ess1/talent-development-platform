package com.talent.platform.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 迁移护栏：在一次性库上确认 Flyway 真的执行到了最新版本，且关键结构存在。
 * <p>URL 可用 {@code createDatabaseIfNotExist=true} 指向一个全新空库，从而验证「从零迁移到最新版本」。
 * <p>需要一次性 MySQL 库：设置 SCHEMA_TEST_DB_URL 后运行。
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named="SCHEMA_TEST_DB_URL",matches=".+")
class SchemaMigrationGuardIntegrationTest {
  @DynamicPropertySource static void database(DynamicPropertyRegistry p){
    p.add("spring.datasource.url",()->System.getenv("SCHEMA_TEST_DB_URL"));
    p.add("app.bootstrap.demo-users-enabled",()->false);
  }

  @Autowired JdbcTemplate db;

  private int success(String version){
    return db.queryForObject("select count(*) from flyway_schema_history where version=? and success=1",Integer.class,version);
  }

  @Test void migrationsReachTheLatestVersionWithoutFailures(){
    assertThat(db.queryForObject("select count(*) from flyway_schema_history where success=0",Integer.class)).isZero();
    // V1 存在说明这个库是 Flyway 从空库一路迁移上来的，不是手工建表。
    assertThat(success("1")).isEqualTo(1);
    // V83/V84/V85 是本批新增或本轮依赖的迁移，必须真实执行成功。
    assertThat(success("83")).isEqualTo(1);
    assertThat(success("84")).isEqualTo(1);
    assertThat(success("85")).isEqualTo(1);
    assertThat(db.queryForObject("select max(installed_rank) from flyway_schema_history",Integer.class)).isGreaterThanOrEqualTo(85);
  }

  @Test void newStructuresExist(){
    assertThat(db.queryForObject("select count(*) from information_schema.tables where table_schema=database() and table_name='performance_ratio_config'",Integer.class)).isEqualTo(1);
    assertThat(db.queryForObject("select count(*) from information_schema.statistics where table_schema=database() and table_name='performance_ratio_config' and index_name='uk_performance_ratio_config'",Integer.class)).isGreaterThan(0);
    assertThat(db.queryForObject("select count(*) from information_schema.columns where table_schema=database() and table_name='score_scheme' and column_name in ('name','business_unit_id')",Integer.class)).isEqualTo(2);
    assertThat(db.queryForObject("select count(*) from information_schema.tables where table_schema=database() and table_name in ('monthly_performance_group','monthly_performance_member','quarterly_performance_group','quarterly_performance_member')",Integer.class)).isEqualTo(4);
  }
}
