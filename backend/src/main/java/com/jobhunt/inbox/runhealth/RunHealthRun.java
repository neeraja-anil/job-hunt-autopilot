package com.jobhunt.inbox.runhealth;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.jobhunt.pipeline.RunKind;
import com.jobhunt.pipeline.RunStatus;
import com.jobhunt.pipeline.RunTrigger;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One Run, with its times in IST.
 * @param startedAt when the Run started, at the IST offset
 * @param finishedAt when it finished, at the IST offset; {@code null} while running
 * @param error why the Run failed, or {@code null}
 * @param sources the collection step's per-source results, by source name
 */
public record RunHealthRun(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) RunKind kind,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) RunTrigger trigger,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) RunStatus status,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-11-04T05:30:00+05:30") OffsetDateTime startedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" }, format = "date-time",
				description = "In IST; null while running") OffsetDateTime finishedAt,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
				description = "Why the Run failed; null otherwise") String error,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) int llmCalls,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long llmInputTokens,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long llmOutputTokens,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<RunHealthSource> sources) {
}
