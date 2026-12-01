package com.eva.evagita.service;

import com.eva.evagita.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OutboxRetentionServiceTest {
    @Test
    void disabledByNonPositiveRetentionDoesNothing() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxRetentionService service = new OutboxRetentionService(repository, 0, 100);
        assertThat(service.cleanup()).isZero();
        verifyNoInteractions(repository);
    }

    @Test
    void deletesOnlyPublishedBatchThroughRepositoryPolicy() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.deletePublishedBefore(any(), any(), any(), eq(25))).thenReturn(25);
        OutboxRetentionService service = new OutboxRetentionService(repository, 30, 25);
        assertThat(service.cleanup()).isEqualTo(25);
        verify(repository).deletePublishedBefore(any(), any(), any(), eq(25));
    }
}
