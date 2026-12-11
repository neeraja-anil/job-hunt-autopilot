package com.jobhunt.pipeline.run;

import com.jobhunt.pipeline.RunTrigger;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class RunController {

	private final RunExecutor runs;

	RunController(RunExecutor runs) {
		this.runs = runs;
	}

	/** Starts a full Run now ("Run now"). It runs in the background; run health shows its progress and result. */
	@PostMapping("/api/runs")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@ApiResponse(responseCode = "202", description = "The full Run started")
	@ApiResponse(responseCode = "409", description = "A Run is already active; nothing started",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	RunStarted startFullRun() {
		return runs.startFull(RunTrigger.MANUAL)
			.map(RunStarted::new)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "A Run is already active."));
	}

}
