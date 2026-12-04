package com.eva.evagita.migration;

import org.junit.jupiter.api.Test;
import org.flywaydb.core.Flyway;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.images.builder.ImageFromDockerfile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MigrationRunnerIntegrationTest {

    @Test
    void upgradesV7WithoutChangingExistingUserCredentials() throws Exception {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17")) {
            postgres.start();
            var config = Flyway.configure()
                    .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            config.target("7").load().migrate();
            try (Connection connection = DriverManager.getConnection(
                    postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
                 var statement = connection.createStatement()) {
                statement.executeUpdate("""
                        INSERT INTO users (created_at, email, password, username, token_version)
                        VALUES (now(), 'legacy@example.invalid', 'synthetic', 'legacy', 7)
                        """);
                config.target("8").load().migrate();
                try (ResultSet row = statement.executeQuery("""
                        SELECT email, password, token_version, email_verified, pending_email
                        FROM users WHERE username = 'legacy'
                        """)) {
                    assertThat(row.next()).isTrue();
                    assertThat(row.getString("email")).isEqualTo("legacy@example.invalid");
                    assertThat(row.getString("password")).isEqualTo("synthetic");
                    assertThat(row.getLong("token_version")).isEqualTo(7);
                    assertThat(row.getBoolean("email_verified")).isFalse();
                    assertThat(row.getString("pending_email")).isNull();
                }
            }
            assertHistory(postgres, 8);
        }
    }

    private static final Path PROJECT_ROOT = Path.of("..").toAbsolutePath().normalize();

    @Test
    void migrationImageAppliesMigrationsIdempotentlyAndValidates() throws Exception {
        try (Network network = Network.newNetwork();
             PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17")
                     .withDatabaseName("migration_runner_test")
                     .withUsername("test")
                     .withPassword("test")
                     .withNetwork(network)
                     .withNetworkAliases("postgres");
             GenericContainer<?> firstRun = migrationContainer(network, postgres, migrationImage(), "Flyway migration phase completed")) {
            postgres.start();
            firstRun.start();

            assertThat(exitCode(firstRun)).isZero();
            assertHistory(postgres, 16);

            try (GenericContainer<?> secondRun = migrationContainer(network, postgres, migrationImage(), "Flyway migration phase completed")) {
                secondRun.start();
                assertThat(exitCode(secondRun)).isZero();
            }

            assertHistory(postgres, 16);
        }
    }

    @Test
    void invalidMigrationImageFailsWithoutReportingSuccess() throws Exception {
        try (Network network = Network.newNetwork();
             PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17")
                     .withDatabaseName("migration_runner_failure_test")
                     .withUsername("test")
                     .withPassword("test")
                     .withNetwork(network)
                     .withNetworkAliases("postgres");
             GenericContainer<?> runner = migrationContainer(network, postgres, invalidMigrationImage(), "Flyway migration failed")) {
            postgres.start();
            runner.start();

            assertThat(exitCode(runner)).isNotZero();
            assertThat(runner.getLogs()).contains("Flyway migration failed");
        }
    }

    private GenericContainer<?> migrationContainer(
            Network network,
            PostgreSQLContainer<?> postgres,
            ImageFromDockerfile image,
            String completionMessage
    ) {
        return new GenericContainer<>(image)
                .withNetwork(network)
                .withEnv("FLYWAY_URL", "jdbc:postgresql://postgres:5432/" + postgres.getDatabaseName())
                .withEnv("FLYWAY_USER", postgres.getUsername())
                .withEnv("FLYWAY_PASSWORD", postgres.getPassword())
                .waitingFor(Wait.forLogMessage(".*" + completionMessage + ".*", 1));
    }

    private ImageFromDockerfile migrationImage() {
        return new ImageFromDockerfile("evagita-migration-integration-" + System.nanoTime(), false)
                .withDockerfilePath("deploy/migration/Dockerfile")
                .withFileFromPath("deploy/migration/Dockerfile", PROJECT_ROOT.resolve("deploy/migration/Dockerfile"))
                .withFileFromPath("deploy/migration/run-migrations.sh", PROJECT_ROOT.resolve("deploy/migration/run-migrations.sh"))
                .withFileFromPath("backend/src/main/resources/db/migration/V1__initial_schema.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V1__initial_schema.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V2__notification_idempotency.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V2__notification_idempotency.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V3__task_optimistic_locking.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V3__task_optimistic_locking.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V4__daily_notes.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V4__daily_notes.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V5__transactional_outbox.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V5__transactional_outbox.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V6__tag_metadata_and_notification_target.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V6__tag_metadata_and_notification_target.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V7__email_ownership_verification.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V7__email_ownership_verification.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V8__password_recovery.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V8__password_recovery.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V9__email_outbox.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V9__email_outbox.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V10__task_resource_links.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V10__task_resource_links.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V11__task_invitations.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V11__task_invitations.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V12__task_invitation_email.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V12__task_invitation_email.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V13__task_revocation_email.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V13__task_revocation_email.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V14__remove_tags.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V14__remove_tags.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V15__task_description_document.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V15__task_description_document.sql"))
                .withFileFromPath("backend/src/main/resources/db/migration/V16__task_location_url.sql", PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/V16__task_location_url.sql"))
                .withBuildArg("GIT_SHA", "migration-test");
    }

    private ImageFromDockerfile invalidMigrationImage() throws Exception {
        Path temporaryDockerfile = Files.createTempFile("evagita-migration-invalid-", ".Dockerfile");
        Files.writeString(temporaryDockerfile, """
                FROM flyway/flyway:12.4.0
                COPY migrations /flyway/sql
                COPY run-migrations.sh /usr/local/bin/run-migrations.sh
                RUN chmod 0555 /usr/local/bin/run-migrations.sh
                ENTRYPOINT [\"/usr/local/bin/run-migrations.sh\"]
                """);

        ImageFromDockerfile image = new ImageFromDockerfile(
                "evagita-migration-invalid-" + System.nanoTime(),
                false
        )
                .withDockerfilePath("Dockerfile")
                .withFileFromPath("Dockerfile", temporaryDockerfile)
                .withFileFromPath("run-migrations.sh", PROJECT_ROOT.resolve("deploy/migration/run-migrations.sh"));

        List<String> migrationFiles = List.of(
                "V1__initial_schema.sql",
                "V2__notification_idempotency.sql",
                "V3__task_optimistic_locking.sql",
                "V4__daily_notes.sql"
                , "V5__transactional_outbox.sql"
        );
        for (String migration : migrationFiles) {
            image = image.withFileFromPath(
                    "migrations/" + migration,
                    PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/" + migration)
            );
        }
        return image.withFileFromString("migrations/V6__invalid.sql", "ALTER TABLE missing_table ADD COLUMN broken integer;\n");
    }

    private void assertHistory(PostgreSQLContainer<?> postgres, int expectedRows) throws Exception {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             ResultSet rows = connection.createStatement().executeQuery(
                     "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank")) {
            int count = 0;
            while (rows.next()) {
                count++;
                assertThat(rows.getBoolean("success")).isTrue();
            }
            assertThat(count).isEqualTo(expectedRows);
        }
    }

    private int exitCode(GenericContainer<?> container) {
        for (int attempt = 0; attempt < 50; attempt++) {
            var state = DockerClientFactory.instance()
                    .client()
                    .inspectContainerCmd(container.getContainerId())
                    .exec()
                    .getState();
            if (!Boolean.TRUE.equals(state.getRunning())) {
                return state.getExitCode();
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for migration runner", exception);
            }
        }
        throw new IllegalStateException("Migration runner did not exit within the test timeout");
    }
}
