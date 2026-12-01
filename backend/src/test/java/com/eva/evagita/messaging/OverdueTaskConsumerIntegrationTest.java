package com.eva.evagita.messaging;

import com.eva.evagita.PostgresIntegrationTest;
import com.eva.evagita.config.RabbitMQConfig;
import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.model.Notification;
import com.eva.evagita.model.Task;
import com.eva.evagita.model.TaskPriority;
import com.eva.evagita.model.TaskStatus;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.NotificationRepository;
import com.eva.evagita.repository.ProjectRepository;
import com.eva.evagita.repository.TagRepository;
import com.eva.evagita.repository.TaskRepository;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.service.OverdueCycleKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class OverdueTaskConsumerIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private TaskEventConsumer taskEventConsumer;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private TagRepository tagRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    private User testUser;

    @BeforeEach
    void setUp() {
        jdbcTemplate.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS ux_notifications_event_id
                ON notifications (event_id)
                WHERE event_id IS NOT NULL
                """);
        jdbcTemplate.execute("""
                CREATE UNIQUE INDEX IF NOT EXISTS ux_notifications_overdue_cycle_key
                ON notifications (overdue_cycle_key)
                WHERE overdue_cycle_key IS NOT NULL
                """);

        notificationRepository.deleteAll();
        notificationRepository.flush();
        taskRepository.deleteAll();
        taskRepository.flush();
        projectRepository.deleteAll();
        projectRepository.flush();
        tagRepository.deleteAll();
        tagRepository.flush();
        userRepository.deleteAll();
        userRepository.flush();

        testUser = userRepository.saveAndFlush(new User(
                "overdue-consumer-user",
                "overdue-consumer@example.com",
                "password"
        ));
    }

    @Test
    void validOverdueEventCreatesNotification() {
        Task task = createOverdueTask();
        TaskEvent event = overdueEvent(task);

        taskEventConsumer.consume(event);

        assertThat(notificationRepository.findAllByUserOrderByCreatedAtDesc(testUser))
                .hasSize(1);
    }

    @Test
    void staleEventAfterDueDateChangeDoesNotCreateNotification() {
        Task task = createOverdueTask();
        TaskEvent event = overdueEvent(task);

        task.setDueDate(LocalDate.of(2999, 1, 1));
        taskRepository.saveAndFlush(task);

        taskEventConsumer.consume(event);

        assertThat(notificationRepository.findAllByUserOrderByCreatedAtDesc(testUser))
                .isEmpty();
    }

    @Test
    void eventForTaskCompletedBeforeProcessingDoesNotCreateNotification() {
        Task task = createOverdueTask();
        TaskEvent event = overdueEvent(task);

        task.setStatus(TaskStatus.DONE);
        taskRepository.saveAndFlush(task);

        taskEventConsumer.consume(event);

        assertThat(notificationRepository.findAllByUserOrderByCreatedAtDesc(testUser))
                .isEmpty();
    }

    @Test
    void reopeningTaskCreatesNotificationForNewOverdueCycle() {
        Task task = createOverdueTask();
        TaskEvent firstEvent = overdueEvent(task);

        taskEventConsumer.consume(firstEvent);

        task = taskRepository.findById(task.getId()).orElseThrow();
        task.setStatus(TaskStatus.DONE);
        task.advanceOverdueCycle();
        taskRepository.saveAndFlush(task);

        task = taskRepository.findById(task.getId()).orElseThrow();
        task.setStatus(TaskStatus.TODO);
        task.setDueDate(LocalDate.of(2000, 1, 1));
        task.advanceOverdueCycle();
        taskRepository.saveAndFlush(task);

        TaskEvent secondEvent = overdueEvent(task);
        taskEventConsumer.consume(secondEvent);

        List<Notification> notifications =
                notificationRepository.findAllByUserOrderByCreatedAtDesc(testUser);

        assertThat(notifications)
                .hasSize(2)
                .extracting(Notification::getOverdueCycleKey)
                .containsExactlyInAnyOrder(
                        firstEvent.overdueCycleKey(),
                        secondEvent.overdueCycleKey()
                );
    }

    @Test
    void overdueNotificationUsesCurrentTaskTitle() {
        Task task = createOverdueTask();
        TaskEvent event = overdueEvent(task);

        task.setTitle("New title");
        taskRepository.saveAndFlush(task);

        taskEventConsumer.consume(event);

        assertThat(notificationRepository.findAllByUserOrderByCreatedAtDesc(testUser))
                .singleElement()
                .extracting(Notification::getMessage)
                .isEqualTo("Task overdue: New title");
    }

    @Test
    void overdueEventIsProcessedThroughRabbitMq() throws Exception {
        Task task = createOverdueTask();
        TaskEvent event = overdueEvent(task);

        rabbitTemplate.convertAndSend(
                RabbitMQConfig.TASK_EXCHANGE,
                RabbitMQConfig.TASK_ROUTING_KEY,
                event
        );

        Notification notification = waitForNotification();

        assertThat(notification.getMessage())
                .isEqualTo("Task overdue: Overdue task");
        assertThat(notification.getOverdueCycleKey())
                .isEqualTo(event.overdueCycleKey());
    }

    @Test
    void concurrentDeliveryCreatesOnlyOneNotification() throws Exception {
        Task task = createOverdueTask();
        TaskEvent event = overdueEvent(task);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Future<?> first = executor.submit(() -> taskEventConsumer.consume(event));
        Future<?> second = executor.submit(() -> taskEventConsumer.consume(event));

        first.get();
        second.get();
        executor.shutdownNow();

        assertThat(notificationRepository.findAllByUserOrderByCreatedAtDesc(testUser))
                .hasSize(1);
    }

    private Task createOverdueTask() {
        Task task = new Task();
        task.setTitle("Overdue task");
        task.setStatus(TaskStatus.TODO);
        task.setPriority(TaskPriority.MEDIUM);
        task.setDueDate(LocalDate.of(2000, 1, 1));
        task.setUser(testUser);
        return taskRepository.saveAndFlush(task);
    }

    private TaskEvent overdueEvent(Task task) {
        return TaskEvent.overdue(
                testUser.getId(),
                task.getId(),
                task.getTitle(),
                OverdueCycleKey.forTask(task)
        );
    }

    private Notification waitForNotification() throws InterruptedException {
        for (int attempt = 0; attempt < 50; attempt++) {
            List<Notification> notifications =
                    notificationRepository.findAllByUserOrderByCreatedAtDesc(testUser);

            if (!notifications.isEmpty()) {
                return notifications.getFirst();
            }

            Thread.sleep(100);
        }

        throw new AssertionError(
                "Notification was not created by RabbitMQ consumer within 5 seconds"
        );
    }
}
