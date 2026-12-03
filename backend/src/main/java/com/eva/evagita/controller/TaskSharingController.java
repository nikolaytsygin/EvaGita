package com.eva.evagita.controller;

import com.eva.evagita.dto.TaskInvitationRequest;
import com.eva.evagita.dto.TaskStatusRequest;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.service.TaskSharingService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import java.util.*;

@RestController
@RequestMapping("/api/task-sharing")
public class TaskSharingController {
    private final TaskSharingService sharing;
    private final UserRepository users;
    public TaskSharingController(TaskSharingService sharing,UserRepository users){this.sharing=sharing;this.users=users;}
    private User actor(Authentication auth){return users.findByUsername(auth.getName()).orElseThrow();}

    @GetMapping("/invitations")
    public List<TaskSharingService.Invitation> inbox(Authentication auth){return sharing.inbox(actor(auth));}
    @GetMapping("/tasks")
    public List<TaskSharingService.SharedTask> shared(Authentication auth){return sharing.shared(actor(auth));}
    @GetMapping("/tasks/{taskId}/participants")
    public List<TaskSharingService.Invitation> participants(@PathVariable long taskId,Authentication auth){return sharing.participants(taskId,actor(auth));}
    @PostMapping("/tasks/{taskId}/invitations") @ResponseStatus(HttpStatus.ACCEPTED)
    public void invite(@PathVariable long taskId,@Valid @RequestBody TaskInvitationRequest request,Authentication auth){sharing.invite(taskId,request.email(),actor(auth));}
    @PostMapping("/invitations/{id}/accept") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void accept(@PathVariable UUID id,Authentication auth){sharing.respond(id,true,actor(auth));}
    @PostMapping("/invitations/{id}/decline") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@PathVariable UUID id,Authentication auth){sharing.respond(id,false,actor(auth));}
    @DeleteMapping("/tasks/{taskId}/participants/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable long taskId,@PathVariable UUID id,@RequestParam(defaultValue="false") boolean notify,Authentication auth){sharing.revoke(taskId,id,actor(auth),notify);}
    @PatchMapping("/tasks/{taskId}/status") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void status(@PathVariable long taskId,@Valid @RequestBody TaskStatusRequest request,Authentication auth){sharing.status(taskId,request,actor(auth));}
}
