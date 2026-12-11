package com.jobhunt.tracking.user;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The tracker list.
 * @param applications the matching applications, newest applied first
 * @param companies every company with a shown application, for the company filter, sorted
 */
record TrackerApplications(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<TrackerApplication> applications,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Every company with a shown application, whatever the filters, sorted") List<String> companies) {
}
