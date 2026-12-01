package com.eva.evagita.repository;

import com.eva.evagita.model.Notification;
import com.eva.evagita.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Optional<Notification> findByIdAndUser(Long id, User user);

    List<Notification> findAllByUserOrderByCreatedAtDesc(User user);

    List<Notification> findAllByUserAndReadFalseOrderByCreatedAtDesc(User user);

    long countByUserAndReadFalse(User user);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Notification n set n.read = true, n.updatedAt = :updatedAt
            where n.user = :user and n.read = false
            """)
    int markAllRead(@Param("user") User user, @Param("updatedAt") java.time.LocalDateTime updatedAt);

    Optional<Notification> findByEventId(UUID eventId);

    @Modifying
    @Query(value = """
            INSERT INTO notifications
                (user_id, type, message, read, created_at, updated_at,
                 event_id, overdue_cycle_key, task_id)
            VALUES
                (:userId, :type, :message, false, CURRENT_TIMESTAMP,
                 CURRENT_TIMESTAMP, :eventId, :overdueCycleKey, :taskId)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("userId") Long userId,
            @Param("type") String type,
            @Param("message") String message,
            @Param("eventId") UUID eventId,
            @Param("overdueCycleKey") String overdueCycleKey,
            @Param("taskId") Long taskId
    );
}
