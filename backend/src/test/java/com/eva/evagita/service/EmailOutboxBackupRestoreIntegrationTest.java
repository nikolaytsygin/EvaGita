package com.eva.evagita.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;
import org.testcontainers.images.builder.Transferable;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** Actual project shell scripts, independent PostgreSQL clusters and real SMTP.
 * All keys/tokens/SQL payload inspection stay in memory; assertions never print values.
 */
class EmailOutboxBackupRestoreIntegrationTest {
    @org.junit.jupiter.api.io.TempDir Path validationFiles;
    final SecureRandom random=new SecureRandom();
    String randomKey(){return Base64.getEncoder().encodeToString(random.generateSeed(32));}
    final String databasePassword=UUID.randomUUID().toString();
    final String k1=randomKey(),k2=randomKey();
    final Path root=Path.of(System.getProperty("basedir")).getParent();

    @Test void v9BackupRestoresAllStatesAndOriginalKeyIsRequiredForDelivery() throws Exception {
        try(var source=new PostgreSQLContainer<>("postgres:17").withDatabaseName("evagita").withPassword(databasePassword);
            var target=new PostgreSQLContainer<>("postgres:17").withDatabaseName("admin").withPassword(databasePassword);
            var smtp=new GenericContainer<>("axllent/mailpit:v1.27.8").withExposedPorts(1025,8025)) {
            source.start();target.start();smtp.start();
            JdbcTemplate original=jdbc(source,"evagita");
            original.execute("CREATE ROLE evagita_migrator");
            original.execute("CREATE ROLE evagita_app");
            original.execute("GRANT USAGE,CREATE ON SCHEMA public TO evagita_migrator");
            Flyway flyway=Flyway.configure().dataSource(url(source,"evagita"),source.getUsername(),databasePassword)
                    .initSql("SET ROLE evagita_migrator").load();
            flyway.migrate();flyway.validate();
            original.execute("GRANT USAGE ON SCHEMA public TO evagita_app");
            original.execute("GRANT SELECT,INSERT,UPDATE,DELETE ON ALL TABLES IN SCHEMA public TO evagita_app");
            original.execute("REVOKE ALL ON flyway_schema_history FROM evagita_app");
            original.execute("REVOKE DELETE ON email_outbox FROM evagita_app");
            original.execute("GRANT USAGE,SELECT ON ALL SEQUENCES IN SCHEMA public TO evagita_app");
            assertThat(flyway.info().current().getVersion().toString()).isEqualTo("13");
            assertThat(flyway.info().applied()).hasSize(13);
            System.out.println("BATCH25 B1 PASS: Flyway migrate/info/validate V1-V13");

            EmailOutbox encryption=new EmailOutbox(original,k1,com.eva.evagita.SyntheticEmailKeys.fingerprint(k1));
            Map<UUID,String> secrets=new HashMap<>();
            Map<UUID,String> routes=new HashMap<>();
            Set<String> expectedMessages=new HashSet<>();
            List<String> states=List.of("PENDING","PROCESSING","DELIVERED","PENDING","DEAD","EXPIRED");
            for(int i=0;i<states.size();i++){
                long owner=original.queryForObject("""
                        INSERT INTO users(username,email,password,created_at,email_verified)
                        VALUES(?,?,?,clock_timestamp(),?) RETURNING id
                        """,Long.class,"restore-"+i,"restore-"+i+"@example.invalid",
                        new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode(UUID.randomUUID().toString()),i==3);
                UUID id=UUID.randomUUID();
                String token=Base64.getUrlEncoder().withoutPadding().encodeToString(random.generateSeed(32));
                String address="restore-"+i+"@example.invalid";
                String digest=EmailVerificationRateLimiter.digest(token);
                String type=i==3?"RECOVERY":"VERIFICATION";
                if(i==3) original.update("""
                        INSERT INTO password_recovery_tokens(user_id,digest,target_email,token_version,expires_at)
                        VALUES(?,?,?,0,clock_timestamp()+interval '30 minutes')
                        """,owner,digest,address);
                else original.update("""
                        INSERT INTO email_verification_tokens(user_id,digest,target_email,changes_email,expires_at)
                        VALUES(?,?,?,false,clock_timestamp()+interval '30 minutes')
                        """,owner,digest,address);
                routes.put(id,i==3?"reset-password":"verify-email");
                String status=states.get(i);
                boolean cleared=status.equals("DELIVERED")||status.equals("EXPIRED");
                original.update("""
                        INSERT INTO email_outbox(id,user_id,event_type,token_digest,encrypted_payload,status,attempts,
                          next_attempt_at,expires_at,created_at,updated_at,processed_at,lease_id,locked_until,last_error)
                        VALUES(?,?,?,?,?,?,?,
                          clock_timestamp()+interval '10 minutes',clock_timestamp()+interval '30 minutes',
                          clock_timestamp(),clock_timestamp(),?,?,?,?)
                        """,id,owner,type,digest,cleared?null:encryption.encrypt(id,address+"\n"+token),status,
                        status.equals("DEAD")?10:i,
                        cleared||status.equals("DEAD")?OffsetDateTime.now():null,
                        status.equals("PROCESSING")?UUID.randomUUID():null,
                        status.equals("PROCESSING")?OffsetDateTime.now().plusSeconds(60):null,
                        status.equals("DEAD")?"RETRY_EXHAUSTED":i==3?"TRANSIENT":null);
                secrets.put(id,address+"\n"+token);
                if(status.equals("PENDING")||status.equals("PROCESSING")) expectedMessages.add("<"+id+"@evagita.ru>");
            }
            System.out.println("BATCH25 B2 PASS: 6 rows, PENDING=2 PROCESSING=1 DELIVERED=1 DEAD=1 EXPIRED=1");
            // The current schema also preserves task access grants through backup/restore.
            long taskOwner=original.queryForObject("SELECT id FROM users WHERE username='restore-0'",Long.class);
            long participant=original.queryForObject("SELECT id FROM users WHERE username='restore-3'",Long.class);
            long sharedTask=original.queryForObject("""
                    INSERT INTO tasks(title,status,priority,user_id,created_at,updated_at)
                    VALUES('Synthetic shared restore task','TODO','MEDIUM',?,now(),now()) RETURNING id
                    """,Long.class,taskOwner);
            original.update("""
                    INSERT INTO task_invitations(id,task_id,email,invited_user_id,state,created_at,expires_at)
                    VALUES(?,?, 'restore-3@example.invalid',?,'ACCEPTED',now(),now()+interval '7 days')
                    """,UUID.randomUUID(),sharedTask,participant);
            String rowsBefore=rowsHash(original);
            var schemaBefore=schemaComponents(original);
            prepareScripts(source);prepareScripts(target);
            run(source,"PGHOST=127.0.0.1 PGUSER=test PGDATABASE=evagita PGPASSFILE=/tmp/batch25.pgpass bash /tmp/backup-postgres.sh --output-dir /tmp/batch25-backups --prefix batch25");
            String listing=run(source,"find /tmp/batch25-backups -type f ! -name .backup.lock -printf '%f\\n'");
            List<String> files=listing.lines().toList();
            assertThat(files).hasSize(7);
            String dump=files.stream().filter(n->n.endsWith(".dump")).findFirst().orElseThrow();
            run(source,"cd /tmp/batch25-backups && sha256sum -c *.sha256");
            run(source,"test -s /tmp/batch25-backups/"+dump+" && pg_restore --list /tmp/batch25-backups/"+dump+" >/dev/null");
            // Decompressed archive is inspected in memory only. Never assert on raw SQL/key values.
            String sql=run(source,"pg_restore --file=- /tmp/batch25-backups/"+dump);
            String archiveList=run(source,"pg_restore --list /tmp/batch25-backups/"+dump);
            assertThat(archiveList.contains("TABLE DATA public email_outbox")).isTrue();
            assertThat(sql.contains(k1)||sql.contains(k2)).isFalse();
            for(String material:secrets.values()){
                String token=material.substring(material.indexOf('\n')+1);
                assertThat(sql.contains(token)).isFalse();
            }
            String archiveSha=run(source,"sha256sum /tmp/batch25-backups/"+dump).split(" ")[0];
            String archiveBytes=run(source,"stat -c %s /tmp/batch25-backups/"+dump).trim();
            assertThat(run(source,"stat -c %a /tmp/batch25-backups").trim()).isEqualTo("700");
            for(String name:files) assertThat(run(source,"stat -c %a /tmp/batch25-backups/"+name).trim()).isEqualTo("600");
            String globalsName=files.stream().filter(n->n.endsWith(".globals.sql")).findFirst().orElseThrow();
            String globals=run(source,"cat /tmp/batch25-backups/"+globalsName);
            assertThat(globals.contains(k1)||globals.contains(k2)||globals.contains(databasePassword)).isFalse();
            System.out.println("BATCH25 B3 PASS: backup exit0, 7 artifacts, checksums/archive verified, bytes="+archiveBytes+" sha256="+archiveSha+"; no encryption keys/raw tokens in SQL");
            run(target,"mkdir -m 0700 /tmp/batch25-backups");
            for(String name:files){
                source.copyFileFromContainer("/tmp/batch25-backups/"+name, in->{
                    byte[] bytes=in.readAllBytes();
                    target.copyFileToContainer(Transferable.of(bytes,0600),"/tmp/batch25-backups/"+name);
                    return null;
                });
            }
            for(String database:List.of("restored_k1","restored_missing","restored_k2")){
                jdbc(target,"admin").execute("CREATE DATABASE "+database);
                assertThat(jdbc(target,database).queryForObject(
                        "SELECT count(*) FROM pg_tables WHERE schemaname='public'",Integer.class)).isZero();
                run(target,"PGHOST=127.0.0.1 PGUSER=test PGDATABASE=admin PGPASSFILE=/tmp/batch25.pgpass bash /tmp/restore-postgres.sh --dump /tmp/batch25-backups/"+dump+
                        " --target-db "+database+" --require-flyway-history");
                JdbcTemplate restored=jdbc(target,database);
                assertThat(rowsHash(restored)).isEqualTo(rowsBefore);
                for(var component:schemaBefore.entrySet())
                    assertThat(schemaComponents(restored).get(component.getKey())).as("schema "+component.getKey()).isEqualTo(component.getValue());
                Flyway check=Flyway.configure().dataSource(url(target,database),target.getUsername(),databasePassword).load();
                check.validate();assertThat(check.info().applied()).hasSize(13);
                assertThat(check.info().current().getVersion().toString()).isEqualTo("13");
            }
            System.out.println("BATCH25 B4 PASS: 3 empty target DB restores, full rows/history/metadata/owners/grants match, Flyway info/validate13");
            validationChecks(original,target,smtp);
            // Validate all actual backend JPA mappings against the restored DB, with no DDL.
            var entityFactory=new org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean();
            entityFactory.setDataSource(new DriverManagerDataSource(url(target,"restored_k1"),target.getUsername(),databasePassword));
            entityFactory.setPackagesToScan("com.eva.evagita.model");
            entityFactory.setJpaVendorAdapter(new org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter());
            entityFactory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.show_sql",false,
                    "hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            entityFactory.afterPropertiesSet();
            try(var entityManager=entityFactory.getObject().createEntityManager()){
                assertThat(entityManager.createQuery("select count(u) from User u",Long.class).getSingleResult()).isEqualTo(6L);
            } finally {entityFactory.destroy();}
            System.out.println("BATCH25 B4 application PASS: Hibernate validate all backend entities, restored User count6");
            // Missing key: enabled worker fails before claim and leaves every row unchanged.
            JdbcTemplate missing=jdbc(target,"restored_missing");
            assertThatThrownBy(()->worker(target,"restored_missing","",smtp))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Email outbox key unavailable");
            assertThat(rowsHash(missing)).isEqualTo(rowsBefore);
            assertThat(received(smtp)).isZero();

            System.out.println("BATCH25 B5 missing-key PASS: startup rejected before claim, rows unchanged, SMTP0");
            // Wrong well-formed key: authentication fails safely, no corrupted SMTP submission.
            JdbcTemplate wrong=jdbc(target,"restored_k2");
            UUID candidate=wrong.queryForObject("SELECT id FROM email_outbox WHERE status='PENDING' AND attempts=0",UUID.class);
            String encrypted=wrong.queryForObject("SELECT encrypted_payload FROM email_outbox WHERE id=?",String.class,candidate);
            assertThatThrownBy(()->new EmailOutbox(wrong,k2,com.eva.evagita.SyntheticEmailKeys.fingerprint(k2)).decrypt(candidate,encrypted))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Email decryption unavailable");
            assertThatThrownBy(()->worker(target,"restored_k2",k2,smtp))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Email key identity mismatch");
            assertThat(rowsHash(wrong)).isEqualTo(rowsBefore);
            assertThat(received(smtp)).isZero();
            System.out.println("BATCH26 B5 wrong-key PASS: startup rejected before claim, rows unchanged, SMTP0");

            // Right key: decrypted bytes equal the original and restored leased/retry work recovers.
            JdbcTemplate restored=jdbc(target,"restored_k1");
            UUID active=restored.queryForObject("SELECT id FROM email_outbox WHERE status='PENDING' AND attempts=0",UUID.class);
            for(String assignment:List.of("status='INVALID'","event_type='INVALID'","attempts=11",
                    "encrypted_payload=NULL","lease_id='"+UUID.randomUUID()+"'","user_id=9223372036854775807",
                    "expires_at=created_at-interval '1 second'")){
                boolean rejected=false;
                try {restored.update("UPDATE email_outbox SET "+assignment+" WHERE id=?",active);}
                catch(org.springframework.dao.DataIntegrityViolationException expected){rejected=true;}
                assertThat(rejected).as("restored constraint rejects invalid metadata").isTrue();
            }
            assertThat(rowsHash(restored)).isEqualTo(rowsBefore);
            EmailOutbox decrypt=new EmailOutbox(restored,k1,com.eva.evagita.SyntheticEmailKeys.fingerprint(k1));
            for(var row:restored.queryForList("SELECT id,encrypted_payload FROM email_outbox WHERE encrypted_payload IS NOT NULL")){
                UUID id=(UUID)row.get("id");
                String[] parts=decrypt.decrypt(id,(String)row.get("encrypted_payload"));
                assertThat((parts[0]+"\n"+parts[1]).equals(secrets.get(id))).isTrue();
            }
            restored.update("UPDATE email_outbox SET next_attempt_at=clock_timestamp() WHERE status='PENDING'");
            restored.update("UPDATE email_outbox SET locked_until=clock_timestamp()-interval '1 second' WHERE status='PROCESSING'");
            EmailOutboxWorker right=worker(target,"restored_k1",k1,smtp);
            for(int i=0;i<3;i++)assertThat(right.processOne()).isTrue();
            assertThat(right.processOne()).isFalse();
            assertThat(received(smtp)).isEqualTo(3);
            var client=HttpClient.newHttpClient();
            String api="http://"+smtp.getHost()+":"+smtp.getMappedPort(8025);
            var messages=new ObjectMapper().readTree(client.send(HttpRequest.newBuilder(URI.create(api+"/api/v1/messages")).GET().build(),HttpResponse.BodyHandlers.ofString()).body()).get("messages");
            for(var message:messages){
                String raw=client.send(HttpRequest.newBuilder(URI.create(api+"/api/v1/message/"+message.get("ID").asText()+"/raw")).GET().build(),HttpResponse.BodyHandlers.ofString()).body();
                var mime=new jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(new Properties()),
                        new java.io.ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)));
                String messageId=mime.getMessageID();
                assertThat(expectedMessages.remove(messageId)).isTrue();
                UUID eventId=UUID.fromString(messageId.substring(1,messageId.indexOf('@')));
                String body=mime.getContent().toString().trim();
                String material=secrets.get(eventId);
                assertThat(body.endsWith("https://evagita.ru/"+routes.get(eventId)+"#"+material.substring(material.indexOf('\n')+1))).isTrue();
                assertThat(raw.contains(k1)||raw.contains(k2)).isFalse();
            }
            assertThat(expectedMessages).isEmpty();
            assertThat(restored.queryForObject("SELECT count(*) FROM email_outbox WHERE status='DELIVERED'",Integer.class)).isEqualTo(4);
            assertThat(restored.queryForObject("SELECT count(*) FROM email_outbox",Integer.class)).isEqualTo(6);
            assertThat(restored.queryForObject("SELECT count(*) FROM email_outbox WHERE status='DEAD'",Integer.class)).isEqualTo(1);
            // Source database stayed byte-for-byte unchanged by all restore/application exercises.
            assertThat(rowsHash(original)).isEqualTo(rowsBefore);
            System.out.println("BATCH25 B5 same-key PASS: exact plaintext match in memory, SMTP3, stable Message-ID/link, source unchanged");
        }
    }

    void validationChecks(JdbcTemplate original,PostgreSQLContainer<?> target,GenericContainer<?> smtp) throws Exception {
        java.nio.file.Files.setPosixFilePermissions(validationFiles,java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        Path baseline=privateWrite("baseline.json",new ObjectMapper().writeValueAsString(RecoveryValidation.snapshot(original)));
        Path key=privateWrite("key",k1);
        Path cp=privateWrite("classpath",System.getProperty("surefire.test.class.path",System.getProperty("java.class.path")));
        String before=rowsHash(jdbc(target,"restored_k1"));
        for(String value:List.of(k1,k2,"malformed")){
            java.nio.file.Files.writeString(key,value);
            Path cfg=privateWrite("config-"+UUID.randomUUID(),config(target,"restored_k1",key));
            int code=validateProcess(cfg,cp,"restored_k1",baseline,"--baseline");
            assertThat(code==0).isEqualTo(value.equals(k1));
            assertThat(rowsHash(jdbc(target,"restored_k1"))).isEqualTo(before);
            assertThat(received(smtp)).isZero();
        }
        java.nio.file.Files.delete(key);
        Path cfg=privateWrite("missing-config",config(target,"restored_k1",key));
        assertThat(validateProcess(cfg,cp,"restored_k1",baseline,"--baseline")).isNotZero();
        assertThat(rowsHash(jdbc(target,"restored_k1"))).isEqualTo(before);
        privateWrite("key",k1);
        Path good=privateWrite("good-config",config(target,"restored_k1",key));
        assertThat(validateProcess(good,cp,"restored_k1",validationFiles.resolve("recorded.json"),"--record-baseline")).isZero();
        JdbcTemplate changed=jdbc(target,"restored_k1");
        changed.update("UPDATE email_outbox SET attempts=1 WHERE status='PENDING' AND attempts=0");
        assertThat(validateProcess(good,cp,"restored_k1",baseline,"--baseline")).isNotZero();
        changed.update("UPDATE email_outbox SET attempts=0 WHERE status='PENDING' AND attempts=1");
        assertThat(rowsHash(changed)).isEqualTo(before);
        // Additive drift on another disposable restored copy, never a live database.
        jdbc(target,"restored_k2").execute("ALTER TABLE projects ADD COLUMN validation_probe integer");
        Path drift=privateWrite("drift-config",config(target,"restored_k2",key));
        assertThat(validateProcess(drift,cp,"restored_k2",baseline,"--baseline")).isNotZero();
        System.out.println("BATCH26 CLI PASS: read-only V9/Flyway/Hibernate/ACL/sequence/baseline/key checks; wrong/missing/malformed key and row/schema drift rejected; SMTP0");
    }
    String config(PostgreSQLContainer<?> target,String db,Path key){
        return "jdbc.url="+url(target,db)+"\njdbc.user="+target.getUsername()+"\njdbc.password="+databasePassword+"\nemail.key.file="+key+"\nemail.key.sha256="+com.eva.evagita.SyntheticEmailKeys.fingerprint(k1)+"\n";
    }
    Path privateWrite(String name,String value) throws Exception{
        Path p=validationFiles.resolve(name);
        java.nio.file.Files.createFile(p,java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
        java.nio.file.Files.writeString(p,value);
        return p;
    }
    int validateProcess(Path config,Path cp,String database,Path baseline,String mode) throws Exception{
        Path output=privateWrite("output-"+UUID.randomUUID(),"");
        Process process=new ProcessBuilder("bash",root.resolve("deploy/recovery/validate-v9.sh").toString(),
                "--classpath-file",cp.toString(),"--config-file",config.toString(),"--database",database,mode,baseline.toString())
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        if(!process.waitFor(60,java.util.concurrent.TimeUnit.SECONDS)){
            process.destroyForcibly();throw new IllegalStateException("Validation timeout");
        }
        String messages=java.nio.file.Files.readString(output);
        assertThat(messages.contains(k1)||messages.contains(k2)||messages.contains(databasePassword)).isFalse();
        return process.exitValue();
    }

    String url(PostgreSQLContainer<?> c,String db){
        return "jdbc:postgresql://"+c.getHost()+":"+c.getMappedPort(5432)+"/"+db;
    }
    JdbcTemplate jdbc(PostgreSQLContainer<?> c,String db){return new JdbcTemplate(new DriverManagerDataSource(url(c,db),c.getUsername(),databasePassword));}
    void prepareScripts(PostgreSQLContainer<?> pg){
        for(String name:List.of("backup-postgres.sh","restore-postgres.sh"))
            pg.copyFileToContainer(MountableFile.forHostPath(root.resolve("deploy/backup/"+name)),"/tmp/"+name);
        pg.copyFileToContainer(Transferable.of(("127.0.0.1:5432:*:test:"+databasePassword+"\n").getBytes(StandardCharsets.UTF_8),0600),"/tmp/batch25.pgpass");
    }
    String run(PostgreSQLContainer<?> pg,String command) throws Exception {
        var result=pg.execInContainer("bash","-lc",command);
        // Exit-only assertion prevents pg_restore/psql diagnostics from exposing SQL or globals.
        assertThat(result.getExitCode()).as("isolated backup/restore command exit").isZero();
        return result.getStdout();
    }
    String rowsHash(JdbcTemplate j) throws Exception {
        return hash(j.queryForObject("""
                SELECT jsonb_build_object(
                  'outbox',(SELECT jsonb_agg(to_jsonb(e) ORDER BY id) FROM email_outbox e),
                  'tasks',(SELECT jsonb_agg(to_jsonb(t) ORDER BY id) FROM tasks t),
                  'task_invitations',(SELECT jsonb_agg(to_jsonb(i) ORDER BY id) FROM task_invitations i),
                  'tokens',(SELECT jsonb_agg(to_jsonb(t) ORDER BY user_id) FROM email_verification_tokens t),
                  'recovery_tokens',(SELECT jsonb_agg(to_jsonb(r) ORDER BY user_id) FROM password_recovery_tokens r),
                  'users',(SELECT jsonb_agg(to_jsonb(u) ORDER BY id) FROM users u),
                  'history',(SELECT jsonb_agg(to_jsonb(h) ORDER BY installed_rank) FROM flyway_schema_history h))::text
                """,String.class));
    }
    Map<String,List<Map<String,Object>>> schemaComponents(JdbcTemplate j) {
        List<Map<String,Object>> columns=j.queryForList("""
                SELECT table_name,column_name,data_type,is_nullable,column_default,is_identity,identity_generation
                FROM information_schema.columns WHERE table_schema='public' ORDER BY table_name,ordinal_position
                """);
        List<Map<String,Object>> constraints=j.queryForList("""
                SELECT c.relname,k.conname,pg_get_constraintdef(k.oid) AS definition FROM pg_constraint k
                JOIN pg_class c ON c.oid=k.conrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                WHERE n.nspname='public' ORDER BY c.relname,k.conname
                """);
        // PostgreSQL dump/reparse can distribute a lossless varchar[] -> text[] cast
        // over the individual constant elements. Preserve values/operators/order.
        for(var constraint:constraints) {
            String definition=(String)constraint.get("definition");
            definition=definition.replaceAll("\\('([^']*)'::character varying\\)::text", "'$1'::character varying");
            definition=definition.replaceAll("\\(ARRAY\\[(.*?)\\]\\)::text\\[\\]", "ARRAY[$1]");
            constraint.put("definition",definition);
        }
        List<Map<String,Object>> indexes=j.queryForList("SELECT tablename,indexname,indexdef FROM pg_indexes WHERE schemaname='public' ORDER BY tablename,indexname");
        List<Map<String,Object>> grants=j.queryForList("SELECT grantee,table_name,privilege_type FROM information_schema.role_table_grants WHERE table_schema='public' ORDER BY grantee,table_name,privilege_type");
        List<Map<String,Object>> owners=j.queryForList("SELECT tablename,tableowner FROM pg_tables WHERE schemaname='public' ORDER BY tablename");
        List<Map<String,Object>> sequences=j.queryForList("SELECT sequencename,sequenceowner,data_type::text,last_value FROM pg_sequences WHERE schemaname='public' ORDER BY sequencename");
        return Map.of("columns",columns,"constraints",constraints,"indexes",indexes,"grants",grants,"owners",owners,"sequences",sequences);
    }
    String hash(String value) throws Exception {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
    EmailOutboxWorker worker(PostgreSQLContainer<?> target,String database,String key,GenericContainer<?> smtp){
        var ds=new DriverManagerDataSource(url(target,database),target.getUsername(),databasePassword);
        JdbcTemplate j=new JdbcTemplate(ds);
        JavaMailSenderImpl sender=new JavaMailSenderImpl();sender.setHost(smtp.getHost());sender.setPort(smtp.getMappedPort(1025));
        sender.getJavaMailProperties().setProperty("mail.smtp.timeout","3000");
        var beans=new StaticListableBeanFactory();beans.addBean("sender",sender);
        var mail=new EmailVerificationMail(beans.getBeanProvider(JavaMailSender.class),"sender@example.invalid","EvaGita","https://evagita.ru");
        return new EmailOutboxWorker(j,new DataSourceTransactionManager(ds),new EmailOutbox(j,key,com.eva.evagita.SyntheticEmailKeys.fingerprint(k1)),mail,new SimpleMeterRegistry(),true);
    }
    int received(GenericContainer<?> smtp) throws Exception {
        var result=HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://"+smtp.getHost()+":"+smtp.getMappedPort(8025)+"/api/v1/messages")).GET().build(),HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).isEqualTo(200);
        return new ObjectMapper().readTree(result.body()).get("total").asInt();
    }
}
