package com.eva.evagita.messaging;

import com.eva.evagita.config.RabbitMQConfig;
import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.model.NotificationType;
import com.eva.evagita.model.Task;
import com.eva.evagita.model.TaskStatus;
import com.eva.evagita.repository.TaskRepository;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.service.BusinessClock;
import com.eva.evagita.service.NotificationService;
import com.eva.evagita.service.OverdueCycleKey;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Component
public class TaskEventConsumer {

    private final NotificationService notificationService;
    private final UserRepository userRepository;
    private final TaskRepository taskRepository;
    private final BusinessClock businessClock;

    public TaskEventConsumer(
            NotificationService notificationService,
            UserRepository userRepository,
            TaskRepository taskRepository,
            BusinessClock businessClock
    ) {
        this.notificationService = notificationService;
        this.userRepository = userRepository;
        this.taskRepository = taskRepository;
        this.businessClock = businessClock;
    }

    @RabbitListener(queues = RabbitMQConfig.NOTIFICATION_QUEUE)
    @Transactional
    public void consume(TaskEvent event) {
        if (event == null
                || event.eventId() == null
                || event.type() == null
                || event.userId() == null
                || event.taskId() == null) {
            throw new AmqpRejectAndDontRequeueException(
                    "Task event is missing required fields"
            );
        }

        if (event.type() == NotificationType.TASK_OVERDUE) {
            consumeOverdueEvent(event);
            return;
        }

        User user = userRepository.findById(event.userId())
                .orElseThrow(() ->
                        new AmqpRejectAndDontRequeueException(
                                "User not found for task event"
                        )
                );

        String message = buildMessage(event);

        notificationService.createNotification(
                user,
                event.type(),
                message,
                event.eventId(),
                event.overdueCycleKey(),
                event.taskId()
        );
    }

    private void consumeOverdueEvent(TaskEvent event) {
        if (event.overdueCycleKey() == null) {
            throw new AmqpRejectAndDontRequeueException(
                    "Overdue task event is missing overdueCycleKey"
            );
        }

        Task task = taskRepository.findByIdForUpdate(event.taskId())
                .orElse(null);

        if (task == null
                || task.getUser() == null
                || !Objects.equals(task.getUser().getId(), event.userId())
                || task.getDueDate() == null
                || !task.getDueDate().isBefore(businessClock.currentDate())
                || task.getStatus() == TaskStatus.DONE
                || !OverdueCycleKey.forTask(task)
                .equals(event.overdueCycleKey())) {
            return;
        }

        notificationService.createNotification(
                task.getUser(),
                event.type(),
                buildMessage(event, task.getTitle()),
                event.eventId(),
                event.overdueCycleKey(),
                event.taskId()
        );
    }

    private String buildMessage(TaskEvent event) {
        return buildMessage(event, event.taskTitle());
    }

    private String buildMessage(TaskEvent event, String taskTitle) {
        return switch (event.type()) {
            case TASK_CREATED ->
                    "Task created: " + taskTitle;

            case TASK_UPDATED ->
                    "Task updated: " + taskTitle;

            case TASK_COMPLETED ->
                    "Task completed: " + taskTitle;

            case TASK_OVERDUE ->
                    "Task overdue: " + taskTitle;
        };
    }
}
