package com.eva.evagita.messaging;

import com.eva.evagita.PostgresIntegrationTest;
import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.model.Notification;
import com.eva.evagita.model.NotificationType;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.NotificationRepository;
import com.eva.evagita.repository.ProjectRepository;
import com.eva.evagita.repository.TagRepository;
import com.eva.evagita.repository.TaskRepository;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class NotificationIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private TagRepository tagRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtService jwtService;

    private MockMvc mockMvc;

    private User testUser;

    private String testUserToken;

    @Autowired
    private TaskEventConsumer taskEventConsumer;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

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

        testUser = userRepository.saveAndFlush(
                new User(
                        "notification-integration-user",
                        "notification-integration@example.com",
                        "password"
                )
        );

        testUserToken = jwtService.generateToken(testUser);
    }

    @Test
    void shouldCreateNotificationWhenTaskIsCreatedThroughRestApi() throws Exception {
        mockMvc.perform(post("/api/tasks")
                        .header("Authorization", "Bearer " + testUserToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Notification integration task",
                                  "description": "Task for RabbitMQ integration test",
                                  "status": "TODO",
                                  "priority": "MEDIUM"
                                }
                                """))
                .andExpect(status().isCreated());

        assertThat(taskRepository.count()).isEqualTo(1);

        Notification notification = waitForNotification();

        assertThat(notification.getUser().getId())
                .isEqualTo(testUser.getId());

        assertThat(notification.getType())
                .isEqualTo(NotificationType.TASK_CREATED);

        assertThat(notification.getMessage())
                .isEqualTo("Task created: Notification integration task");

        Long taskId = taskRepository.findAll().getFirst().getId();
        assertThat(notification.getTaskId()).isEqualTo(taskId);
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/tasks/{id}", taskId)
                        .header("Authorization", "Bearer " + testUserToken))
                .andExpect(status().isOk());

        assertThat(notification.isRead())
                .isFalse();
    }

    @Test
    void shouldIgnoreRedeliveryOfTheSameEvent() {
        UUID eventId = UUID.randomUUID();
        TaskEvent event = new TaskEvent(
                NotificationType.TASK_UPDATED,
                testUser.getId(),
                42L,
                "Repeated task event",
                eventId,
                null
        );

        taskEventConsumer.consume(event);
        taskEventConsumer.consume(event);

        assertThat(notificationRepository.findAllByUserOrderByCreatedAtDesc(testUser))
                .hasSize(1)
                .first()
                .extracting(Notification::getEventId)
                .isEqualTo(eventId);
    }

    @Test
    void shouldDeduplicateConcurrentDeliveryOfTheSameEvent() throws Exception {
        UUID eventId = UUID.randomUUID();
        TaskEvent event = new TaskEvent(
                NotificationType.TASK_UPDATED,
                testUser.getId(),
                43L,
                "Concurrent task event",
                eventId,
                null
        );

        try (ExecutorService executor = Executors.newFixedThreadPool(8)) {
            List<Future<?>> deliveries = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                deliveries.add(executor.submit(() -> taskEventConsumer.consume(event)));
            }
            for (Future<?> delivery : deliveries) {
                delivery.get();
            }
        }

        assertThat(notificationRepository.findAllByUserOrderByCreatedAtDesc(testUser))
                .hasSize(1)
                .first()
                .extracting(Notification::getEventId)
                .isEqualTo(eventId);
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
                "Notification was not created by TaskEventConsumer within 5 seconds"
        );
    }
}
