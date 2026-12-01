package com.eva.evagita;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;

public abstract class PostgresIntegrationTest {

    private static final String EMAIL_KEY = java.util.Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));

    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("evagita_test")
                    .withUsername("test")
                    .withPassword("test");

    static RabbitMQContainer rabbitmq =
            new RabbitMQContainer("rabbitmq:4-management");

    static {
        postgres.start();
        rabbitmq.start();
        try {
            rabbitmq.execInContainer(
                    "rabbitmqctl",
                    "set_policy",
                    "--priority", "10",
                    "--apply-to", "queues",
                    "notification-dlx",
                    "^evagita\\.notification\\.queue$",
                    "{\"dead-letter-exchange\":\"evagita.notification.dlx\",\"dead-letter-routing-key\":\"notification.dead\"}"
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Failed to configure RabbitMQ DLX policy for integration tests",
                    exception
            );
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("app.email-outbox.key", () -> EMAIL_KEY);
        registry.add("app.email-outbox.key-sha256", () -> com.eva.evagita.SyntheticEmailKeys.fingerprint(EMAIL_KEY));
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);

        registry.add("spring.rabbitmq.host", rabbitmq::getHost);
        registry.add("spring.rabbitmq.port", rabbitmq::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbitmq::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbitmq::getAdminPassword);
        registry.add("outbox.dispatch-enabled", () -> "false");
    }
}
