package com.eva.evagita.service;

import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.messaging.TaskEventProducer;
import com.eva.evagita.model.OutboxEvent;
import com.eva.evagita.repository.OutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.time.LocalDateTime;
import java.util.List;

@Service
@ConditionalOnProperty(name = "outbox.dispatch-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxDispatcher {
    private final OutboxEventRepository repository;
    private final TaskEventProducer producer;
    private final ObjectMapper objectMapper;
    private final int batchSize;
    private final long leaseSeconds;
    private final long confirmTimeoutMillis;
    private final TransactionTemplate transactionTemplate;
    private final OutboxMetrics metrics;

    @Autowired
    public OutboxDispatcher(OutboxEventRepository repository, TaskEventProducer producer,
                            ObjectMapper objectMapper,
                            @Value("${outbox.batch-size:50}") int batchSize,
                            @Value("${outbox.lease-seconds:60}") long leaseSeconds,
                            @Value("${outbox.confirm-timeout-ms:5000}") long confirmTimeoutMillis,
                            PlatformTransactionManager transactionManager,
                            OutboxMetrics metrics) {
        this.repository = repository;
        this.producer = producer;
        this.objectMapper = objectMapper;
        this.batchSize = batchSize;
        this.leaseSeconds = leaseSeconds;
        this.confirmTimeoutMillis = confirmTimeoutMillis;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.metrics = metrics;
    }

    @Scheduled(fixedDelayString = "${outbox.dispatch-interval-ms:5000}")
    public void dispatch() {
        List<OutboxEvent> claimed = claimBatch();
        for (OutboxEvent event : claimed) {
            publishOne(event);
        }
    }

    @Transactional
    protected List<OutboxEvent> claimBatch() {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> claimBatchInTransaction());
        }
        return claimBatchInTransaction();
    }

    private List<OutboxEvent> claimBatchInTransaction() {
        LocalDateTime now = LocalDateTime.now();
        List<OutboxEvent> events = repository.findClaimable(now, batchSize);
        LocalDateTime leaseUntil = now.plusSeconds(leaseSeconds);
        events.forEach(event -> event.markProcessing(leaseUntil));
        repository.flush();
        return events;
    }

    @Transactional
    protected void publishOne(OutboxEvent event) {
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> publishOneInTransaction(event));
            return;
        }
        publishOneInTransaction(event);
    }

    private void publishOneInTransaction(OutboxEvent event) {
        metrics.recordAttempt();
        long started = System.nanoTime();
        try {
            OutboxService.Envelope envelope = objectMapper.readValue(
                    event.getPayload(), OutboxService.Envelope.class);
            TaskEvent taskEvent = new TaskEvent(
                    com.eva.evagita.model.NotificationType.valueOf(envelope.eventType().toString()),
                    envelope.userId(), envelope.taskId(), envelope.taskTitle(),
                    envelope.eventId(), envelope.overdueCycleKey());
            if (producer.sendAndConfirm(taskEvent, confirmTimeoutMillis)) {
                event.markPublished(LocalDateTime.now());
            } else {
                metrics.recordError();
                event.markRetry(LocalDateTime.now().plusSeconds(backoffSeconds(event.getAttempts())),
                        "RabbitMQ publication was not confirmed");
            }
        } catch (Exception exception) {
            metrics.recordError();
            event.markRetry(LocalDateTime.now().plusSeconds(backoffSeconds(event.getAttempts())),
                    exception.getClass().getSimpleName() + ": " + exception.getMessage());
        }
        metrics.publishDuration().record(System.nanoTime() - started, java.util.concurrent.TimeUnit.NANOSECONDS);
        repository.saveAndFlush(event);
    }

    private long backoffSeconds(int attempts) {
        return Math.min(300, 1L << Math.min(8, Math.max(0, attempts - 1)));
    }
}
