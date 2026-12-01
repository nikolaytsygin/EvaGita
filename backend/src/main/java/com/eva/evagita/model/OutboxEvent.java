package com.eva.evagita.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "outbox_events", indexes = {
        @Index(name = "ix_outbox_pending", columnList = "status,next_attempt_at,created_at"),
        @Index(name = "ix_outbox_lease", columnList = "status,locked_until")
})
public class OutboxEvent {
    @Id
    @Column(nullable = false, updatable = false)
    private UUID id;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "aggregate_type", nullable = false, length = 100)
    private String aggregateType;

    @Column(name = "aggregate_id", nullable = false, length = 100)
    private String aggregateId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OutboxEventStatus status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "next_attempt_at", nullable = false)
    private LocalDateTime nextAttemptAt;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    protected OutboxEvent() {}

    public OutboxEvent(UUID id, String eventType, String aggregateType,
                       String aggregateId, String payload, LocalDateTime now) {
        this.id = id;
        this.eventType = eventType;
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.payload = payload;
        this.status = OutboxEventStatus.PENDING;
        this.attempts = 0;
        this.createdAt = now;
        this.nextAttemptAt = now;
    }

    public UUID getId() { return id; }
    public String getEventType() { return eventType; }
    public String getAggregateType() { return aggregateType; }
    public String getAggregateId() { return aggregateId; }
    public String getPayload() { return payload; }
    public OutboxEventStatus getStatus() { return status; }
    public int getAttempts() { return attempts; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getNextAttemptAt() { return nextAttemptAt; }
    public LocalDateTime getPublishedAt() { return publishedAt; }
    public String getLastError() { return lastError; }
    public LocalDateTime getLockedUntil() { return lockedUntil; }
    public void markProcessing(LocalDateTime until) { status = OutboxEventStatus.PROCESSING; lockedUntil = until; attempts++; }
    public void markPublished(LocalDateTime at) { status = OutboxEventStatus.PUBLISHED; publishedAt = at; lockedUntil = null; lastError = null; }
    public void markRetry(LocalDateTime next, String error) { status = attempts >= 10 ? OutboxEventStatus.FAILED : OutboxEventStatus.PENDING; nextAttemptAt = next; lockedUntil = null; lastError = error; }
}
