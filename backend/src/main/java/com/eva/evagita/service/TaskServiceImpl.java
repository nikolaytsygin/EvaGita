package com.eva.evagita.service;

import com.eva.evagita.event.TaskEvent;
import com.eva.evagita.config.BusinessTimeProperties;
import com.eva.evagita.messaging.TaskEventProducer;
import com.eva.evagita.exception.TagNotFoundException;
import com.eva.evagita.exception.TaskNotFoundException;
import com.eva.evagita.exception.TaskVersionConflictException;
import com.eva.evagita.model.Project;
import com.eva.evagita.model.Tag;
import com.eva.evagita.model.Task;
import com.eva.evagita.model.TaskStatus;
import com.eva.evagita.model.TaskPriority;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.ProjectRepository;
import com.eva.evagita.repository.TagRepository;
import com.eva.evagita.repository.TaskRepository;
import com.eva.evagita.specification.TaskSpecification;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import jakarta.persistence.OptimisticLockException;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;
import java.util.List;
import com.eva.evagita.dto.TaskResponse;
import org.springframework.data.domain.PageRequest;

@Service
public class TaskServiceImpl implements TaskService {

    private final TaskRepository taskRepository;
    private final ProjectRepository projectRepository;
    private final TagRepository tagRepository;
    private final TaskEventProducer taskEventProducer;
    private final OutboxService outboxService;
    private final BusinessClock businessClock;

    @Autowired
    public TaskServiceImpl(
            TaskRepository taskRepository,
            ProjectRepository projectRepository,
            TagRepository tagRepository,
            TaskEventProducer taskEventProducer,
            BusinessClock businessClock,
            ObjectProvider<OutboxService> outboxService
    ) {
        this.taskRepository = taskRepository;
        this.projectRepository = projectRepository;
        this.tagRepository = tagRepository;
        this.taskEventProducer = taskEventProducer;
        this.businessClock = businessClock;
        this.outboxService = outboxService == null ? null : outboxService.getIfAvailable();
    }

    public TaskServiceImpl(
            TaskRepository taskRepository,
            ProjectRepository projectRepository,
            TagRepository tagRepository,
            TaskEventProducer taskEventProducer,
            BusinessClock businessClock
    ) {
        this(taskRepository, projectRepository, tagRepository, taskEventProducer,
                businessClock, null);
    }

    public TaskServiceImpl(TaskRepository taskRepository) {
        this.taskRepository = taskRepository;
        this.projectRepository = null;
        this.tagRepository = null;
        this.taskEventProducer = null;
        this.outboxService = null;
        this.businessClock = new BusinessClock(
                Clock.systemUTC(),
                new BusinessTimeProperties()
        );
    }

    @Override
    @Transactional
    public Task createTask(Task task) {
        validateTaskTitle(task);
        task.setVideoConferenceUrl(normalizeLink(task.getVideoConferenceUrl()));
        task.setFileUrl(normalizeLink(task.getFileUrl()));
        Task savedTask = taskRepository.save(task);

        publishAfterCommit(
                new TaskEvent(
                        com.eva.evagita.model.NotificationType.TASK_CREATED,
                        savedTask.getUser().getId(),
                        savedTask.getId(),
                        savedTask.getTitle()
                )
        );

        return savedTask;
    }

    @Override
    public List<Task> getAllTasks(User user) {
        return taskRepository.findAllByUser(user);
    }

    @Override
    public long countTasks(User user) {
        return taskRepository.countByUser(user);
    }

    @Override
    public long countTasksByStatus(TaskStatus status, User user) {
        return taskRepository.countByUserAndStatus(user, status);
    }

    @Override
    public long countTasksByPriority(TaskPriority priority, User user) {
        return taskRepository.countByUserAndPriority(user, priority);
    }

    @Override
    public long countOverdueTasks(User user) {
        return taskRepository.countByUserAndDueDateBeforeAndStatusNot(
                user,
                businessClock.currentDate(),
                TaskStatus.DONE
        );
    }

    @Override
    public List<TaskResponse> getDashboardPreview(User user) {
        return taskRepository.findDashboardPreview(user, PageRequest.of(0, 5))
                .stream().map(this::toResponse).toList();
    }


    private TaskResponse toResponse(Task task) {
        TaskResponse response = new TaskResponse();
        response.setId(task.getId()); response.setTitle(task.getTitle());
        response.setDescription(task.getDescription()); response.setStatus(task.getStatus());
        response.setVideoConferenceUrl(task.getVideoConferenceUrl());
        response.setFileUrl(task.getFileUrl());
        response.setPriority(task.getPriority()); response.setDueDate(task.getDueDate());
        response.setTaskVersion(task.getTaskVersion());
        return response;
    }

    @Override
    public List<Task> getTasksByProject(Long projectId, User user) {
        return taskRepository.findAllByUserAndProject_Id(user, projectId);
    }

    @Override
    public List<Task> getTasksByTag(Long tagId, User user) {
        return taskRepository.findAllByUserAndTags_Id(user, tagId);
    }

    @Override
    public List<Task> getTasksByStatus(TaskStatus status, User user) {
        return taskRepository.findAllByUserAndStatus(user, status);
    }

    @Override
    public List<Task> getTasksByPriority(TaskPriority priority, User user) {
        return taskRepository.findAllByUserAndPriority(user, priority);
    }

    @Override
    public List<Task> getTasksByDueDate(
            LocalDate dueDateFrom,
            LocalDate dueDateTo,
            User user
    ) {
        if (dueDateFrom != null && dueDateTo != null) {
            return taskRepository.findAllByUserAndDueDateBetween(
                    user,
                    dueDateFrom,
                    dueDateTo
            );
        }

        if (dueDateFrom != null) {
            return taskRepository.findAllByUserAndDueDateGreaterThanEqual(
                    user,
                    dueDateFrom
            );
        }

        if (dueDateTo != null) {
            return taskRepository.findAllByUserAndDueDateLessThanEqual(
                    user,
                    dueDateTo
            );
        }

        return taskRepository.findAllByUser(user);
    }

    @Override
    public List<Task> getTasksByFilters(
            TaskStatus status,
            TaskPriority priority,
            Long projectId,
            Long tagId,
            LocalDate dueDateFrom,
            LocalDate dueDateTo,
            User user
    ) {
        return taskRepository.findAll(
                TaskSpecification.byFilters(
                        status,
                        priority,
                        projectId,
                        tagId,
                        dueDateFrom,
                        dueDateTo,
                        user
                )
        );
    }

    @Override
    public List<Task> searchTasks(String title, User user) {
        return taskRepository.findAllByUserAndTitleContainingIgnoreCase(
                user,
                title
        );
    }

    @Override
    public List<Task> searchTasksByDescription(String description, User user) {
        if (description == null || description.isBlank()) {
            return List.of();
        }

        return taskRepository.findAllByUserAndDescriptionContainingIgnoreCase(
                user,
                description
        );
    }

    @Override
    public Task getTaskById(Long id, User user) {
        return taskRepository.findByIdAndUser(id, user)
                .orElseThrow(() -> new TaskNotFoundException(id));
    }

    @Override
    @Transactional
    public Task updateTask(Long id, Task task, User user) {
        return updateTask(id, task, user, task.getTaskVersion());
    }

    @Override
    @Transactional
    public Task updateTask(
            Long id,
            Task task,
            User user,
            Long expectedTaskVersion
    ) {
        if (expectedTaskVersion == null) {
            throw new IllegalArgumentException(
                    "Task version is required when updating a task"
            );
        }

        Task existingTask = getTaskById(id, user);

        if (existingTask.getTaskVersion() != expectedTaskVersion) {
            throw new TaskVersionConflictException(id);
        }

        validateTaskTitle(task);

        LocalDate previousDueDate = existingTask.getDueDate();
        TaskStatus previousStatus = existingTask.getStatus();

        existingTask.setTitle(task.getTitle());
        existingTask.setDescription(task.getDescription());
        // Missing/null optional fields from older clients preserve existing references; empty clears.
        if (task.getVideoConferenceUrl() != null) existingTask.setVideoConferenceUrl(normalizeLink(task.getVideoConferenceUrl()));
        if (task.getFileUrl() != null) existingTask.setFileUrl(normalizeLink(task.getFileUrl()));
        existingTask.setStatus(task.getStatus());
        existingTask.setPriority(task.getPriority());
        existingTask.setDueDate(task.getDueDate());
        existingTask.setProject(task.getProject());

        if (!Objects.equals(previousDueDate, existingTask.getDueDate())
                || (previousStatus != existingTask.getStatus()
                && (previousStatus == TaskStatus.DONE
                || existingTask.getStatus() == TaskStatus.DONE))) {
            existingTask.advanceOverdueCycle();
        }

        Task savedTask;
        try {
            savedTask = taskRepository.saveAndFlush(existingTask);
        } catch (org.springframework.dao.OptimisticLockingFailureException
                 | OptimisticLockException exception) {
            throw new TaskVersionConflictException(id);
        }

        publishAfterCommit(
                new TaskEvent(
                        savedTask.getStatus() == TaskStatus.DONE
                                ? com.eva.evagita.model.NotificationType.TASK_COMPLETED
                                : com.eva.evagita.model.NotificationType.TASK_UPDATED,
                        savedTask.getUser().getId(),
                        savedTask.getId(),
                        savedTask.getTitle()
                )
        );

        return savedTask;
    }

    private void publishAfterCommit(TaskEvent event) {
        if (outboxService != null) {
            outboxService.enqueue(event);
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            taskEventProducer.send(event);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        taskEventProducer.send(event);
                    }
                }
        );
    }

    @Override
    public void addTagToTask(Long taskId, Long tagId, User user) {
        Task task = getTaskById(taskId, user);

        Tag tag = tagRepository.findByIdAndUser(tagId, user)
                .orElseThrow(() ->
                        new TagNotFoundException(
                                "Tag not found with id: " + tagId
                        ));

        task.getTags().add(tag);
        taskRepository.save(task);
    }

    @Override
    public List<Tag> getTaskTags(Long taskId, User user) {
        Task task = getTaskById(taskId, user);

        return List.copyOf(task.getTags());
    }

    @Override
    public void removeTagFromTask(Long taskId, Long tagId, User user) {
        Task task = getTaskById(taskId, user);

        boolean removed = task.getTags()
                .removeIf(tag -> tag.getId().equals(tagId));

        if (!removed) {
            throw new TagNotFoundException(
                    "Tag with id " + tagId +
                    " is not attached to task " + taskId
            );
        }

        taskRepository.save(task);
    }

    @Override
    public void deleteTask(Long id, User user) {
        Task existingTask = getTaskById(id, user);
        taskRepository.delete(existingTask);
    }

    public Project getProjectForUser(Long projectId, User user) {
        if (projectId == null) {
            return null;
        }

        return projectRepository.findByIdAndUser(projectId, user)
                .orElseThrow(() ->
                        new IllegalArgumentException("Project not found"));
    }

    private void validateTaskTitle(Task task) {
        if (task.getTitle() == null || task.getTitle().isBlank()) {
            throw new IllegalArgumentException("Task title must not be empty");
        }
    }
    private static String normalizeLink(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
