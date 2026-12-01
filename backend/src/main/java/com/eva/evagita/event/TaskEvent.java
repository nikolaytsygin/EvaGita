package com.eva.evagita.event;

import com.eva.evagita.model.NotificationType;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public record TaskEvent(
        NotificationType type,
        Long userId,
        Long taskId,
        String taskTitle,
        UUID eventId,
        String overdueCycleKey
) {

    public TaskEvent(
            NotificationType type,
            Long userId,
            Long taskId,
            String taskTitle
    ) {
        this(type, userId, taskId, taskTitle, UUID.randomUUID(), null);
    }

    public static TaskEvent overdue(
            Long userId,
            Long taskId,
            String taskTitle,
            String overdueCycleKey
    ) {
        UUID eventId = UUID.nameUUIDFromBytes(
                overdueCycleKey.getBytes(StandardCharsets.UTF_8)
        );
        return new TaskEvent(
                NotificationType.TASK_OVERDUE,
                userId,
                taskId,
                taskTitle,
                eventId,
                overdueCycleKey
        );
    }
}
