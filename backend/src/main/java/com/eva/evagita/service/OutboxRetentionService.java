package com.eva.evagita.service;

import com.eva.evagita.model.OutboxEventStatus;
import com.eva.evagita.repository.OutboxEventRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@ConditionalOnProperty(name = "outbox.retention.enabled", havingValue = "true")
public class OutboxRetentionService {
    private final OutboxEventRepository repository;
    private final int retentionDays;
    private final int batchSize;

    public OutboxRetentionService(OutboxEventRepository repository,
                                  @Value("${outbox.retention.days:30}") int retentionDays,
                                  @Value("${outbox.retention.batch-size:100}") int batchSize) {
        this.repository = repository;
        this.retentionDays = retentionDays;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${outbox.retention.interval-ms:3600000}")
    @Transactional
    public int cleanup() {
        if (retentionDays <= 0 || batchSize <= 0) return 0;
        LocalDateTime now = LocalDateTime.now();
        return repository.deletePublishedBefore(
                OutboxEventStatus.PUBLISHED,
                now.minusDays(retentionDays), now, batchSize);
    }
}
