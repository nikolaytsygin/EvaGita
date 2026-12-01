package com.eva.evagita.service;

import com.eva.evagita.PostgresIntegrationTest;
import com.eva.evagita.exception.TaskVersionConflictException;
import com.eva.evagita.messaging.TaskEventProducer;
import com.eva.evagita.model.Task;
import com.eva.evagita.model.TaskPriority;
import com.eva.evagita.model.TaskStatus;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.NotificationRepository;
import com.eva.evagita.repository.ProjectRepository;
import com.eva.evagita.repository.TagRepository;
import com.eva.evagita.repository.TaskRepository;
import com.eva.evagita.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
class TaskOptimisticLockIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private TaskService taskService;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private TagRepository tagRepository;

    @MockitoBean
    private TaskEventProducer taskEventProducer;


    private User testUser;
    private Long taskId;

    @BeforeEach
    void setUp() {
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
                "optimistic-lock-user",
                "optimistic-lock@example.com",
                "password"
        ));

        Task task = new Task();
        task.setTitle("Concurrent task");
        task.setStatus(TaskStatus.TODO);
        task.setPriority(TaskPriority.MEDIUM);
        task.setUser(testUser);
        taskId = taskRepository.saveAndFlush(task).getId();
    }

    @Test
    void concurrentUpdatesWithSameVersionProduceOneConflict() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        Future<String> first = executor.submit(() -> updateWithTitle(
                "First winner",
                start
        ));
        Future<String> second = executor.submit(() -> updateWithTitle(
                "Second contender",
                start
        ));

        start.countDown();

        List<String> results = new ArrayList<>(List.of(
                first.get(),
                second.get()
        ));
        executor.shutdownNow();

        assertThat(results).containsExactlyInAnyOrder("success", "conflict");

        Task stored = taskRepository.findById(taskId).orElseThrow();
        assertThat(stored.getTaskVersion()).isEqualTo(1L);
        assertThat(List.of("First winner", "Second contender"))
                .contains(stored.getTitle());
        verify(taskEventProducer, times(1)).send(org.mockito.ArgumentMatchers.any());
    }

    private String updateWithTitle(
            String title,
            CountDownLatch start
    ) throws InterruptedException {
        start.await();

        Task update = new Task();
        update.setTitle(title);
        update.setStatus(TaskStatus.TODO);
        update.setPriority(TaskPriority.MEDIUM);

        try {
            taskService.updateTask(taskId, update, testUser, 0L);
            return "success";
        } catch (TaskVersionConflictException exception) {
            return "conflict";
        }
    }
}
