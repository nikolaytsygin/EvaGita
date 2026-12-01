package com.eva.evagita;

import com.eva.evagita.config.RabbitMQConfig;
import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.messaging.TaskEventConsumer;
import com.eva.evagita.messaging.TaskEventProducer;
import com.eva.evagita.model.*;
import com.eva.evagita.repository.*;
import com.eva.evagita.service.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;

import java.net.URI;
import java.net.http.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false", "spring.rabbitmq.publisher-confirm-type=correlated",
        "spring.rabbitmq.publisher-returns=true", "spring.rabbitmq.template.mandatory=true",
        "outbox.dispatch-interval-ms=86400000",
        "outbox.dispatch-enabled=true"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RabbitRetryReliabilityIntegrationTest {
    // Dedicated containers prevent other cached Spring contexts consuming these events.
    private static final String EMAIL_KEY = java.util.Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17");
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:4.3.6-management");
    static {
        POSTGRES.start();
        RABBIT.start();
        try {
            Path file = Path.of(System.getProperty("basedir"), "..", "deploy", "rabbitmq",
                    "release-notification-dlx-policy.json");
            var policies = new ObjectMapper().readTree(Files.readString(file)).get("policies");
            assertThat(policies.size()).isEqualTo(1);
            var policy = policies.get(0);
            var result = RABBIT.execInContainer("rabbitmqctl", "set_policy", "--vhost", policy.get("vhost").asText(),
                    "--priority", policy.get("priority").asText(), "--apply-to", policy.get("apply-to").asText(),
                    policy.get("name").asText(), policy.get("pattern").asText(), policy.get("definition").toString());
            if (result.getExitCode() != 0) throw new IllegalStateException("Fixture policy failed");
        } catch (Exception e) {
            throw new IllegalStateException("Fixture broker setup failed", e);
        }
    }
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("app.email-outbox.key", () -> EMAIL_KEY);
        r.add("app.email-outbox.key-sha256", () -> SyntheticEmailKeys.fingerprint(EMAIL_KEY));
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.rabbitmq.host", RABBIT::getHost);
        r.add("spring.rabbitmq.port", RABBIT::getAmqpPort);
        r.add("spring.rabbitmq.username", RABBIT::getAdminUsername);
        r.add("spring.rabbitmq.password", RABBIT::getAdminPassword);
    }
    @Autowired RabbitTemplate template;
    @Autowired TaskEventProducer producer;
    @Autowired NotificationRepository notifications;
    @Autowired UserRepository users;
    @Autowired OutboxEventRepository outbox;
    @Autowired OutboxService outboxService;
    @Autowired OutboxDispatcher dispatcher;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean TaskEventConsumer consumer;
    @MockitoSpyBean NotificationServiceImpl notificationService;

    final ObjectMapper json = new ObjectMapper();
    final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @BeforeEach
    void prepare() {
        reset(consumer, notificationService);
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS ux_notifications_event_id ON notifications(event_id) WHERE event_id IS NOT NULL");
        jdbc.execute("CREATE UNIQUE INDEX IF NOT EXISTS ux_notifications_overdue_cycle_key ON notifications(overdue_cycle_key) WHERE overdue_cycle_key IS NOT NULL");
        assertThat(api("GET", "/api/overview", null).get("rabbitmq_version")).isEqualTo("4.3.6");
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            Map<String, Object> metadata = queue(RabbitMQConfig.NOTIFICATION_QUEUE);
            assertThat(metadata).containsKeys("effective_policy_definition");
            Map<?, ?> effective = (Map<?, ?>) metadata.get("effective_policy_definition");
            assertThat(effective.get("dead-letter-exchange")).isEqualTo(RabbitMQConfig.DEAD_LETTER_EXCHANGE);
        });
    }
    TaskEvent event(String scenario) {
        String name = "batch10822-" + scenario + "-" + UUID.randomUUID();
        String fixtureHash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder()
                .encode(UUID.randomUUID().toString());
        User user = users.saveAndFlush(new User(name, name + "@example.invalid", fixtureHash));
        return new TaskEvent(NotificationType.TASK_CREATED, user.getId(), 10822L, name, UUID.randomUUID(), null);
    }
    void publish(TaskEvent event) throws Exception {
        CorrelationData confirm = new CorrelationData(event.eventId().toString());
        template.convertAndSend(RabbitMQConfig.TASK_EXCHANGE, RabbitMQConfig.TASK_ROUTING_KEY, event, message -> {
            var p = message.getMessageProperties();
            p.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            p.setMessageId(event.eventId().toString());
            p.setCorrelationId("batch10822-" + event.eventId());
            p.setHeader("x-batch-correlation-id", "batch10822-" + event.eventId());
            return message;
        }, confirm);
        assertThat(confirm.getFuture().get(5, TimeUnit.SECONDS).ack()).isTrue();
        assertThat(confirm.getReturned()).isNull();
    }
    void drained() {
        await().atMost(Duration.ofSeconds(20)).pollInterval(Duration.ofMillis(100)).untilAsserted(() -> {
            assertThat(count(RabbitMQConfig.NOTIFICATION_QUEUE, "messages_ready")).isZero();
            assertThat(count(RabbitMQConfig.NOTIFICATION_QUEUE, "messages_unacknowledged")).isZero();
        });
    }
    @Test @Order(1)
    void acknowledgementWaitsForDatabaseCommit() throws Exception {
        TaskEvent event = event("A");
        CountDownLatch inserted = new CountDownLatch(1);
        CountDownLatch allowCommit = new CountDownLatch(1);
        doAnswer(invocation -> {
            Object notification = invocation.callRealMethod();
            inserted.countDown();
            if (!allowCommit.await(25, TimeUnit.SECONDS)) throw new IllegalStateException("Commit barrier timed out");
            return notification;
        }).when(notificationService).createNotification(any(), any(), anyString(), eq(event.eventId()), any(), any());
        try {
            publish(event);
            assertThat(inserted.await(10, TimeUnit.SECONDS)).isTrue();
            await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                    assertThat(count(RabbitMQConfig.NOTIFICATION_QUEUE, "messages_unacknowledged")).isEqualTo(1));
            // INSERT happened in the listener transaction, but is not committed/visible.
            assertThat(notifications.findByEventId(event.eventId())).isEmpty();
        } finally {
            allowCommit.countDown();
        }
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(notifications.findByEventId(event.eventId())).isPresent());
        drained();
        assertThat(count(RabbitMQConfig.DEAD_LETTER_QUEUE, "messages_ready")).isZero();
        verify(consumer, times(1)).consume(argThat(e -> e.eventId().equals(event.eventId())));
    }
    @Test @Order(2)
    void transientFailureRecoversOnSecondAttemptWithoutDuplicateOrDlq() throws Exception {
        TaskEvent event = event("B");
        AtomicInteger attempts = new AtomicInteger();
        doAnswer(invocation -> {
            if (attempts.incrementAndGet() == 1) throw new TransientDataAccessResourceException("Controlled first-attempt failure");
            return invocation.callRealMethod();
        }).when(consumer).consume(argThat(e -> e != null && e.eventId().equals(event.eventId())));
        publish(event);
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(notifications.findByEventId(event.eventId())).isPresent());
        drained();
        assertThat(attempts.get()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE event_id=?", Long.class, event.eventId())).isEqualTo(1L);
        assertThat(count(RabbitMQConfig.DEAD_LETTER_QUEUE, "messages_ready")).isZero();
    }
    @Test @Order(3)
    void confirmedOutboxPublicationAndDuplicateDeliveryHaveOneBusinessEffect() throws Exception {
        TaskEvent event = event("F");
        outboxService.enqueue(event);
        assertThat(outbox.findById(event.eventId()).orElseThrow().getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        dispatcher.dispatch();
        assertThat(outbox.findById(event.eventId()).orElseThrow().getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(notifications.findByEventId(event.eventId())).isPresent());
        assertThat(producer.sendAndConfirm(event, 5000)).isTrue();
        verify(consumer, timeout(10000).times(2)).consume(argThat(e -> e.eventId().equals(event.eventId())));
        drained();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notifications WHERE event_id=?", Long.class, event.eventId())).isEqualTo(1L);
        assertThat(count(RabbitMQConfig.DEAD_LETTER_QUEUE, "messages_ready")).isZero();
    }
    @Test @Order(4)
    void threeAttemptsDeadLetterExactlyOnceAndKeepIdentityWithoutLoop() throws Exception {
        TaskEvent event = event("C-D");
        AtomicInteger attempts = new AtomicInteger();
        doAnswer(invocation -> {
            attempts.incrementAndGet();
            throw new IllegalStateException("Controlled terminal failure");
        }).when(consumer).consume(argThat(e -> e != null && e.eventId().equals(event.eventId())));
        publish(event);
        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(count(RabbitMQConfig.DEAD_LETTER_QUEUE, "messages_ready")).isEqualTo(1));
        drained();
        assertThat(attempts.get()).isEqualTo(3);
        assertThat(notifications.findByEventId(event.eventId())).isEmpty();
        List<?> messages = json.readValue(request("POST", "/api/queues/%2F/" + RabbitMQConfig.DEAD_LETTER_QUEUE + "/get",
                "{\"count\":1,\"ackmode\":\"ack_requeue_true\",\"encoding\":\"auto\",\"truncate\":10000}"), List.class);
        assertThat(messages).hasSize(1);
        Map<?, ?> message = (Map<?, ?>) messages.getFirst();
        assertThat(message.get("routing_key")).isEqualTo(RabbitMQConfig.DEAD_LETTER_ROUTING_KEY);
        assertThat(message.get("exchange")).isEqualTo(RabbitMQConfig.DEAD_LETTER_EXCHANGE);
        Map<?, ?> props = (Map<?, ?>) message.get("properties");
        assertThat(props.get("message_id")).isEqualTo(event.eventId().toString());
        assertThat(props.get("correlation_id")).isEqualTo("batch10822-" + event.eventId());
        assertThat(((Number) props.get("delivery_mode")).intValue()).isEqualTo(2);
        Map<?, ?> headers = (Map<?, ?>) props.get("headers");
        assertThat(headers.get("x-batch-correlation-id")).isEqualTo("batch10822-" + event.eventId());
        Map<?, ?> death = (Map<?, ?>) ((List<?>) headers.get("x-death")).getFirst();
        assertThat(death.get("reason")).isEqualTo("rejected");
        assertThat(death.get("queue")).isEqualTo(RabbitMQConfig.NOTIFICATION_QUEUE);
        assertThat(((Number) death.get("count")).longValue()).isEqualTo(1);
        assertThat(((List<?>) death.get("routing-keys")).contains("task")).isTrue();
        assertThat(message.get("payload").toString()).contains(event.eventId().toString());
        assertThat(headers.containsKey("x-retry-count")).isFalse();
        assertThat(queue(RabbitMQConfig.DEAD_LETTER_QUEUE).get("effective_policy_definition")).isEqualTo(Map.of());
        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(attempts.get()).isEqualTo(3);
            assertThat(count(RabbitMQConfig.DEAD_LETTER_QUEUE, "messages_ready")).isEqualTo(1);
            assertThat(count(RabbitMQConfig.NOTIFICATION_QUEUE, "messages_ready")).isZero();
        });
    }
    Map<String, Object> queue(String name) { return api("GET", "/api/queues/%2F/" + name, null); }
    long count(String name, String field) {
        Object value = queue(name).get(field);
        return value == null ? 0 : ((Number) value).longValue();
    }
    Map<String, Object> api(String method, String path, String body) {
        try { return json.readValue(request(method, path, body), new com.fasterxml.jackson.core.type.TypeReference<>() {}); }
        catch (Exception e) { throw new IllegalStateException("Fixture management response invalid", e); }
    }
    String request(String method, String path, String body) throws Exception {
        String credentials = Base64.getEncoder().encodeToString(
                (RABBIT.getAdminUsername() + ":" + RABBIT.getAdminPassword()).getBytes(StandardCharsets.UTF_8));
        var builder = HttpRequest.newBuilder(URI.create("http://" + RABBIT.getHost() + ":" + RABBIT.getHttpPort() + path))
                .timeout(Duration.ofSeconds(5)).header("Authorization", "Basic " + credentials);
        if (body == null) builder.GET();
        else builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        var response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return response.body();
    }
}
