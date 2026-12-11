package com.jobhunt.sourcing.checklist;

import java.time.LocalDate;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * @param istDate the IST date this checklist belongs to
 * @param links the day's links: per site, remote first, then each on-site/hybrid location
 */
public record SearchChecklist(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDate istDate,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<SearchLinkView> links) {
}
