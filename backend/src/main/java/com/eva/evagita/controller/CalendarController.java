package com.eva.evagita.controller;

import com.eva.evagita.dto.CalendarResponse;
import com.eva.evagita.dto.TaskResponse;
import com.eva.evagita.model.User;
import com.eva.evagita.repository.UserRepository;
import com.eva.evagita.service.BusinessClock;
import com.eva.evagita.service.TaskService;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/calendar")
public class CalendarController {
    private final TaskService tasks; private final UserRepository users; private final BusinessClock clock;
    public CalendarController(TaskService tasks, UserRepository users, BusinessClock clock) { this.tasks=tasks; this.users=users; this.clock=clock; }
    @GetMapping
    public CalendarResponse get(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        if (to.isBefore(from) || from.plusDays(62).isBefore(to)) throw new IllegalArgumentException("Invalid calendar range");
        User user = users.findByUsername(org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getName()).orElseThrow();
        java.util.List<TaskResponse> result = tasks.getTasksByDueDate(from, to, user).stream().map(t -> { TaskResponse r=new TaskResponse(); r.setId(t.getId()); r.setTitle(t.getTitle()); r.setStatus(t.getStatus()); r.setPriority(t.getPriority()); r.setDueDate(t.getDueDate()); return r; }).toList();
        return new CalendarResponse(clock.currentDate(), from, to, result);
    }
}
