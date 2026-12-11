package com.jobhunt.platform.status;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * @param profile the active Spring profile(s), comma-separated, or {@code default}
 * @param database whether the database answered a validity check
 */
public record PlatformStatus(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, example = "local") String profile,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) ComponentStatus database) {
}
