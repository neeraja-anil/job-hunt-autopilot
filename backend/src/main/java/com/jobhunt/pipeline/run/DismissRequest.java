package com.jobhunt.pipeline.run;

import com.jobhunt.sourcing.Stage;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** @param seen the stage the user saw the posting in; Dismiss changes nothing if it has moved on since */
record DismissRequest(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
		description = "The qualifying stage the user saw: SCORED, PRELIM_SCORED, CONTACTS_READY or DRAFTED") @NotNull Stage seen) {
}
