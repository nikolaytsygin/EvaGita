package com.eva.evagita.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import java.sql.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class EmailOutboxMigrationTest {
 @Test void migratesV8ToV9WithRestrictedApplicationGrantsAndStableHistory() throws Exception {
  try(var pg=new PostgreSQLContainer<>("postgres:17")) {
   pg.start();
   String password=UUID.randomUUID().toString();
   try(var c=DriverManager.getConnection(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());var s=c.createStatement()) {
    s.execute("CREATE ROLE evagita_migrator LOGIN PASSWORD '"+password+"'");
    s.execute("CREATE ROLE evagita_app");
    s.execute("CREATE DATABASE email_upgrade OWNER evagita_migrator");
   }
   String url=pg.getJdbcUrl().replace("/test?","/email_upgrade?");
   Flyway old=Flyway.configure().dataSource(url,"evagita_migrator",password).locations("classpath:db/migration").target("8").load();
   old.migrate();old.validate();assertThat(old.info().applied()).hasSize(8);
   List<Integer> checksums=Arrays.stream(old.info().applied()).map(i->i.getChecksum()).toList();
   Flyway next=Flyway.configure().dataSource(url,"evagita_migrator",password).locations("classpath:db/migration").target("9").load();
   next.migrate();assertThat(next.info().current().getVersion().toString()).isEqualTo("9");next.validate();next.migrate();
   assertThat(Arrays.stream(next.info().applied()).limit(8).map(i->i.getChecksum()).toList()).isEqualTo(checksums);
   try(var c=DriverManager.getConnection(url,pg.getUsername(),pg.getPassword());var s=c.createStatement()) {
    try(var rs=s.executeQuery("SELECT tableowner FROM pg_tables WHERE tablename='email_outbox'")) {
     assertThat(rs.next()).isTrue();assertThat(rs.getString(1)).isEqualTo("evagita_migrator");
    }
    try(var rs=s.executeQuery("SELECT privilege_type FROM information_schema.role_table_grants WHERE grantee='evagita_app' AND table_name='email_outbox'")) {
     Set<String> privileges=new HashSet<>();while(rs.next())privileges.add(rs.getString(1));
     assertThat(privileges).containsExactlyInAnyOrder("SELECT","INSERT","UPDATE");
    }
    try(var rs=s.executeQuery("SELECT count(*) FROM pg_indexes WHERE tablename='email_outbox' AND indexdef LIKE '% WHERE %'")) {
     rs.next();assertThat(rs.getInt(1)).isEqualTo(3);
    }
   }
  }
 }
}
