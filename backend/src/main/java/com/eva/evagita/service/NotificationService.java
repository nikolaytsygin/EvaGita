package com.eva.evagita.service;

import com.eva.evagita.model.Notification;
import com.eva.evagita.model.User;

import java.util.List;
import java.util.UUID;

public interface NotificationService {

    List<Notification> getNotifications(User user);

    List<Notification> getUnreadNotifications(User user);

    long countUnreadNotifications(User user);

    Notification createNotification(
            User user,
            com.eva.evagita.model.NotificationType type,
            String message
    );

    Notification createNotification(
            User user,
            com.eva.evagita.model.NotificationType type,
            String message,
            UUID eventId,
            String overdueCycleKey
    );

    Notification createNotification(User user, com.eva.evagita.model.NotificationType type,
                                    String message, UUID eventId, String overdueCycleKey, Long taskId);

    void markAllRead(User user);

    Notification markAsRead(Long notificationId, User user);
}
