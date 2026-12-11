package com.jobhunt.pipeline.run;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/** @param id the started Run's id */
record RunStarted(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id) {
}
