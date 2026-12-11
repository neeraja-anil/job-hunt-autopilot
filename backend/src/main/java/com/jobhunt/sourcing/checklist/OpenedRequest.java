package com.jobhunt.sourcing.checklist;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** @param opened {@code true} ticks the link as opened, {@code false} clears the tick */
public record OpenedRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NotNull Boolean opened) {
}
