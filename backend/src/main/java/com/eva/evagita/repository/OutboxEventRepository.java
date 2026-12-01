package com.eva.evagita.repository;

import com.eva.evagita.model.OutboxEvent;
import com.eva.evagita.model.OutboxEventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {
    long countByStatus(OutboxEventStatus status);

    @Query("select min(e.createdAt) from OutboxEvent e where e.status = :status")
    java.time.LocalDateTime oldestCreatedAt(@Param("status") OutboxEventStatus status);

    @Modifying
    @Query(value = "delete from outbox_events where id in (select id from outbox_events where status = :status and published_at < :cutoff and (locked_until is null or locked_until < :now) order by published_at limit :batch)", nativeQuery = true)
    int deletePublishedBefore(@Param("status") OutboxEventStatus status,
                              @Param("cutoff") LocalDateTime cutoff,
                              @Param("now") LocalDateTime now,
                              @Param("batch") int batch);
    @Query(value = """
        select * from outbox_events
        where (status = 'PENDING' and next_attempt_at <= :now)
           or (status = 'PROCESSING' and locked_until < :now)
        order by created_at
        limit :batch
        for update skip locked
        """, nativeQuery = true)
    List<OutboxEvent> findClaimable(@Param("now") LocalDateTime now, @Param("batch") int batch);

    @Modifying
    @Query("update OutboxEvent e set e.status = :status, e.lockedUntil = null where e.id = :id")
    int resetStatus(@Param("id") UUID id, @Param("status") OutboxEventStatus status);
}
