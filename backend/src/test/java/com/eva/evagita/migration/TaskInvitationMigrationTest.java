package com.eva.evagita.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import java.sql.DriverManager;
import java.util.Arrays;
import static org.assertj.core.api.Assertions.assertThat;

class TaskInvitationMigrationTest {
    @Test
    void upgradesV10WithoutChangingTasksOrPriorChecksumsAndGrantsOnlyApplicationDml() throws Exception {
        try (var postgres = new PostgreSQLContainer<>("postgres:17")) {
            postgres.start();
            Flyway old = Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()).target("10").load();
            old.migrate();
            var checksums = Arrays.stream(old.info().applied()).map(info -> info.getChecksum()).toList();
            try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 var statement = connection.createStatement()) {
                statement.execute("CREATE ROLE evagita_app");
                statement.executeUpdate("INSERT INTO users (created_at,email,password,username) VALUES (now(),'sharing-migration@example.invalid','synthetic','sharing-migration')");
                statement.executeUpdate("INSERT INTO tasks (title,status,priority,user_id,created_at,updated_at,video_conference_url) VALUES ('Existing task','TODO','MEDIUM',1,now(),now(),'https://example.test/meeting')");
                String snapshot;
                try (var row=statement.executeQuery("SELECT to_jsonb(t)::text FROM tasks t WHERE id=1")) { row.next(); snapshot=row.getString(1); }
                Flyway current = Flyway.configure().dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()).target("11").load();
                current.migrate(); current.validate(); current.migrate();
                assertThat(current.info().applied()).hasSize(11);
                assertThat(Arrays.stream(current.info().applied()).limit(10).map(info -> info.getChecksum()).toList()).isEqualTo(checksums);
                try (var row=statement.executeQuery("SELECT to_jsonb(t)::text FROM tasks t WHERE id=1")) { row.next(); assertThat(row.getString(1)).isEqualTo(snapshot); }
                for (String privilege:java.util.List.of("SELECT","INSERT","UPDATE","DELETE")) {
                    try (var row=statement.executeQuery("SELECT has_table_privilege('evagita_app','task_invitations','"+privilege+"')")) { row.next(); assertThat(row.getBoolean(1)).isTrue(); }
                }
                try (var row=statement.executeQuery("SELECT has_table_privilege('evagita_app','task_invitations','TRUNCATE')")) { row.next(); assertThat(row.getBoolean(1)).isFalse(); }
                try (var row=statement.executeQuery("SELECT count(*) FROM task_invitations")) { row.next(); assertThat(row.getInt(1)).isZero(); }
            }
        }
    }
}
