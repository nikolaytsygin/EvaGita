package com.eva.evagita.service;

import com.eva.evagita.dto.TaskRequest;
import com.eva.evagita.dto.TaskStatusRequest;
import com.eva.evagita.exception.TaskNotFoundException;
import com.eva.evagita.model.*;
import com.eva.evagita.repository.TaskRepository;
import com.eva.evagita.repository.UserRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.time.*;
import java.util.*;

/** A task grant never confers project or account access. */
@Service
@Transactional
public class TaskSharingService {
    private final JdbcTemplate jdbc;
    private final TaskRepository tasks;
    private final UserRepository users;
    private final TaskService taskService;
    private final Clock clock;
    private final EmailOutbox mail;
    private final EmailVerificationRateLimiter rate;

    public TaskSharingService(JdbcTemplate jdbc, TaskRepository tasks, UserRepository users,
                              TaskService taskService, Clock clock, EmailOutbox mail, EmailVerificationRateLimiter rate) {
        this.jdbc=jdbc; this.tasks=tasks; this.users=users; this.taskService=taskService; this.clock=clock; this.mail=mail; this.rate=rate;
    }

    public record Invitation(UUID id, long taskId, String taskTitle, String ownerName,
                             String email, String state, Instant expiresAt) {}
    public record SharedTask(long id, String title, String description, TaskStatus status,
                             TaskPriority priority, LocalDate dueDate, String videoConferenceUrl,
                             String fileUrl, long taskVersion, String ownerName, String descriptionDocument, String locationUrl) {}

    public Task create(Task task, TaskRequest request) {
        Task saved=taskService.createTask(task);
        for (String email:request.getParticipantEmails()) invite(saved.getId(),email,task.getUser());
        return saved;
    }

    public List<Invitation> participants(long taskId, User actor) {
        ownerTask(taskId,actor);
        return invitations("t.id = ?",taskId);
    }

    public void invite(long taskId, String address, User actor) {
        Task task=ownerTask(taskId,actor); // same lock serializes invite/revoke/status with deletion
        String email=address.strip().toLowerCase(Locale.ROOT);
        if(email.equalsIgnoreCase(actor.getEmail())) throw new IllegalArgumentException("Нельзя пригласить себя");
        Integer count=jdbc.queryForObject("SELECT count(*) FROM task_invitations WHERE task_id=?",Integer.class,taskId);
        if(count!=null && count>=20 && jdbc.queryForObject("SELECT count(*) FROM task_invitations WHERE task_id=? AND email=?",Integer.class,taskId,email)==0)
            throw new IllegalArgumentException("Не более 20 приглашений на задачу");
        // Never disclose whether an address exists or is verified. Ineligible addresses get an inert request.
        rate.acquire("task-invite-owner:"+actor.getId(),20);
        rate.acquire("task-invite-address:"+EmailVerificationRateLimiter.digest(email),3);
        Long recipient=users.findByEmail(email).filter(User::isEmailVerified).map(User::getId).orElse(null);
        Instant now=clock.instant();
        UUID invitationId=UUID.randomUUID();
        int changed=jdbc.update("""
            INSERT INTO task_invitations(id,task_id,email,invited_user_id,state,created_at,expires_at)
            VALUES (?,?,?,?,'PENDING',?,?)
            ON CONFLICT(task_id,email) DO UPDATE SET
              id=EXCLUDED.id, invited_user_id=EXCLUDED.invited_user_id, state='PENDING',
              created_at=EXCLUDED.created_at, expires_at=EXCLUDED.expires_at, delivery_digest=NULL
            WHERE task_invitations.state <> 'ACCEPTED'
            """,invitationId,task.getId(),email,recipient,at(now),at(now.plus(Duration.ofDays(7))));
        if(changed==1 && recipient!=null) mail.sendInvitation(invitationId,email);
    }

    public List<Invitation> inbox(User actor) {
        if(!actor.isEmailVerified()) return List.of();
        return invitations("i.invited_user_id = ? AND i.email = ? AND i.state = 'PENDING' AND i.expires_at > ?",
                actor.getId(),actor.getEmail().toLowerCase(Locale.ROOT),at(clock.instant()));
    }

    public void respond(UUID id, boolean accept, User actor) {
        long taskId=invitationTask(id);
        tasks.findByIdForUpdate(taskId).orElseThrow(()->new TaskNotFoundException(taskId));
        if(!actor.isEmailVerified()) throw missing();
        List<String> states=jdbc.queryForList("""
            SELECT state FROM task_invitations WHERE id=? AND invited_user_id=? AND email=?
            """,String.class,id,actor.getId(),actor.getEmail().toLowerCase(Locale.ROOT));
        if(states.isEmpty()) throw missing();
        String target=accept?"ACCEPTED":"DECLINED";
        if(states.getFirst().equals(target)) return;
        int changed=jdbc.update("""
            UPDATE task_invitations SET state=? WHERE id=? AND state='PENDING' AND expires_at>?
            """,target,id,at(clock.instant()));
        if(changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"Приглашение истекло или отозвано");
    }

    public void revoke(long taskId, UUID id, User actor, boolean notify) {
        ownerTask(taskId,actor);
        List<String> states=jdbc.queryForList("SELECT state FROM task_invitations WHERE id=? AND task_id=?",String.class,id,taskId);
        if(states.isEmpty()) throw missing();
        if(!List.of("PENDING","ACCEPTED").contains(states.getFirst())) return;
        jdbc.update("UPDATE task_invitations SET state='REVOKED',delivery_digest=NULL WHERE id=? AND task_id=?",id,taskId);
        if(notify) mail.sendRevocation(id);
    }

    public List<SharedTask> shared(User actor) {
        return jdbc.query("""
            SELECT t.*,u.username AS owner_name FROM tasks t JOIN users u ON u.id=t.user_id
            WHERE EXISTS (SELECT 1 FROM task_invitations i WHERE i.task_id=t.id AND i.invited_user_id=? AND i.state='ACCEPTED')
            ORDER BY t.due_date ASC NULLS LAST,t.updated_at DESC,t.id
            """,(rs,n)->new SharedTask(rs.getLong("id"),rs.getString("title"),rs.getString("description"),
                TaskStatus.valueOf(rs.getString("status")),TaskPriority.valueOf(rs.getString("priority")),
                rs.getObject("due_date",LocalDate.class),rs.getString("video_conference_url"),rs.getString("file_url"),
                rs.getLong("task_version"),rs.getString("owner_name"),rs.getString("description_document"),rs.getString("location_url")),actor.getId());
    }

    public void status(long taskId, TaskStatusRequest request, User actor) {
        Task task=tasks.findByIdForUpdate(taskId).orElseThrow(()->new TaskNotFoundException(taskId));
        boolean owner=Objects.equals(task.getUser().getId(),actor.getId());
        if(!owner && jdbc.queryForObject("SELECT count(*) FROM task_invitations WHERE task_id=? AND invited_user_id=? AND state='ACCEPTED'",
                Integer.class,taskId,actor.getId())!=1) throw missing();
        // Copy immutable-to-participant fields; reuse normal version/overdue/outbox rules.
        Task patch=new Task();
        patch.setTitle(task.getTitle()); patch.setDescription(task.getDescription());
        patch.setPriority(task.getPriority()); patch.setDueDate(task.getDueDate()); patch.setProject(task.getProject());
        patch.setStatus(request.status());
        taskService.updateTask(taskId,patch,task.getUser(),request.taskVersion());
    }

    private Task ownerTask(long id, User actor) {
        Task task=tasks.findByIdForUpdate(id).orElseThrow(()->new TaskNotFoundException(id));
        if(!Objects.equals(task.getUser().getId(),actor.getId())) throw new TaskNotFoundException(id);
        return task;
    }
    private long invitationTask(UUID id) {
        List<Long> ids=jdbc.queryForList("SELECT task_id FROM task_invitations WHERE id=?",Long.class,id);
        if(ids.isEmpty()) throw missing();
        return ids.getFirst();
    }
    private List<Invitation> invitations(String condition,Object... args) {
        return jdbc.query("""
            SELECT i.*,t.title,u.username FROM task_invitations i JOIN tasks t ON t.id=i.task_id
            JOIN users u ON u.id=t.user_id WHERE
            """+condition+" ORDER BY i.created_at,i.id",(rs,n)->new Invitation(rs.getObject("id",UUID.class),
            rs.getLong("task_id"),rs.getString("title"),rs.getString("username"),rs.getString("email"),
            rs.getString("state").equals("PENDING") && !rs.getObject("expires_at",OffsetDateTime.class).toInstant().isAfter(clock.instant())
                ? "EXPIRED" : rs.getString("state"),rs.getObject("expires_at",OffsetDateTime.class).toInstant()),args);
    }
    private static OffsetDateTime at(Instant instant){return instant.atOffset(ZoneOffset.UTC);}
    private static ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Приглашение или задача недоступны");}
}
