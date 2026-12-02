package com.eva.evagita.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import java.sql.DriverManager;
import java.util.Arrays;
import static org.assertj.core.api.Assertions.assertThat;

class TaskResourceMigrationTest {
    @Test
    void upgradesV9WithoutChangingExistingTasksOrChecksumsAndIsIdempotent() throws Exception {
        try (var postgres = new PostgreSQLContainer<>("postgres:17")) {
            postgres.start();
            Flyway old = Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()).target("9").load();
            old.migrate();
            var checksums = Arrays.stream(old.info().applied()).map(info -> info.getChecksum()).toList();
            try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 var statement = connection.createStatement()) {
                statement.executeUpdate("INSERT INTO users (created_at,email,password,username) VALUES (now(),'migration@example.invalid','synthetic','migration')");
                statement.executeUpdate("INSERT INTO tasks (title,description,status,priority,user_id,created_at,updated_at) VALUES ('Existing task','Keep this text','TODO','MEDIUM',1,now(),now())");
            }
            // This regression checks the historical V9 → V10 upgrade, independently of newer migrations.
            Flyway current = Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()).target("10").load();
            current.migrate(); current.validate(); current.migrate();
            assertThat(current.info().applied()).hasSize(10);
            assertThat(Arrays.stream(current.info().applied()).limit(9).map(info -> info.getChecksum()).toList()).isEqualTo(checksums);
            try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 var statement = connection.createStatement();
                 var row = statement.executeQuery("SELECT title,description,video_conference_url,file_url FROM tasks WHERE id=1")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getString("title")).isEqualTo("Existing task");
                assertThat(row.getString("description")).isEqualTo("Keep this text");
                assertThat(row.getString("video_conference_url")).isNull();
                assertThat(row.getString("file_url")).isNull();
            }
        }
    }
}
