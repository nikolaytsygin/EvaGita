package com.eva.evagita.dto;

import java.time.LocalDate;
import java.util.List;

public record CalendarResponse(
        LocalDate businessDate,
        LocalDate from,
        LocalDate to,
        List<TaskResponse> tasks
) {}
