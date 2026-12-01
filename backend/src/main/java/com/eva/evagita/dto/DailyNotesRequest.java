package com.eva.evagita.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record DailyNotesRequest(
        @NotNull @Size(max = 4000) String todayNote,
        @NotNull @Size(max = 4000) String tomorrowNote,
        @NotNull @PositiveOrZero Long expectedVersion
) {}
