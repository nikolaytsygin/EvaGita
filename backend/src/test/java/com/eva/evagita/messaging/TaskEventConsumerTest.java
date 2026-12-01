package com.eva.evagita.messaging;

import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.model.Notification;
import com.eva.evagita.model.NotificationType;
import com.eva.evagita.model.Task;
import com.eva.evagita.model.TaskStatus;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.TaskRepository;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.service.BusinessClock;
import com.eva.evagita.service.OverdueCycleKey;
import com.eva.evagita.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TaskEventConsumerTest {

    @Mock
    private NotificationService notificationService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private BusinessClock businessClock;

    private TaskEventConsumer taskEventConsumer;

    @BeforeEach
    void setUp() {
        taskEventConsumer = new TaskEventConsumer(
                notificationService,
                userRepository,
                taskRepository,
                businessClock
        );
    }

    @Test
    void consume_shouldCreateNotificationForTaskCreatedEvent() {
        User user = new User(
                "consumer-test-user",
                "consumer-test@example.com",
                "password"
        );

        TaskEvent event = new TaskEvent(
                NotificationType.TASK_CREATED,
                1L,
                10L,
                "Test task"
        );

        when(userRepository.findById(1L))
                .thenReturn(Optional.of(user));

        taskEventConsumer.consume(event);

        verify(notificationService).createNotification(
                user,
                NotificationType.TASK_CREATED,
                "Task created: Test task",
                event.eventId(),
                event.overdueCycleKey(),
                event.taskId()
        );
    }

    @Test
    void consume_shouldCreateNotificationForTaskUpdatedEvent() {
        User user = new User(
                "consumer-test-user",
                "consumer-test@example.com",
                "password"
        );

        TaskEvent event = new TaskEvent(
                NotificationType.TASK_UPDATED,
                1L,
                10L,
                "Updated task"
        );

        when(userRepository.findById(1L))
                .thenReturn(Optional.of(user));

        taskEventConsumer.consume(event);

        verify(notificationService).createNotification(
                user,
                NotificationType.TASK_UPDATED,
                "Task updated: Updated task",
                event.eventId(),
                event.overdueCycleKey(),
                event.taskId()
        );
    }

    @Test
    void consume_shouldCreateNotificationForTaskCompletedEvent() {
        User user = new User(
                "consumer-test-user",
                "consumer-test@example.com",
                "password"
        );

        TaskEvent event = new TaskEvent(
                NotificationType.TASK_COMPLETED,
                1L,
                10L,
                "Completed task"
        );

        when(userRepository.findById(1L))
                .thenReturn(Optional.of(user));

        taskEventConsumer.consume(event);

        verify(notificationService).createNotification(
                user,
                NotificationType.TASK_COMPLETED,
                "Task completed: Completed task",
                event.eventId(),
                event.overdueCycleKey(),
                event.taskId()
        );
    }

    @Test
    void consume_shouldCreateNotificationForTaskOverdueEvent() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);

        Task task = new Task();
        task.setId(10L);
        task.setUser(user);
        task.setTitle("Overdue task");
        task.setStatus(TaskStatus.TODO);
        task.setDueDate(LocalDate.of(2026, 11, 1));

        TaskEvent event = TaskEvent.overdue(
                1L,
                10L,
                "Overdue task",
                OverdueCycleKey.forTask(task)
        );

        when(taskRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(task));
        when(businessClock.currentDate())
                .thenReturn(LocalDate.of(2026, 11, 4));

        taskEventConsumer.consume(event);

        verify(notificationService).createNotification(
                user,
                NotificationType.TASK_OVERDUE,
                "Task overdue: Overdue task",
                event.eventId(),
                event.overdueCycleKey(),
                event.taskId()
        );
    }

    @Test
    void consume_shouldUseCurrentTaskTitleForOverdueNotification() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);

        Task task = new Task();
        task.setId(10L);
        task.setUser(user);
        task.setTitle("New title");
        task.setStatus(TaskStatus.TODO);
        task.setDueDate(LocalDate.of(2026, 11, 1));

        TaskEvent event = TaskEvent.overdue(
                1L,
                10L,
                "Old title",
                OverdueCycleKey.forTask(task)
        );

        when(taskRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(task));
        when(businessClock.currentDate())
                .thenReturn(LocalDate.of(2026, 11, 4));

        taskEventConsumer.consume(event);

        verify(notificationService).createNotification(
                user,
                NotificationType.TASK_OVERDUE,
                "Task overdue: New title",
                event.eventId(),
                event.overdueCycleKey(),
                event.taskId()
        );
    }

    @Test
    void consume_shouldIgnoreOverdueEventWhenTaskIsNoLongerOverdue() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);

        Task task = new Task();
        task.setId(10L);
        task.setUser(user);
        task.setStatus(TaskStatus.TODO);
        task.setDueDate(LocalDate.of(2026, 11, 10));

        TaskEvent event = TaskEvent.overdue(
                1L,
                10L,
                "Overdue task",
                "task:10:due:2026-11-01:version:0"
        );

        when(taskRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(task));
        when(businessClock.currentDate())
                .thenReturn(LocalDate.of(2026, 11, 4));

        taskEventConsumer.consume(event);

        verifyNoInteractions(notificationService);
    }

    @Test
    void consume_shouldIgnoreOverdueEventWhenCycleKeyIsStale() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(1L);

        Task task = new Task();
        task.setId(10L);
        task.setUser(user);
        task.setStatus(TaskStatus.TODO);
        task.setDueDate(LocalDate.of(2026, 11, 1));
        task.advanceOverdueCycle();

        TaskEvent event = TaskEvent.overdue(
                1L,
                10L,
                "Overdue task",
                "task:10:due:2026-11-01:version:0"
        );

        when(taskRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(task));
        when(businessClock.currentDate())
                .thenReturn(LocalDate.of(2026, 11, 4));

        taskEventConsumer.consume(event);

        verifyNoInteractions(notificationService);
    }

    @Test
    void consume_shouldIgnoreOverdueEventWhenTaskOwnerDoesNotMatch() {
        User owner = mock(User.class);
        when(owner.getId()).thenReturn(2L);

        Task task = new Task();
        task.setId(10L);
        task.setUser(owner);
        task.setStatus(TaskStatus.TODO);
        task.setDueDate(LocalDate.of(2026, 11, 1));

        TaskEvent event = TaskEvent.overdue(
                1L,
                10L,
                "Overdue task",
                OverdueCycleKey.forTask(task)
        );

        when(taskRepository.findByIdForUpdate(10L))
                .thenReturn(Optional.of(task));

        taskEventConsumer.consume(event);

        verifyNoInteractions(notificationService);
    }

    @Test
    void consume_shouldRejectEventWhenUserDoesNotExist() {
        TaskEvent event = new TaskEvent(
                NotificationType.TASK_CREATED,
                999L,
                10L,
                "Unknown user task"
        );

        when(userRepository.findById(999L))
                .thenReturn(Optional.empty());

        assertThrows(
                org.springframework.amqp.AmqpRejectAndDontRequeueException.class,
                () -> taskEventConsumer.consume(event)
        );

        verify(notificationService, never())
                .createNotification(any(), any(), any());
    }

    @Test
    void consume_shouldPassCorrectNotificationData() {
        User user = new User(
                "consumer-test-user",
                "consumer-test@example.com",
                "password"
        );

        TaskEvent event = new TaskEvent(
                NotificationType.TASK_CREATED,
                1L,
                42L,
                "Important task"
        );

        when(userRepository.findById(1L))
                .thenReturn(Optional.of(user));

        taskEventConsumer.consume(event);

        ArgumentCaptor<User> userCaptor =
                ArgumentCaptor.forClass(User.class);
        ArgumentCaptor<NotificationType> typeCaptor =
                ArgumentCaptor.forClass(NotificationType.class);
        ArgumentCaptor<String> messageCaptor =
                ArgumentCaptor.forClass(String.class);

        verify(notificationService).createNotification(
                userCaptor.capture(),
                typeCaptor.capture(),
                messageCaptor.capture(),
                eq(event.eventId()),
                eq(event.overdueCycleKey()),
                eq(event.taskId())
        );

        assertThat(userCaptor.getValue()).isSameAs(user);
        assertThat(typeCaptor.getValue())
                .isEqualTo(NotificationType.TASK_CREATED);
        assertThat(messageCaptor.getValue())
                .isEqualTo("Task created: Important task");
    }
}
