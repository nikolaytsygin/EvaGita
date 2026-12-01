package com.eva.evagita;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Adds real registration dependencies to legacy Hibernate create-drop security fixtures.
 * Not a migration test: clean/upgrade Flyway coverage lives in EmailOutboxMigrationTest.
 */
public abstract class EmailRegistrationIntegrationFixture extends PostgresIntegrationTest {
    private static final String KEY=Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
    @Autowired protected JdbcTemplate emailFixtureJdbc;
    @DynamicPropertySource static void emailKey(DynamicPropertyRegistry p) {
        p.add("app.email-outbox.key",()->KEY);
        p.add("app.email-outbox.key-sha256", () -> SyntheticEmailKeys.fingerprint(KEY));
    }
    @BeforeEach void emailRegistrationSchema() throws Exception {
        // Dedicated Testcontainers DB only, before the subclass resets its own accounts.
        emailFixtureJdbc.execute("DROP TABLE IF EXISTS email_outbox");
        emailFixtureJdbc.execute("DROP TABLE IF EXISTS email_verification_tokens");
        String v7;
        try(var in=new ClassPathResource("db/migration/V7__email_ownership_verification.sql").getInputStream()){
            v7=new String(in.readAllBytes(),StandardCharsets.UTF_8);
        }
        emailFixtureJdbc.execute(v7.substring(v7.indexOf("CREATE TABLE")));
        try(var in=new ClassPathResource("db/migration/V9__email_outbox.sql").getInputStream()){
            emailFixtureJdbc.execute(new String(in.readAllBytes(),StandardCharsets.UTF_8));
        }
    }
}
