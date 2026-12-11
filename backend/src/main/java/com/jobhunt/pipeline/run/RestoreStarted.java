package com.jobhunt.pipeline.run;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * @param id the targeted Run that will qualify the restored posting; {@code null} when it could not be queued, in which
 * case the next full Run scores the posting
 */
record RestoreStarted(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, types = { "string", "null" },
		format = "uuid",
		description = "The targeted Run that qualifies the posting; null when it could not be queued (the next full Run scores it)") UUID id) {
}
