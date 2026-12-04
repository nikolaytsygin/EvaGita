package com.eva.evagita.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.Transferable;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

class TagFreeRestoreCompatibilityTest {
    @ParameterizedTest @ValueSource(ints={13,14,15,16})
    void realBackupAndRestorePreservesLegacyOrTagFreeSchema(int version) throws Exception {
        String password=UUID.randomUUID().toString();
        try(var source=new PostgreSQLContainer<>("postgres:17").withDatabaseName("source").withPassword(password);
            var target=new PostgreSQLContainer<>("postgres:17").withDatabaseName("admin").withPassword(password)) {
            source.start(); target.start();
            var ds=new DriverManagerDataSource(source.getJdbcUrl(),source.getUsername(),password);
            Flyway.configure().dataSource(ds).target(Integer.toString(version)).load().migrate();
            var jdbc=new JdbcTemplate(ds);
            jdbc.update("INSERT INTO users(id,username,email,password,created_at) VALUES(1001,'restore-test','restore@example.invalid','synthetic',now())");
            jdbc.update("INSERT INTO tasks(id,title,status,priority,user_id,created_at,updated_at) VALUES(1001,'Preserve task','TODO','MEDIUM',1001,now(),now())");
            if(version>=15) jdbc.update("UPDATE tasks SET description='Rich restored text',description_document=? WHERE id=1001", "{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\",\"content\":[{\"type\":\"text\",\"text\":\"Rich restored text\",\"marks\":[{\"type\":\"bold\"}]}]}]}");
            if(version==16) jdbc.update("UPDATE tasks SET location_url='https://maps.example.test/place' WHERE id=1001");
            if(version==13) { jdbc.update("INSERT INTO tags(id,name,user_id) VALUES(1001,'Historical tag',1001)"); jdbc.update("INSERT INTO task_tags(task_id,tag_id) VALUES(1001,1001)"); }
            Path root=Path.of(System.getProperty("user.dir")).toAbsolutePath().getParent();
            for(var pg:new PostgreSQLContainer<?>[]{source,target}) {
                pg.copyFileToContainer(Transferable.of(("127.0.0.1:5432:*:"+pg.getUsername()+":"+password+"\n").getBytes(StandardCharsets.UTF_8),0600),"/tmp/restore-test.pgpass");
                for(String script:new String[]{"backup-postgres.sh","restore-postgres.sh"}) pg.copyFileToContainer(Transferable.of(Files.readAllBytes(root.resolve("deploy/backup/"+script)),0700),"/tmp/"+script);
            }
            run(source,"PGHOST=127.0.0.1 PGUSER=test PGDATABASE=source PGPASSFILE=/tmp/restore-test.pgpass bash /tmp/backup-postgres.sh --output-dir /tmp/source-backups --prefix compatibility");
            String files=run(source,"find /tmp/source-backups -maxdepth 1 -type f ! -name .backup.lock -printf '%f\\n'");
            run(target,"mkdir -m 0700 /tmp/target-backups");
            for(String file:files.lines().toList()) source.copyFileFromContainer("/tmp/source-backups/"+file,in->{ target.copyFileToContainer(Transferable.of(in.readAllBytes(),0600),"/tmp/target-backups/"+file); return null; });
            String dump=files.lines().filter(f->f.endsWith(".dump")).findFirst().orElseThrow();
            var admin=new JdbcTemplate(new DriverManagerDataSource(target.getJdbcUrl(),target.getUsername(),password));admin.execute("CREATE DATABASE restored");
            run(target,"PGHOST=127.0.0.1 PGUSER=test PGDATABASE=admin PGPASSFILE=/tmp/restore-test.pgpass bash /tmp/restore-postgres.sh --dump /tmp/target-backups/"+dump+" --target-db restored --require-flyway-history");
            String restoredUrl=target.getJdbcUrl().replace("/admin","/restored");
            var restored=new JdbcTemplate(new DriverManagerDataSource(restoredUrl,target.getUsername(),password));
            assertThat(TagsRemovalMigrationTest.snapshot(restored)).isEqualTo(TagsRemovalMigrationTest.snapshot(jdbc));
            assertThat(restored.queryForObject("SELECT to_regclass('public.tags') IS NULL",Boolean.class)).isEqualTo(version>=14);
            if(version==13) assertThat(restored.queryForObject("SELECT count(*) FROM task_tags",Integer.class)).isEqualTo(1);
            Flyway check=Flyway.configure().dataSource(restoredUrl,target.getUsername(),password).target(Integer.toString(version)).load(); check.validate(); assertThat(check.info().applied()).hasSize(version);
        }
    }
    static String run(PostgreSQLContainer<?> pg,String command) throws Exception {
        var result=pg.execInContainer("bash","-c",command);
        assertThat(result.getExitCode()).as("isolated compatibility command exit; sensitive output withheld").isZero();
        return result.getStdout();
    }
}
