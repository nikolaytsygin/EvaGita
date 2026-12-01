package com.eva.evagita.service;

import com.eva.evagita.model.OutboxEventStatus;
import com.eva.evagita.repository.OutboxEventRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class OutboxMetricsTest {
    @Test
    void registersStateGaugesWithoutSensitiveLabels() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.countByStatus(any())).thenReturn(3L);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new OutboxMetrics(repository, registry);

        assertThat(registry.get("evagita.outbox.pending").gauge().value()).isEqualTo(3d);
        var meter = registry.getMeters().stream()
                .filter(candidate -> candidate.getId().getName().equals("evagita.outbox.pending"))
                .findFirst().orElseThrow();
        assertThat(meter.getId().getTags()).isEmpty();
        assertThat(registry.find("evagita.outbox.publish.attempts").counter()).isNotNull();
        assertThat(registry.find("evagita.outbox.publish.duration").timer()).isNotNull();
        verify(repository).countByStatus(OutboxEventStatus.PENDING);
    }
}
