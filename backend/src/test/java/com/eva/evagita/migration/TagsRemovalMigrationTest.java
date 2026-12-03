package com.eva.evagita.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class TagsRemovalMigrationTest {
    @Test void upgradesExistingTaggedTasksAndPreservesEveryOtherTable() {
        try (var pg = new PostgreSQLContainer<>("postgres:17")) {
            pg.start();
            var ds = new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
            var jdbc = new JdbcTemplate(ds);
            Flyway.configure().dataSource(ds).target("13").load().migrate();
            jdbc.update("INSERT INTO users(id,username,email,password,created_at) VALUES(1001,'removal-test','removal@example.invalid','synthetic',now())");
            jdbc.update("INSERT INTO projects(id,name,user_id,created_at,updated_at) VALUES(1001,'Preserved project',1001,now(),now())");
            jdbc.update("INSERT INTO tasks(id,title,description,status,priority,user_id,project_id,created_at,updated_at) VALUES(1001,'Preserved task','Keep description','TODO','MEDIUM',1001,1001,now(),now())");
            jdbc.update("INSERT INTO tags(id,name,user_id) VALUES(1001,'Retired tag',1001)");
            jdbc.update("INSERT INTO task_tags(task_id,tag_id) VALUES(1001,1001)");
            Map<String,String> before = snapshot(jdbc);
            List<Map<String,Object>> history = jdbc.queryForList("SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank");
            var flyway = Flyway.configure().dataSource(ds).target("14").load();
            assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);
            assertThat(flyway.migrate().migrationsExecuted).isZero(); flyway.validate();
            assertThat(snapshot(jdbc)).isEqualTo(before);
            assertThat(jdbc.queryForObject("SELECT to_regclass('public.tags') IS NULL AND to_regclass('public.task_tags') IS NULL AND to_regclass('public.tags_id_seq') IS NULL",Boolean.class)).isTrue();
            assertThat(jdbc.queryForList("SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank").subList(0,13)).isEqualTo(history);
            assertThat(flyway.info().applied()).hasSize(14);
        }
    }
    @Test void unexpectedDependenciesAbortWithoutCascadeOrPartialRemoval() {
        try (var pg = new PostgreSQLContainer<>("postgres:17")) {
            pg.start(); var ds = new DriverManagerDataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
            var jdbc = new JdbcTemplate(ds); Flyway.configure().dataSource(ds).target("13").load().migrate();
            jdbc.execute("CREATE TABLE unexpected_dependency(id bigint REFERENCES tags(id))");
            assertThatThrownBy(() -> Flyway.configure().dataSource(ds).target("14").load().migrate()).isInstanceOf(org.flywaydb.core.api.FlywayException.class);
            assertThat(jdbc.queryForObject("SELECT to_regclass('public.tags') IS NOT NULL AND to_regclass('public.task_tags') IS NOT NULL AND to_regclass('public.unexpected_dependency') IS NOT NULL",Boolean.class)).isTrue();
        }
    }
    static Map<String,String> snapshot(JdbcTemplate jdbc) {
        Map<String,String> result = new TreeMap<>();
        for (String name : jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname='public' AND tablename NOT IN ('tags','task_tags','flyway_schema_history')",String.class)) {
            if(!name.matches("[a-z_]+")) throw new IllegalStateException("Unexpected test table");
            result.put(name,jdbc.queryForObject("SELECT md5(coalesce(jsonb_agg(to_jsonb(t) ORDER BY to_jsonb(t)::text)::text,'')) FROM public.\""+name+"\" t",String.class));
        }
        return result;
    }
}
