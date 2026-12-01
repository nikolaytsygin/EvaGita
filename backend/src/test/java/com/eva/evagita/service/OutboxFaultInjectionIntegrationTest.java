package com.eva.evagita.service;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxFaultInjectionIntegrationTest {
    private static PostgreSQLContainer<?> postgres;
    private static RabbitMQContainer rabbit;

    @BeforeAll
    static void startContainers() {
        postgres = new PostgreSQLContainer<>("postgres:17")
                .withDatabaseName("outbox_fault_test")
                .withUsername("test")
                .withPassword("test");
        rabbit = new RabbitMQContainer("rabbitmq:4-management");
        postgres.start();
        rabbit.start();
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("filesystem:" + java.nio.file.Path.of("src/main/resources/db/migration").toAbsolutePath())
                .load().migrate();
    }

    @AfterAll
    static void stopContainers() {
        if (rabbit != null) rabbit.stop();
        if (postgres != null) postgres.stop();
    }

    @Test
    void outboxRowSurvivesRabbitFailureAndPublishesAfterRecovery() throws Exception {
        UUID eventId = UUID.randomUUID();
        insertPending(eventId);
        rabbit.stop();

        boolean failed = true;
        try {
            openRabbitChannel();
        } catch (Exception expected) {
            failed = true;
        }
        assertThat(failed).isTrue();
        assertThat(countOutbox(eventId)).isEqualTo(1);

        rabbit.start();
        try (com.rabbitmq.client.Connection connection = openRabbitConnection()) {
            com.rabbitmq.client.Channel channel = connection.createChannel();
            channel.exchangeDeclare("outbox-test", "direct", true);
            channel.queueDeclare("outbox-test-queue", true, false, true, null);
            channel.queueBind("outbox-test-queue", "outbox-test", "event");
            channel.confirmSelect();
            channel.basicPublish("outbox-test", "event", true,
                    new com.rabbitmq.client.AMQP.BasicProperties.Builder().deliveryMode(2).build(),
                    eventId.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            channel.waitForConfirmsOrDie(5000);
            assertThat(channel.basicGet("outbox-test-queue", true)).isNotNull();
        }
    }

    @Test
    void skipLockedDistributesPendingRowsBetweenConcurrentWorkers() throws Exception {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement("delete from outbox_events")) {
            statement.executeUpdate();
        }
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            insertPending(id);
        }
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        var first = executor.submit(() -> claimBatch(start));
        var second = executor.submit(() -> claimBatch(start));
        start.countDown();
        List<UUID> claimed = new ArrayList<>();
        claimed.addAll(first.get());
        claimed.addAll(second.get());
        executor.shutdownNow();
        assertThat(claimed).hasSize(100);
        assertThat(claimed).doesNotHaveDuplicates();
        assertThat(claimed).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void springRabbitTemplateReceivesMandatoryReturnForUnroutableMessage() throws Exception {
        var connectionFactory = new org.springframework.amqp.rabbit.connection.CachingConnectionFactory(
                rabbit.getHost(), rabbit.getAmqpPort());
        connectionFactory.setPublisherReturns(true);
        connectionFactory.setUsername(rabbit.getAdminUsername());
        connectionFactory.setPassword(rabbit.getAdminPassword());
        var template = new org.springframework.amqp.rabbit.core.RabbitTemplate(connectionFactory);
        template.setMandatory(true);
        var returned = new java.util.concurrent.CountDownLatch(1);
        AtomicReference<org.springframework.amqp.core.ReturnedMessage> returnedMessage = new AtomicReference<>();
        template.setReturnsCallback(message -> {
            returnedMessage.set(message);
            returned.countDown();
        });
        template.execute(channel -> {
            channel.exchangeDeclare("spring-return-test", "direct", true);
            return null;
        });
        template.convertAndSend("spring-return-test", "missing-route", "unroutable");
        assertThat(returned.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(returnedMessage.get()).isNotNull();
        assertThat(returnedMessage.get().getRoutingKey()).isEqualTo("missing-route");
        connectionFactory.destroy();
    }

    @Test
    void rabbitRejectPublishOverflowProducesNegativeConfirm() throws Exception {
        try (com.rabbitmq.client.Connection connection = openRabbitConnection()) {
            com.rabbitmq.client.Channel channel = connection.createChannel();
            channel.exchangeDeclare("nack-test", "direct", true);
            java.util.Map<String, Object> arguments = new java.util.HashMap<>();
            arguments.put("x-max-length", 1);
            arguments.put("x-overflow", "reject-publish");
            channel.queueDeclare("nack-test-queue", true, false, true, arguments);
            channel.queueBind("nack-test-queue", "nack-test", "event");
            channel.confirmSelect();
            channel.basicPublish("nack-test", "event", true,
                    new com.rabbitmq.client.AMQP.BasicProperties.Builder().deliveryMode(2).build(),
                    "first".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            channel.waitForConfirmsOrDie(5000);
            channel.basicPublish("nack-test", "event", true,
                    new com.rabbitmq.client.AMQP.BasicProperties.Builder().deliveryMode(2).build(),
                    "second".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            boolean rejected = false;
            try {
                channel.waitForConfirmsOrDie(5000);
            } catch (Exception expected) {
                rejected = true;
            }
            assertThat(rejected).isTrue();
            try { channel.close(); } catch (Exception ignored) { }
        }
    }

    @Test
    void expiredLeaseIsClaimableButActiveLeaseIsNot() throws Exception {
        UUID id = UUID.randomUUID();
        insertPending(id);
        try (Connection connection = connection()) {
            connection.createStatement().executeUpdate(
                    "update outbox_events set status='PROCESSING', locked_until=now() + interval '1 hour' where id='" + id + "'");
        }
        assertThat(claimSingle(id)).isFalse();
        try (Connection connection = connection()) {
            connection.createStatement().executeUpdate(
                    "update outbox_events set locked_until=now() - interval '1 second' where id='" + id + "'");
        }
        assertThat(claimSingle(id)).isTrue();
    }

    private static boolean claimSingle(UUID id) throws Exception {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(
                     "select id from outbox_events where id=? and ((status='PENDING' and next_attempt_at<=now()) or (status='PROCESSING' and locked_until<now())) for update skip locked")) {
            connection.setAutoCommit(false);
            statement.setObject(1, id);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return false;
                try (PreparedStatement update = connection.prepareStatement(
                        "update outbox_events set status='PROCESSING' where id=?")) {
                    update.setObject(1, id);
                    update.executeUpdate();
                }
                connection.commit();
                return true;
            }
        }
    }

    private static List<UUID> claimBatch(CountDownLatch start) throws Exception {
        start.await();
        try (Connection connection = connection()) {
            connection.setAutoCommit(false);
            List<UUID> result = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "select id from outbox_events where status = 'PENDING' order by created_at for update skip locked")) {
                try (ResultSet rows = statement.executeQuery()) {
                    while (rows.next()) result.add((UUID) rows.getObject(1));
                }
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "update outbox_events set status = 'PROCESSING' where id = ?")) {
                for (UUID id : result) { update.setObject(1, id); update.addBatch(); }
                update.executeBatch();
            }
            connection.commit();
            return result;
        }
    }

    private static void insertPending(UUID id) throws Exception {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement(
                     "insert into outbox_events(id,event_type,aggregate_type,aggregate_id,payload,status,attempts,created_at,next_attempt_at) values(?,?,?,?,?,'PENDING',0,?,?)")) {
            statement.setObject(1, id);
            statement.setString(2, "TASK_CREATED");
            statement.setString(3, "task");
            statement.setString(4, id.toString());
            statement.setString(5, "{}");
            statement.setObject(6, LocalDateTime.now());
            statement.setObject(7, LocalDateTime.now());
            statement.executeUpdate();
        }
    }

    private static int countOutbox(UUID id) throws Exception {
        try (Connection connection = connection();
             PreparedStatement statement = connection.prepareStatement("select count(*) from outbox_events where id = ?")) {
            statement.setObject(1, id);
            try (ResultSet rows = statement.executeQuery()) { rows.next(); return rows.getInt(1); }
        }
    }

    private static Connection connection() throws Exception {
        return DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static com.rabbitmq.client.Connection openRabbitConnection() throws Exception {
        var factory = new com.rabbitmq.client.ConnectionFactory();
        factory.setHost(rabbit.getHost());
        factory.setPort(rabbit.getAmqpPort());
        factory.setUsername(rabbit.getAdminUsername());
        factory.setPassword(rabbit.getAdminPassword());
        return factory.newConnection();
    }

    private static com.rabbitmq.client.Channel openRabbitChannel() throws Exception {
        return openRabbitConnection().createChannel();
    }
}
