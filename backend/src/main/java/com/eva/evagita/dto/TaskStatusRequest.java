package com.eva.evagita.dto;

import com.eva.evagita.model.TaskStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record TaskStatusRequest(@NotNull TaskStatus status, @NotNull @PositiveOrZero Long taskVersion) {}
