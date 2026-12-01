package com.eva.evagita.service;

import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.model.NotificationType;
import com.eva.evagita.model.OutboxEvent;
import com.eva.evagita.repository.OutboxEventRepository;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OutboxServiceTest {
    @Test
    void enqueuePersistsVersionedEnvelopeWithStableEventId() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxService service = new OutboxService(
                repository, JsonMapper.builder().findAndAddModules().build());
        UUID eventId = UUID.randomUUID();

        service.enqueue(new TaskEvent(NotificationType.TASK_CREATED, 7L, 8L,
                "safe title", eventId, null));

        var captor = org.mockito.ArgumentCaptor.forClass(OutboxEvent.class);
        verify(repository).save(captor.capture());
        OutboxEvent saved = captor.getValue();
        assertThat(saved.getId()).isEqualTo(eventId);
        assertThat(saved.getStatus().name()).isEqualTo("PENDING");
        assertThat(saved.getPayload()).contains("schemaVersion", eventId.toString(), "TASK_CREATED");
        assertThat(saved.getPayload()).doesNotContain("password", "JWT", "secret");
    }
}
