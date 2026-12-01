package com.eva.evagita.service;

import com.eva.evagita.model.OutboxEventStatus;
import com.eva.evagita.repository.OutboxEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

@Component
public class OutboxMetrics {
    private final OutboxEventRepository repository;
    private final Timer publishDuration;
    private final io.micrometer.core.instrument.Counter publishAttempts;
    private final io.micrometer.core.instrument.Counter publishErrors;

    public OutboxMetrics(OutboxEventRepository repository, MeterRegistry registry) {
        this.repository = repository;
        this.publishDuration = Timer.builder("evagita.outbox.publish.duration")
                .description("Outbox publication duration")
                .register(registry);
        this.publishAttempts = registry.counter("evagita.outbox.publish.attempts");
        this.publishErrors = registry.counter("evagita.outbox.publish.errors");
        registry.gauge("evagita.outbox.pending", repository,
                r -> r.countByStatus(OutboxEventStatus.PENDING));
        registry.gauge("evagita.outbox.processing", repository,
                r -> r.countByStatus(OutboxEventStatus.PROCESSING));
        registry.gauge("evagita.outbox.published", repository,
                r -> r.countByStatus(OutboxEventStatus.PUBLISHED));
        registry.gauge("evagita.outbox.failed", repository,
                r -> r.countByStatus(OutboxEventStatus.FAILED));
        registry.gauge("evagita.outbox.oldest.pending.age", repository, r -> {
            LocalDateTime oldest = r.oldestCreatedAt(OutboxEventStatus.PENDING);
            return oldest == null ? 0d : Duration.between(oldest, LocalDateTime.now()).toSeconds();
        });
    }

    public Timer publishDuration() { return publishDuration; }
    public void recordAttempt() { publishAttempts.increment(); }
    public void recordError() { publishErrors.increment(); }
}
