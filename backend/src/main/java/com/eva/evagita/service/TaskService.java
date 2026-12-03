package com.eva.evagita.service;

import com.eva.evagita.model.Task;
import com.eva.evagita.model.TaskStatus;
import com.eva.evagita.model.TaskPriority;
import com.eva.evagita.model.User;

import java.time.LocalDate;
import java.util.List;

public interface TaskService {

    Task createTask(Task task);

    List<Task> getAllTasks(User user);

    long countTasks(User user);

    long countTasksByStatus(TaskStatus status, User user);

    long countTasksByPriority(TaskPriority priority, User user);

    long countOverdueTasks(User user);

    List<Task> getTasksByProject(Long projectId, User user);


    List<Task> getTasksByStatus(TaskStatus status, User user);

    List<Task> getTasksByPriority(TaskPriority priority, User user);

    List<Task> getTasksByDueDate(
            LocalDate dueDateFrom,
            LocalDate dueDateTo,
            User user
    );

    List<Task> getTasksByFilters(
            TaskStatus status,
            TaskPriority priority,
            Long projectId,
            LocalDate dueDateFrom,
            LocalDate dueDateTo,
            User user
    );

    List<Task> searchTasks(String title, User user);

    List<Task> searchTasksByDescription(String description, User user);

    Task getTaskById(Long id, User user);

    Task updateTask(Long id, Task task, User user);

    Task updateTask(Long id, Task task, User user, Long expectedTaskVersion);
    List<com.eva.evagita.dto.TaskResponse> getDashboardPreview(User user);

    com.eva.evagita.model.Project getProjectForUser(Long projectId, User user);




    void deleteTask(Long id, User user);
}
