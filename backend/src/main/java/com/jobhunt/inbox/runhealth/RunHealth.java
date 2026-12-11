package com.jobhunt.inbox.runhealth;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Run health for the home view (AD-22).
 * @param running whether a Run of either kind is executing now
 * @param lastRun the most recently started full Run; absent before the first one
 * @param zeroResultSources sources that fetched nothing on each of the last two finished full Runs, sorted
 * @param scoring the scoring engine in force now
 */
public record RunHealth(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean running,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "The latest full Run; absent before the first one") RunHealthRun lastRun,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> zeroResultSources,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) RunHealthScoring scoring) {
}
