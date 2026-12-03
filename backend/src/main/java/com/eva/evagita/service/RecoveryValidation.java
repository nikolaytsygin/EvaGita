package com.eva.evagita.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.MessageDigest;
import java.sql.Connection;
import java.util.*;

/** Explicit, local-test-target, read-only process. Never boots the scheduled application. */
public final class RecoveryValidation {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final Set<String> TABLES=Set.of("users","projects","tags","tasks","task_tags","notifications",
            "daily_notes","outbox_events","email_verification_tokens","password_recovery_tokens","email_outbox","task_invitations","flyway_schema_history");
    private RecoveryValidation(){}

    public static void main(String[] args) { System.exit(run(args)); }

    public static int run(String[] args) {
        String stage="ARGUMENTS";
        try {
            Map<String,String> options=new HashMap<>();
            for(int i=0;i<args.length;i+=2) {
                if(i+1>=args.length || !Set.of("--config-file","--database","--baseline","--record-baseline").contains(args[i])
                        || options.put(args[i],args[i+1])!=null) throw new IllegalArgumentException();
            }
            String database=options.get("--database");
            if(database==null || !database.matches("(test|restored|rehearsal)_[a-z0-9_]+")
                    || options.containsKey("--baseline")==options.containsKey("--record-baseline")) throw new IllegalArgumentException();
            Properties config=new Properties();
            try(var in=Files.newBufferedReader(privateFile(Path.of(options.get("--config-file"))))) {config.load(in);}
            String url=config.getProperty("jdbc.url","");
            URI uri=URI.create(url.startsWith("jdbc:")?url.substring(5):"");
            if(!"postgresql".equals(uri.getScheme()) || !Set.of("127.0.0.1","localhost","[::1]").contains(uri.getHost())
                    || uri.getPort()<=0 || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null
                    || !uri.getPath().equals("/"+database)) throw new IllegalArgumentException();
            var ds=new DriverManagerDataSource(url,config.getProperty("jdbc.user"),config.getProperty("jdbc.password"));
            Properties connection=new Properties();
            connection.setProperty("options","-c default_transaction_read_only=on -c timezone=UTC");
            ds.setConnectionProperties(connection);
            JdbcTemplate jdbc=new JdbcTemplate(ds);
            stage="DATABASE";
            require(database.equals(jdbc.queryForObject("SELECT current_database()",String.class)));
            require("on".equals(jdbc.queryForObject("SHOW default_transaction_read_only",String.class)));
            pass(stage);
            stage="SCHEMA_V13"; schemaChecks(jdbc); pass(stage);
            stage="FLYWAY_INFO_VALIDATE";
            Flyway flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();
            require(flyway.info().current()!=null && "13".equals(flyway.info().current().getVersion().toString()));
            require(flyway.info().applied().length==13);
            flyway.validate(); pass(stage); // No migrate/baseline/repair API is called.
            stage="HIBERNATE_VALIDATE";
            var emf=new LocalContainerEntityManagerFactoryBean();
            emf.setDataSource(ds);emf.setPackagesToScan("com.eva.evagita.model");
            emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            emf.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.show_sql",false,
                "hibernate.physical_naming_strategy","org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
            try {emf.afterPropertiesSet();} finally {if(emf.getObject()!=null)emf.destroy();}
            pass(stage);
            stage="ENCRYPTION_KEY";
            String key=Files.readString(privateFile(Path.of(config.getProperty("email.key.file")))).strip();
            new EmailOutbox(jdbc,key,config.getProperty("email.key.sha256","")).validateForWorker();pass(stage);
            stage="BASELINE";
            Map<String,Object> actual=snapshot(jdbc);
            if(options.containsKey("--baseline")){
                var expected=JSON.readValue(Files.readString(privateFile(Path.of(options.get("--baseline")))),
                        new TypeReference<Map<String,Object>>(){});
                // JSON numeric type normalization only; neither values nor metadata are discarded.
                require(JSON.readTree(JSON.writeValueAsString(actual)).equals(JSON.valueToTree(expected)));
                pass("BASELINE_DATA_METADATA_STATES_IDENTITIES");
            }else{
                Path output=Path.of(options.get("--record-baseline"));
                Path parent=output.toAbsolutePath().getParent();
                require(!Files.isSymbolicLink(output) && Files.getOwner(parent).equals(Files.getOwner(Path.of(System.getProperty("user.home"))))
                        && Files.getPosixFilePermissions(parent).stream().noneMatch(p->p.name().startsWith("GROUP_")||p.name().startsWith("OTHERS_")));
                Files.createFile(output,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                Files.writeString(output,JSON.writeValueAsString(actual),StandardOpenOption.TRUNCATE_EXISTING);
                pass("BASELINE_RECORDED_PROTECT_AND_VERIFY_PROVENANCE");
            }
            System.out.println("PASS V13 recovery validation; no migrations, claims, SMTP or data mutations");
            return 0;
        }catch(Exception failure){
            System.err.println("FAIL "+(failure instanceof CheckFailure f?f.stage:stage)+"; validation stopped; values redacted");
            return 1;
        }
    }

    static void require(boolean condition){if(!condition)throw new IllegalStateException("Recovery validation failed");}
    static void pass(String stage){System.out.println("PASS "+stage);}
    public static Path privateFile(Path path) throws Exception {
        require(!Files.isSymbolicLink(path)&&Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS));
        var attrs=Files.readAttributes(path,PosixFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        require(attrs.owner().equals(Files.getOwner(Path.of(System.getProperty("user.home")))));
        require(attrs.permissions().stream().noneMatch(p->p.name().startsWith("GROUP_")||p.name().startsWith("OTHERS_")));
        return path;
    }
    private static final class CheckFailure extends IllegalStateException {
        final String stage;
        CheckFailure(String stage){super("Recovery check failed");this.stage=stage;}
    }
    static void schemaChecks(JdbcTemplate jdbc) {
        String part="TABLES";
        try {
        require(new HashSet<>(jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname='public'",String.class)).equals(TABLES));
        pass(part);part="HISTORY";
        require(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IN ('1','2','3','4','5','6','7','8','9','10','11','12','13')",Integer.class)==13);
        require(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE NOT success",Integer.class)==0);
        pass(part);part="V9_CONSTRAINTS";
        Set<String> constraints=new HashSet<>(jdbc.queryForList(
                "SELECT conname FROM pg_constraint WHERE conrelid='public.email_outbox'::regclass",String.class));
        require(constraints.equals(Set.of("email_outbox_pkey","email_outbox_user_id_fkey","email_outbox_identity",
                "email_outbox_event_type_check","email_outbox_token_digest_check","email_outbox_status_check",
                "email_outbox_attempts_check","email_outbox_expiry","email_outbox_processing","email_outbox_payload")));
        require(jdbc.queryForObject("SELECT count(*) FROM pg_constraint WHERE conrelid='public.email_outbox'::regclass AND NOT convalidated",Integer.class)==0);
        pass(part);part="V9_INDEXES";
        require(new HashSet<>(jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname='public' AND tablename='email_outbox'",String.class))
                .equals(Set.of("email_outbox_pkey","email_outbox_identity","ix_email_outbox_ready","ix_email_outbox_lease","ix_email_outbox_expiry")));
        require(jdbc.queryForObject("SELECT count(*) FROM pg_indexes WHERE schemaname='public' AND tablename='email_outbox' AND indexdef LIKE '% WHERE %'",Integer.class)==3);
        pass(part);part="ROLES_OWNERS_GRANTS";
        for(String role:List.of("evagita_app","evagita_migrator")){
            require(jdbc.queryForObject("SELECT count(*) FROM pg_roles WHERE rolname=? AND NOT rolsuper AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls",Integer.class,role)==1);
        }
        require(jdbc.queryForObject("SELECT has_schema_privilege('evagita_app','public','USAGE')",Boolean.class));
        for(String table:TABLES){
            require("evagita_migrator".equals(jdbc.queryForObject("SELECT tableowner FROM pg_tables WHERE schemaname='public' AND tablename=?",String.class,table)));
            if(table.equals("flyway_schema_history")){
                require(!jdbc.queryForObject("SELECT has_table_privilege('evagita_app',?,'SELECT')",Boolean.class,"public."+table));
                continue;
            }
            for(String permission:List.of("SELECT","INSERT","UPDATE"))
                require(jdbc.queryForObject("SELECT has_table_privilege('evagita_app',?,?)",Boolean.class,"public."+table,permission));
            require(!jdbc.queryForObject("SELECT has_table_privilege('evagita_app',?,'TRUNCATE')",Boolean.class,"public."+table));
            require(jdbc.queryForObject("SELECT has_table_privilege('evagita_app',?,'DELETE')",Boolean.class,"public."+table)
                    != table.equals("email_outbox"));
        }
        pass(part);part="IDENTITY_SEQUENCES";
        for(String table:List.of("users","projects","tags","tasks","notifications","daily_notes")){
            String sequence=jdbc.queryForObject("SELECT pg_get_serial_sequence(?, 'id')",String.class,"public."+table);
            require(sequence!=null);
            require(jdbc.queryForObject("SELECT has_sequence_privilege('evagita_app',?,'USAGE')",Boolean.class,sequence));
            Long maximum=jdbc.queryForObject("SELECT COALESCE(max(id),0) FROM public."+table,Long.class);
            if(maximum>0)require(jdbc.queryForObject("SELECT last_value FROM "+sequence,Long.class)>=maximum);
        }
        pass(part);part="OUTBOX_INVARIANTS";
        require(jdbc.queryForObject("""
            SELECT count(*) FROM email_outbox WHERE
            attempts NOT BETWEEN 0 AND 10 OR expires_at<=created_at
            OR (status='PROCESSING' AND (lease_id IS NULL OR locked_until IS NULL))
            OR (status<>'PROCESSING' AND (lease_id IS NOT NULL OR locked_until IS NOT NULL))
            OR (status IN ('PENDING','PROCESSING') AND encrypted_payload IS NULL)
            """,Long.class)==0);
        pass(part);
        }catch(RuntimeException failure){throw new CheckFailure(part);}
    }

    /** A coherent read-only snapshot. Source baseline must be trusted and protected.
     * Canonical UTC JSON hashes include ciphertext, leases, retry and all other row fields.
     */
    public static Map<String,Object> snapshot(JdbcTemplate input) {
        return input.execute((org.springframework.jdbc.core.ConnectionCallback<Map<String,Object>>) connection->{
            boolean auto=connection.getAutoCommit(),read=connection.isReadOnly();int isolation=connection.getTransactionIsolation();
            if(!auto)throw new IllegalStateException("Standalone snapshot required");
            try{
                connection.setReadOnly(true);connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);connection.setAutoCommit(false);
                try(var s=connection.createStatement()){s.execute("SET LOCAL TIME ZONE 'UTC'");}
                JdbcTemplate j=new JdbcTemplate(new SingleConnectionDataSource(connection,true));
                Map<String,Object> data=new TreeMap<>();
                for(String table:new TreeSet<>(TABLES)){
                    String rows=j.queryForObject("SELECT COALESCE(jsonb_agg(to_jsonb(t) ORDER BY to_jsonb(t)::text),'[]'::jsonb)::text FROM public."+table+" t",String.class);
                    data.put(table,Map.of("count",j.queryForObject("SELECT count(*) FROM public."+table,Long.class),"sha256",hash(rows)));
                }
                var columns=j.queryForList("SELECT table_name,column_name,data_type,is_nullable,column_default,is_identity,identity_generation FROM information_schema.columns WHERE table_schema='public' ORDER BY table_name,ordinal_position");
                var constraints=j.queryForList("""
                    SELECT c.relname,k.conname,pg_get_constraintdef(k.oid) AS definition FROM pg_constraint k
                    JOIN pg_class c ON c.oid=k.conrelid JOIN pg_namespace n ON n.oid=c.relnamespace
                    WHERE n.nspname='public' ORDER BY c.relname,k.conname
                    """);
                for(var c:constraints)c.put("definition",((String)c.get("definition"))
                    .replaceAll("\\('([^']*)'::character varying\\)::text","'$1'::character varying")
                    .replaceAll("\\(ARRAY\\[(.*?)\\]\\)::text\\[\\]","ARRAY[$1]"));
                return Map.of("version",1,"tables",data,"columns",columns,"constraints",constraints,
                    "indexes",j.queryForList("SELECT tablename,indexname,indexdef FROM pg_indexes WHERE schemaname='public' ORDER BY tablename,indexname"),
                    "owners",j.queryForList("SELECT tablename,tableowner FROM pg_tables WHERE schemaname='public' ORDER BY tablename"),
                    "grants",j.queryForList("SELECT grantee,table_name,privilege_type FROM information_schema.role_table_grants WHERE table_schema='public' ORDER BY grantee,table_name,privilege_type"),
                    "sequences",j.queryForList("SELECT sequencename,sequenceowner,data_type::text,last_value FROM pg_sequences WHERE schemaname='public' ORDER BY sequencename"));
            }finally{
                connection.rollback();connection.setAutoCommit(auto);connection.setTransactionIsolation(isolation);connection.setReadOnly(read);
            }
        });
    }
    private static String hash(String text) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}
        catch(Exception unavailable){throw new IllegalStateException("Snapshot unavailable");}
    }
}
