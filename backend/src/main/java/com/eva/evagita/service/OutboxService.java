package com.eva.evagita.service;

import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.model.OutboxEvent;
import com.eva.evagita.repository.OutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "outbox.dispatch-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxService {
    private final OutboxEventRepository repository;
    private final ObjectMapper objectMapper;

    @Value("${outbox.schema-version:1}")
    private int schemaVersion;

    public OutboxService(OutboxEventRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void enqueue(TaskEvent event) {
        try {
            String payload = objectMapper.writeValueAsString(new Envelope(
                    schemaVersion, event.eventId(), event.type(), event.userId(),
                    event.taskId(), event.taskTitle(), event.overdueCycleKey(), LocalDateTime.now().toString()));
            repository.save(new OutboxEvent(event.eventId(), event.type().name(),
                    "task", String.valueOf(event.taskId()), payload, LocalDateTime.now()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize outbox event", exception);
        }
    }

    public record Envelope(int schemaVersion, UUID eventId, Object eventType,
                           Long userId, Long taskId, String taskTitle,
                           String overdueCycleKey, String occurredAt) {}
}
