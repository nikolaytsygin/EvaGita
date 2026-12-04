package com.eva.evagita.migration;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class TaskLocationMigrationTest {
 @Test void upgradesV15WithoutRewritingAnyExistingValue() {
  try(var pg=new PostgreSQLContainer<>("postgres:17")) {
   pg.start();var ds=new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());var jdbc=new JdbcTemplate(ds);Flyway.configure().dataSource(ds).target("15").load().migrate();
   jdbc.update("INSERT INTO users(id,username,email,password,created_at) VALUES(1001,'description-test','description@example.invalid','synthetic',now())");
   jdbc.update("INSERT INTO tasks(id,title,description,status,priority,user_id,created_at,updated_at) VALUES(1001,'Old task',?,'TODO','MEDIUM',1001,now(),now())","<b>literal</b>\nKeep all spaces  ");
   jdbc.update("UPDATE tasks SET description_document=?,video_conference_url='https://meet.example.test/room',file_url='https://files.example.test/plan' WHERE id=1001", "{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\"}]}");
   var history=jdbc.queryForList("SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank");
   var before=jdbc.queryForObject("SELECT to_jsonb(t)::text FROM tasks t WHERE id=1001",String.class);
   var f=Flyway.configure().dataSource(ds).target("16").load();assertThat(f.migrate().migrationsExecuted).isEqualTo(1);assertThat(f.migrate().migrationsExecuted).isZero();f.validate();
   assertThat(jdbc.queryForObject("SELECT (to_jsonb(t)-'location_url')::text FROM tasks t WHERE id=1001",String.class)).isEqualTo(before);
   assertThat(jdbc.queryForObject("SELECT location_url IS NULL FROM tasks WHERE id=1001",Boolean.class)).isTrue();
   assertThat(jdbc.queryForList("SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank").subList(0,15)).isEqualTo(history);assertThat(f.info().applied()).hasSize(16);
  }
 }
}
