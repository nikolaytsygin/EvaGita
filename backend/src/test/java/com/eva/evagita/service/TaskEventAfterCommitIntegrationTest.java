package com.eva.evagita.service;

import com.eva.evagita.PostgresIntegrationTest;
import com.eva.evagita.messaging.TaskEventProducer;
import com.eva.evagita.model.Task;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringBootTest
class TaskEventAfterCommitIntegrationTest extends PostgresIntegrationTest {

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

    @Autowired
    private PlatformTransactionManager transactionManager;

    @MockitoBean
    private TaskEventProducer taskEventProducer;


    private User testUser;

    @BeforeEach
    void setUp() {
        reset(taskEventProducer);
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
                "after-commit-user",
                "after-commit@example.com",
                "password"
        ));
    }

    @Test
    void taskCreatedEventIsSentAfterCommit() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        Task task = new Task();
        task.setTitle("After commit task");
        task.setUser(testUser);

        template.executeWithoutResult(status -> taskService.createTask(task));

        verify(taskEventProducer).send(any());
    }

    @Test
    void taskCreatedEventIsNotSentAfterRollback() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        Task task = new Task();
        task.setTitle("Rolled back task");
        task.setUser(testUser);

        template.executeWithoutResult(status -> {
            taskService.createTask(task);
            status.setRollbackOnly();
        });

        verifyNoInteractions(taskEventProducer);
    }
}
