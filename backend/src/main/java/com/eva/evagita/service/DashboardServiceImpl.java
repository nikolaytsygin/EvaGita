package com.eva.evagita.service;

import com.eva.evagita.dto.DashboardResponse;
import com.eva.evagita.model.TaskPriority;
import com.eva.evagita.model.TaskStatus;
import com.eva.evagita.model.User;
import com.eva.evagita.model.Task;
import com.eva.evagita.dto.TaskResponse;
import org.springframework.data.domain.PageRequest;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

@Service
public class DashboardServiceImpl implements DashboardService {

    private final TaskService taskService;
    private final BusinessClock businessClock;

    @Autowired
    public DashboardServiceImpl(TaskService taskService, BusinessClock businessClock) {
        this.taskService = taskService;
        this.businessClock = businessClock;
    }

    public DashboardServiceImpl(TaskService taskService) {
        this(taskService, new BusinessClock(java.time.Clock.systemUTC(), new com.eva.evagita.config.BusinessTimeProperties()));
    }

    @Override
    public DashboardResponse getDashboard(User user) {
        DashboardResponse response = new DashboardResponse();

        response.setTotalTasks(
                taskService.countTasks(user)
        );

        response.setTodoTasks(
                taskService.countTasksByStatus(
                        TaskStatus.TODO,
                        user
                )
        );

        response.setInProgressTasks(
                taskService.countTasksByStatus(
                        TaskStatus.IN_PROGRESS,
                        user
                )
        );

        response.setDoneTasks(
                taskService.countTasksByStatus(
                        TaskStatus.DONE,
                        user
                )
        );

        response.setLowPriorityTasks(
                taskService.countTasksByPriority(
                        TaskPriority.LOW,
                        user
                )
        );

        response.setMediumPriorityTasks(
                taskService.countTasksByPriority(
                        TaskPriority.MEDIUM,
                        user
                )
        );

        response.setHighPriorityTasks(
                taskService.countTasksByPriority(
                        TaskPriority.HIGH,
                        user
                )
        );

        response.setOverdueTasks(
                taskService.countOverdueTasks(user)
        );
        response.setBusinessDate(businessClock.currentDate());
        response.setTaskPreview(taskService.getDashboardPreview(user));

        return response;
    }
}
