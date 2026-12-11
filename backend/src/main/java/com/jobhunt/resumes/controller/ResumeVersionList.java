package com.jobhunt.resumes.controller;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/** Every stored resume version. */
record ResumeVersionList(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
		description = "Newest first") List<ResumeVersionView> versions) {
}
