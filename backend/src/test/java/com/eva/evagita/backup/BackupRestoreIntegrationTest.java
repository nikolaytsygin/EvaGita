package com.eva.evagita.backup;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class BackupRestoreIntegrationTest {

    private static final Path PROJECT_ROOT = Path.of("..").toAbsolutePath().normalize();

    @Test
    void backupAndRestoreRoundTripWorksInIsolatedPostgres() throws Exception {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17")
                .withDatabaseName("evagita")
                .withUsername("test")
                .withPassword("test")) {
            postgres.start();
            copyScripts(postgres);
            copyMigrations(postgres);
            Container.ExecResult seed = execute(postgres,
                    "psql -v ON_ERROR_STOP=1 -U test -d evagita -f /tmp/V1__initial_schema.sql && "
                            + "psql -v ON_ERROR_STOP=1 -U test -d evagita -f /tmp/V2__notification_idempotency.sql && "
                            + "psql -v ON_ERROR_STOP=1 -U test -d evagita -f /tmp/V3__task_optimistic_locking.sql && "
                            + "psql -v ON_ERROR_STOP=1 -U test -d evagita -c \"INSERT INTO users(created_at,email,password,username) VALUES (now(),'test@example.com','hash','test');\"");
            assertThat(seed.getExitCode())
                    .withFailMessage("seed stdout=%s stderr=%s", seed.getStdout(), seed.getStderr())
                    .isZero();

            Container.ExecResult backup = execute(postgres,
                    "export PGHOST=127.0.0.1 PGUSER=test PGDATABASE=evagita PGPASSWORD=test; "
                            + "/tmp/backup-postgres.sh --output-dir /tmp/backups --prefix evagita");
            assertThat(backup.getExitCode())
                    .withFailMessage("backup stdout=%s stderr=%s", backup.getStdout(), backup.getStderr())
                    .isZero();

            Container.ExecResult artifacts = execute(postgres,
                    "set -eu; cd /tmp/backups; marker=$(find /tmp/backups -name '*.complete' -type f | head -1); "
                            + "test -n \"$marker\"; base=${marker%.complete}; "
                            + "test -s \"$base.dump\"; test -s \"$base.globals.sql\"; "
                            + "test -s \"$base.schema.sql\"; sha256sum -c \"$base.dump.sha256\"; "
                            + "sha256sum -c \"$base.globals.sql.sha256\"; "
                            + "sha256sum -c \"$base.schema.sql.sha256\"; pg_restore --list \"$base.dump\"");
            assertThat(artifacts.getExitCode())
                    .withFailMessage("artifact stdout=%s stderr=%s", artifacts.getStdout(), artifacts.getStderr())
                    .isZero();

            Container.ExecResult createRestored = execute(postgres, "psql -v ON_ERROR_STOP=1 -U test -d postgres -c \"CREATE DATABASE restored;\"");
            assertThat(createRestored.getExitCode())
                    .withFailMessage("create restored stdout=%s stderr=%s", createRestored.getStdout(), createRestored.getStderr())
                    .isZero();
            Container.ExecResult restore = execute(postgres,
                    "export PGHOST=127.0.0.1 PGUSER=test PGDATABASE=evagita PGPASSWORD=test; "
                            + "dump=$(find /tmp/backups -name '*.dump' | head -1); "
                            + "/tmp/restore-postgres.sh --dump \"$dump\" --target-db restored");
            assertThat(restore.getExitCode())
                    .withFailMessage("restore stdout=%s stderr=%s", restore.getStdout(), restore.getStderr())
                    .isZero();

            Container.ExecResult counts = execute(postgres,
                    "psql -v ON_ERROR_STOP=1 -U test -d restored -Atqc "
                            + "\"SELECT count(*) FROM public.users\"");
            assertThat(counts.getStdout().trim()).isEqualTo("1");

            execute(postgres, "psql -v ON_ERROR_STOP=1 -U test -d postgres -c \"CREATE DATABASE nonempty;\"");
            execute(postgres, "psql -v ON_ERROR_STOP=1 -U test -d nonempty -c \"CREATE TABLE existing(id integer);\"");
            Container.ExecResult nonEmptyRestore = execute(postgres,
                    "export PGHOST=127.0.0.1 PGUSER=test PGDATABASE=evagita PGPASSWORD=test; "
                            + "dump=$(find /tmp/backups -name '*.dump' | head -1); "
                            + "/tmp/restore-postgres.sh --dump \"$dump\" --target-db nonempty");
            assertThat(nonEmptyRestore.getExitCode()).isNotZero();

            execute(postgres, "cp $(find /tmp/backups -name '*.dump' | head -1) /tmp/corrupt.dump");
            Container.ExecResult corruptRestore = execute(postgres,
                    "export PGHOST=127.0.0.1 PGUSER=test PGDATABASE=evagita PGPASSWORD=test; "
                            + "cp $(find /tmp/backups -name '*.dump.sha256' | head -1) /tmp/corrupt.dump.sha256; "
                            + "printf 'corrupt' >> /tmp/corrupt.dump; "
                            + "/tmp/restore-postgres.sh --dump /tmp/corrupt.dump --target-db restored");
            assertThat(corruptRestore.getExitCode()).isNotZero();
        }
    }

    private void copyScripts(PostgreSQLContainer<?> postgres) {
        postgres.copyFileToContainer(
                MountableFile.forHostPath(PROJECT_ROOT.resolve("deploy/backup/backup-postgres.sh")),
                "/tmp/backup-postgres.sh"
        );
        postgres.copyFileToContainer(
                MountableFile.forHostPath(PROJECT_ROOT.resolve("deploy/backup/restore-postgres.sh")),
                "/tmp/restore-postgres.sh"
        );
        try {
            postgres.execInContainer("chmod", "0755", "/tmp/backup-postgres.sh", "/tmp/restore-postgres.sh");
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to prepare backup scripts in isolated container", exception);
        }
    }

    private void copyMigrations(PostgreSQLContainer<?> postgres) {
        for (String migration : new String[]{
                "V1__initial_schema.sql",
                "V2__notification_idempotency.sql",
                "V3__task_optimistic_locking.sql"
        }) {
            postgres.copyFileToContainer(
                    MountableFile.forHostPath(PROJECT_ROOT.resolve("backend/src/main/resources/db/migration/" + migration)),
                    "/tmp/" + migration
            );
        }
    }

    private Container.ExecResult execute(PostgreSQLContainer<?> postgres, String command) throws Exception {
        return postgres.execInContainer("bash", "-lc", command);
    }
}
