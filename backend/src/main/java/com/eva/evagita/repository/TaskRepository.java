package com.eva.evagita.repository;

import com.eva.evagita.model.Task;
import com.eva.evagita.model.TaskStatus;
import com.eva.evagita.model.TaskPriority;
import com.eva.evagita.model.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TaskRepository extends JpaRepository<Task, Long>, JpaSpecificationExecutor<Task> {

    @EntityGraph(attributePaths = {"project"})
    List<Task> findAllByUser(User user);

    List<Task> findAllByUserAndProject_Id(User user, Long projectId);


    List<Task> findAllByUserAndStatus(User user, TaskStatus status);

    List<Task> findAllByUserAndPriority(User user, TaskPriority priority);

    List<Task> findAllByUserAndDueDateGreaterThanEqual(
            User user,
            LocalDate dueDateFrom
    );

    List<Task> findAllByUserAndDueDateLessThanEqual(
            User user,
            LocalDate dueDateTo
    );

    List<Task> findAllByUserAndDueDateBetween(
            User user,
            LocalDate dueDateFrom,
            LocalDate dueDateTo
    );

    List<Task> findAllByUserAndTitleContainingIgnoreCase(User user, String title);

    List<Task> findAllByUserAndDescriptionContainingIgnoreCase(User user, String description);

    Optional<Task> findByIdAndUser(Long id, User user);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Task t where t.id = :id")
    Optional<Task> findByIdForUpdate(@Param("id") Long id);

    @Override
    @EntityGraph(attributePaths = {"project"})
    List<Task> findAll(
            org.springframework.data.jpa.domain.Specification<Task> specification
    );

    long countByUser(User user);

    long countByUserAndStatus(User user, TaskStatus status);

    long countByUserAndPriority(User user, TaskPriority priority);

    long countByUserAndDueDateBeforeAndStatusNot(
            User user,
            LocalDate dueDate,
            TaskStatus status
    );

    @Query("""
            select t from Task t
            where t.user = :user and t.status <> com.eva.evagita.model.TaskStatus.DONE
            order by case when t.dueDate is null then 1 else 0 end,
                     t.dueDate asc, t.updatedAt desc
            """)
    List<Task> findDashboardPreview(@Param("user") User user,
                                    org.springframework.data.domain.Pageable pageable);


    @EntityGraph(attributePaths = {"project"})
    List<Task> findAllByDueDateBeforeAndStatusNot(
            LocalDate dueDate,
            TaskStatus status
    );
}
