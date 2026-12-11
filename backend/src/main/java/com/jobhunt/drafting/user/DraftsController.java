package com.jobhunt.drafting.user;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The user's edits of an application email draft (CAP-5). The draft is read through the posting detail
 * ({@code inbox}); sending is "Open in Gmail", recorded by {@code tracking}'s from-draft entry point.
 */
@RestController
class DraftsController {

	private final DraftEdits edits;

	DraftsController(DraftEdits edits) {
		this.edits = edits;
	}

	/** Saves the user's subject and body; compose uses them from now on. The generated text is kept. */
	@PutMapping("/api/drafting/drafts/{id}")
	@ApiResponse(responseCode = "200", description = "Saved")
	@ApiResponse(responseCode = "400", description = "A blank or too long subject or body, or a subject of more than one line",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such draft", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The draft was sent (it has an open application); undo applied first",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	DraftView editDraft(@PathVariable UUID id, @RequestBody DraftEditRequest request) {
		return edits.save(id, request);
	}

	/** Drops the user's edits: compose uses the generated subject and body again. */
	@DeleteMapping("/api/drafting/drafts/{id}/edits")
	@ApiResponse(responseCode = "200", description = "Reset")
	@ApiResponse(responseCode = "404", description = "No such draft", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The draft was sent (it has an open application); undo applied first",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	DraftView resetDraft(@PathVariable UUID id) {
		return edits.reset(id);
	}

	@ExceptionHandler(DraftEdits.InvalidDraftException.class)
	ProblemDetail invalid(DraftEdits.InvalidDraftException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

}
