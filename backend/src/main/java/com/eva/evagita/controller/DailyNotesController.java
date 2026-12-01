package com.eva.evagita.controller;

import com.eva.evagita.dto.DailyNotesRequest;
import com.eva.evagita.dto.DailyNotesResponse;
import com.eva.evagita.service.DailyNotesService;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/daily-notes")
public class DailyNotesController {
    private final DailyNotesService service;

    public DailyNotesController(DailyNotesService service) {
        this.service = service;
    }

    @GetMapping
    public DailyNotesResponse get(Principal principal) {
        return service.access(principal.getName(), null);
    }

    @PutMapping
    public DailyNotesResponse put(Principal principal, @Valid @RequestBody DailyNotesRequest request) {
        return service.access(principal.getName(), request);
    }
}
