package com.eva.evagita.service;

import com.eva.evagita.config.BusinessTimeProperties;
import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.messaging.TaskEventProducer;
import com.eva.evagita.model.NotificationType;
import com.eva.evagita.exception.TaskNotFoundException;
import com.eva.evagita.exception.TaskVersionConflictException;
import com.eva.evagita.model.Task;
import com.eva.evagita.model.TaskPriority;
import com.eva.evagita.model.TaskStatus;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.TaskRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TaskServiceImplTest {

    @Mock
    private TaskRepository taskRepository;

    @Mock
    private TaskEventProducer taskEventProducer;

    private TaskServiceImpl taskService;

    private User testUser;

    @BeforeEach
    void setUp() {
        taskService = new TaskServiceImpl(
                taskRepository,
                null,
                null,
                taskEventProducer,
                new BusinessClock(
                        Clock.fixed(
                                Instant.parse("2026-11-04T12:00:00Z"),
                                ZoneOffset.UTC
                        ),
                        new BusinessTimeProperties()
                )
        );

        testUser = new User(
                "test-user",
                "test@example.com",
                "password"
        );
    }

    @Test
    void createTask_shouldSaveAndReturnTask() {
        Task task = new Task();
        task.setTitle("Test task");
        task.setUser(testUser);

        when(taskRepository.save(task)).thenReturn(task);

        Task result = taskService.createTask(task);

        assertSame(task, result);
        verify(taskRepository).save(task);
        verify(taskEventProducer).send(argThat(event ->
                event.type() == NotificationType.TASK_CREATED
                        && Objects.equals(event.userId(), testUser.getId())
                        && Objects.equals(event.taskId(), task.getId())
                        && event.taskTitle().equals(task.getTitle())
                        && event.eventId() != null
        ));
    }

    @Test
    void createTask_shouldPublishTaskCreatedEvent() {
        Task task = new Task();
        task.setId(1L);
        task.setTitle("Created task");
        task.setUser(testUser);

        when(taskRepository.save(task)).thenReturn(task);

        taskService.createTask(task);

        verify(taskEventProducer).send(argThat(event ->
                event.type() == NotificationType.TASK_CREATED
                        && Objects.equals(event.userId(), testUser.getId())
                        && Objects.equals(event.taskId(), 1L)
                        && event.taskTitle().equals("Created task")
                        && event.eventId() != null
        ));
    }

    @Test
    void updateTask_shouldPublishTaskUpdatedEventWhenStatusIsNotDone() {
        Long id = 1L;

        Task existingTask = new Task();
        existingTask.setId(id);
        existingTask.setTitle("Old title");
        existingTask.setStatus(TaskStatus.TODO);
        existingTask.setUser(testUser);

        Task updatedTask = new Task();
        updatedTask.setTitle("Updated title");
        updatedTask.setStatus(TaskStatus.IN_PROGRESS);
        updatedTask.setPriority(TaskPriority.HIGH);

        when(taskRepository.findByIdAndUser(id, testUser))
                .thenReturn(Optional.of(existingTask));
        when(taskRepository.saveAndFlush(existingTask))
                .thenReturn(existingTask);

        taskService.updateTask(id, updatedTask, testUser);

        verify(taskEventProducer).send(argThat(event ->
                event.type() == NotificationType.TASK_UPDATED
                        && Objects.equals(event.userId(), testUser.getId())
                        && Objects.equals(event.taskId(), id)
                        && event.taskTitle().equals("Updated title")
                        && event.eventId() != null
        ));
    }

    @Test
    void updateTask_shouldPublishTaskCompletedEventWhenStatusIsDone() {
        Long id = 2L;

        Task existingTask = new Task();
        existingTask.setId(id);
        existingTask.setTitle("Old title");
        existingTask.setStatus(TaskStatus.TODO);
        existingTask.setUser(testUser);

        Task updatedTask = new Task();
        updatedTask.setTitle("Completed task");
        updatedTask.setStatus(TaskStatus.DONE);
        updatedTask.setPriority(TaskPriority.HIGH);

        when(taskRepository.findByIdAndUser(id, testUser))
                .thenReturn(Optional.of(existingTask));
        when(taskRepository.saveAndFlush(existingTask))
                .thenReturn(existingTask);

        taskService.updateTask(id, updatedTask, testUser);

        verify(taskEventProducer).send(argThat(event ->
                event.type() == NotificationType.TASK_COMPLETED
                        && Objects.equals(event.userId(), testUser.getId())
                        && Objects.equals(event.taskId(), id)
                        && event.taskTitle().equals("Completed task")
                        && event.eventId() != null
        ));
    }

    @Test
    void getAllTasks_shouldReturnTasksForUser() {
        Task task1 = new Task();
        Task task2 = new Task();

        List<Task> tasks = List.of(task1, task2);

        when(taskRepository.findAllByUser(testUser)).thenReturn(tasks);

        List<Task> result = taskService.getAllTasks(testUser);

        assertEquals(2, result.size());
        assertEquals(tasks, result);
        verify(taskRepository).findAllByUser(testUser);
        verify(taskRepository, never()).findAll();
    }

    @Test
    void searchTasks_shouldReturnTasksMatchingTitleIgnoreCase() {
        Task task1 = new Task();
        task1.setTitle("Learn Git");

        Task task2 = new Task();
        task2.setTitle("GitHub project");

        List<Task> tasks = List.of(task1, task2);

        when(taskRepository.findAllByUserAndTitleContainingIgnoreCase(
                testUser,
                "git"
        )).thenReturn(tasks);

        List<Task> result = taskService.searchTasks("git", testUser);

        assertEquals(tasks, result);

        verify(taskRepository)
                .findAllByUserAndTitleContainingIgnoreCase(
                        testUser,
                        "git"
                );
    }

    @Test
    void searchTasksByDescription_shouldReturnTasksMatchingDescriptionIgnoreCase() {
        Task task1 = new Task();
        task1.setTitle("Task 1");
        task1.setDescription("Learn Docker");

        Task task2 = new Task();
        task2.setTitle("Task 2");
        task2.setDescription("Docker Compose practice");

        List<Task> tasks = List.of(task1, task2);

        when(taskRepository.findAllByUserAndDescriptionContainingIgnoreCase(
                testUser,
                "docker"
        )).thenReturn(tasks);

        List<Task> result =
                taskService.searchTasksByDescription("docker", testUser);

        assertEquals(tasks, result);

        verify(taskRepository)
                .findAllByUserAndDescriptionContainingIgnoreCase(
                        testUser,
                        "docker"
                );
    }

    @Test
    void searchTasksByDescription_shouldReturnEmptyListWhenDescriptionIsEmpty() {
        List<Task> result =
                taskService.searchTasksByDescription("", testUser);

        assertTrue(result.isEmpty());

        verify(taskRepository, never())
                .findAllByUserAndDescriptionContainingIgnoreCase(
                        any(),
                        any()
                );
    }

    @Test
    void searchTasksByDescription_shouldReturnEmptyListWhenDescriptionIsNull() {
        List<Task> result =
                taskService.searchTasksByDescription(null, testUser);

        assertTrue(result.isEmpty());

        verify(taskRepository, never())
                .findAllByUserAndDescriptionContainingIgnoreCase(
                        any(),
                        any()
                );
    }

    @Test
    void searchTasks_shouldReturnEmptyListWhenNothingMatches() {
        when(taskRepository.findAllByUserAndTitleContainingIgnoreCase(
                testUser,
                "missing"
        )).thenReturn(List.of());

        List<Task> result = taskService.searchTasks(
                "missing",
                testUser
        );

        assertTrue(result.isEmpty());

        verify(taskRepository)
                .findAllByUserAndTitleContainingIgnoreCase(
                        testUser,
                        "missing"
                );
    }

    @Test
    void getTaskById_shouldReturnTaskWhenExistsForUser() {
        Long id = 1L;
        Task task = new Task();
        task.setUser(testUser);

        when(taskRepository.findByIdAndUser(id, testUser))
                .thenReturn(Optional.of(task));

        Task result = taskService.getTaskById(id, testUser);

        assertSame(task, result);
        verify(taskRepository).findByIdAndUser(id, testUser);
        verify(taskRepository, never()).findById(id);
    }

    @Test
    void getTaskById_shouldThrowTaskNotFoundExceptionWhenTaskDoesNotBelongToUser() {
        Long id = 999L;

        when(taskRepository.findByIdAndUser(id, testUser))
                .thenReturn(Optional.empty());

        TaskNotFoundException exception = assertThrows(
                TaskNotFoundException.class,
                () -> taskService.getTaskById(id, testUser)
        );

        assertEquals(
                "Task with id " + id + " not found",
                exception.getMessage()
        );

        verify(taskRepository).findByIdAndUser(id, testUser);
    }

    @Test
    void createTask_shouldThrowExceptionWhenTitleIsEmpty() {
        Task task = new Task();
        task.setTitle("");
        task.setUser(testUser);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> taskService.createTask(task)
        );

        assertEquals(
                "Task title must not be empty",
                exception.getMessage()
        );

        verify(taskRepository, never()).save(any(Task.class));
    }

    @Test
    void deleteTask_shouldFindAndDeleteTaskForUser() {
        Long id = 1L;
        Task task = new Task();
        task.setUser(testUser);

        when(taskRepository.findByIdAndUser(id, testUser))
                .thenReturn(Optional.of(task));

        taskService.deleteTask(id, testUser);

        verify(taskRepository).findByIdAndUser(id, testUser);
        verify(taskRepository).delete(task);
        verify(taskRepository, never()).findById(id);
    }

    @Test
    void updateTask_shouldUpdateExistingTaskForUserAndSaveIt() {
        Long id = 1L;

        Task existingTask = new Task();
        existingTask.setTitle("Old title");
        existingTask.setDescription("Old description");
        existingTask.setStatus(TaskStatus.TODO);
        existingTask.setPriority(TaskPriority.LOW);
        existingTask.setDueDate(LocalDate.of(2026, 8, 30));
        existingTask.setUser(testUser);

        Task updatedTask = new Task();
        updatedTask.setTitle("Updated title");
        updatedTask.setDescription("Updated description");
        updatedTask.setStatus(TaskStatus.DONE);
        updatedTask.setPriority(TaskPriority.HIGH);
        updatedTask.setDueDate(LocalDate.of(2026, 9, 15));

        when(taskRepository.findByIdAndUser(id, testUser))
                .thenReturn(Optional.of(existingTask));
        when(taskRepository.saveAndFlush(existingTask))
                .thenReturn(existingTask);

        Task result = taskService.updateTask(
                id,
                updatedTask,
                testUser
        );

        assertEquals("Updated title", existingTask.getTitle());
        assertEquals("Updated description", existingTask.getDescription());
        assertEquals(TaskStatus.DONE, existingTask.getStatus());
        assertEquals(TaskPriority.HIGH, existingTask.getPriority());
        assertEquals(
                LocalDate.of(2026, 9, 15),
                existingTask.getDueDate()
        );

        assertSame(existingTask, result);

        verify(taskRepository).findByIdAndUser(id, testUser);
        verify(taskRepository).saveAndFlush(existingTask);
        verify(taskRepository, never()).findById(id);
    }

    @Test
    void updateTask_shouldThrowWhenTaskDoesNotBelongToUser() {
        Long id = 1L;

        Task updatedTask = new Task();
        updatedTask.setTitle("Unauthorized update");
        updatedTask.setStatus(TaskStatus.DONE);
        updatedTask.setPriority(TaskPriority.HIGH);

        when(taskRepository.findByIdAndUser(id, testUser))
                .thenReturn(Optional.empty());

        TaskNotFoundException exception = assertThrows(
                TaskNotFoundException.class,
                () -> taskService.updateTask(
                        id,
                        updatedTask,
                        testUser
                )
        );

        assertEquals(
                "Task with id " + id + " not found",
                exception.getMessage()
        );

        verify(taskRepository).findByIdAndUser(id, testUser);
        verify(taskRepository, never()).save(any(Task.class));
    }

    @Test
    void updateTask_shouldAdvanceOverdueCycleWhenDueDateChanges() {
        Long id = 3L;

        Task existingTask = new Task();
        existingTask.setId(id);
        existingTask.setTitle("Old overdue task");
        existingTask.setStatus(TaskStatus.TODO);
        existingTask.setDueDate(LocalDate.of(2026, 11, 1));
        existingTask.setUser(testUser);

        Task updatedTask = new Task();
        updatedTask.setTitle("Rescheduled overdue task");
        updatedTask.setStatus(TaskStatus.TODO);
        updatedTask.setDueDate(LocalDate.of(2026, 11, 2));

        when(taskRepository.findByIdAndUser(id, testUser))
                .thenReturn(Optional.of(existingTask));
        when(taskRepository.saveAndFlush(existingTask)).thenReturn(existingTask);

        taskService.updateTask(id, updatedTask, testUser);

        assertEquals(1L, existingTask.getOverdueCycleVersion());
    }

    @Test
    void updateTask_shouldRejectMissingExpectedVersion() {
        Task update = new Task();
        update.setTitle("Updated task");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> taskService.updateTask(1L, update, testUser, null)
        );

        assertEquals(
                "Task version is required when updating a task",
                exception.getMessage()
        );
        verifyNoInteractions(taskRepository, taskEventProducer);
    }

    @Test
    void updateTask_shouldRejectStaleExpectedVersion() {
        Task existingTask = new Task();
        existingTask.setId(1L);
        existingTask.setTitle("Current task");
        existingTask.setStatus(TaskStatus.TODO);
        existingTask.setUser(testUser);

        Task update = new Task();
        update.setTitle("Stale update");
        update.setStatus(TaskStatus.TODO);

        when(taskRepository.findByIdAndUser(1L, testUser))
                .thenReturn(Optional.of(existingTask));

        assertThrows(
                TaskVersionConflictException.class,
                () -> taskService.updateTask(1L, update, testUser, 1L)
        );

        verify(taskRepository).findByIdAndUser(1L, testUser);
        verify(taskRepository, never()).saveAndFlush(any(Task.class));
        verifyNoInteractions(taskEventProducer);
    }


    @Test
    void getTasksByDueDate_shouldReturnTasksBetweenDates() {
        LocalDate dueDateFrom = LocalDate.of(2026, 8, 1);
        LocalDate dueDateTo = LocalDate.of(2026, 8, 31);

        Task task1 = new Task();
        task1.setDueDate(LocalDate.of(2026, 8, 10));

        Task task2 = new Task();
        task2.setDueDate(LocalDate.of(2026, 8, 31));

        List<Task> tasks = List.of(task1, task2);

        when(taskRepository.findAllByUserAndDueDateBetween(
                testUser,
                dueDateFrom,
                dueDateTo
        )).thenReturn(tasks);

        List<Task> result = taskService.getTasksByDueDate(
                dueDateFrom,
                dueDateTo,
                testUser
        );

        assertEquals(tasks, result);

        verify(taskRepository).findAllByUserAndDueDateBetween(
                testUser,
                dueDateFrom,
                dueDateTo
        );
        verify(taskRepository, never())
                .findAllByUserAndDueDateGreaterThanEqual(any(), any());
        verify(taskRepository, never())
                .findAllByUserAndDueDateLessThanEqual(any(), any());
        verify(taskRepository, never()).findAllByUser(testUser);
    }

    @Test
    void getTasksByDueDate_shouldReturnTasksFromDate() {
        LocalDate dueDateFrom = LocalDate.of(2026, 8, 15);

        Task task = new Task();
        task.setDueDate(LocalDate.of(2026, 8, 20));

        List<Task> tasks = List.of(task);

        when(taskRepository.findAllByUserAndDueDateGreaterThanEqual(
                testUser,
                dueDateFrom
        )).thenReturn(tasks);

        List<Task> result = taskService.getTasksByDueDate(
                dueDateFrom,
                null,
                testUser
        );

        assertEquals(tasks, result);

        verify(taskRepository).findAllByUserAndDueDateGreaterThanEqual(
                testUser,
                dueDateFrom
        );
        verify(taskRepository, never())
                .findAllByUserAndDueDateBetween(any(), any(), any());
        verify(taskRepository, never())
                .findAllByUserAndDueDateLessThanEqual(any(), any());
        verify(taskRepository, never()).findAllByUser(testUser);
    }

    @Test
    void getTasksByDueDate_shouldReturnTasksUntilDate() {
        LocalDate dueDateTo = LocalDate.of(2026, 8, 31);

        Task task = new Task();
        task.setDueDate(LocalDate.of(2026, 8, 25));

        List<Task> tasks = List.of(task);

        when(taskRepository.findAllByUserAndDueDateLessThanEqual(
                testUser,
                dueDateTo
        )).thenReturn(tasks);

        List<Task> result = taskService.getTasksByDueDate(
                null,
                dueDateTo,
                testUser
        );

        assertEquals(tasks, result);

        verify(taskRepository).findAllByUserAndDueDateLessThanEqual(
                testUser,
                dueDateTo
        );
        verify(taskRepository, never())
                .findAllByUserAndDueDateBetween(any(), any(), any());
        verify(taskRepository, never())
                .findAllByUserAndDueDateGreaterThanEqual(any(), any());
        verify(taskRepository, never()).findAllByUser(testUser);
    }

    @Test
    void getTasksByDueDate_shouldReturnAllTasksWhenDatesAreNull() {
        Task task1 = new Task();
        Task task2 = new Task();

        List<Task> tasks = List.of(task1, task2);

        when(taskRepository.findAllByUser(testUser))
                .thenReturn(tasks);

        List<Task> result = taskService.getTasksByDueDate(
                null,
                null,
                testUser
        );

        assertEquals(tasks, result);

        verify(taskRepository).findAllByUser(testUser);
        verify(taskRepository, never())
                .findAllByUserAndDueDateBetween(any(), any(), any());
        verify(taskRepository, never())
                .findAllByUserAndDueDateGreaterThanEqual(any(), any());
        verify(taskRepository, never())
                .findAllByUserAndDueDateLessThanEqual(any(), any());
    }

}
