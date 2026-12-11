package com.jobhunt.drafting.referral;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * A referral candidate's connection note and follow-up message (CAP-6). They are drafted when the candidate is added
 * and read through the posting detail ({@code inbox}); here the user drafts them again, edits or resets them. Nothing
 * is sent: the user copies them into LinkedIn.
 */
@RestController
class ReferralDraftsController {

	private final ReferralDraftEdits edits;

	ReferralDraftsController(ReferralDraftEdits edits) {
		this.edits = edits;
	}

	/** Drafts the note and message again from the posting and profile as they are now; the user's edits are dropped. */
	@PostMapping("/api/drafting/referrals/{candidateId}/draft")
	@ApiResponse(responseCode = "200", description = "Drafted")
	@ApiResponse(responseCode = "404", description = "No such candidate", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Its posting is neither qualifying nor applied; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "422", description = "The draft failed its checks; nothing changed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	ReferralDraftView draftReferral(@PathVariable UUID candidateId) {
		return edits.regenerate(candidateId);
	}

	/** Saves the user's note and message; the generated ones are kept. */
	@PutMapping("/api/drafting/referrals/{candidateId}/draft")
	@ApiResponse(responseCode = "200", description = "Saved")
	@ApiResponse(responseCode = "400", description = "A blank note or message, a note longer than 199 characters, or a message too long",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such candidate, or it has no draft", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Its posting is neither qualifying nor applied; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	ReferralDraftView editReferralDraft(@PathVariable UUID candidateId, @RequestBody ReferralDraftEditRequest request) {
		return edits.save(candidateId, request);
	}

	/** Drops the user's edits: the generated note and message are used again. */
	@DeleteMapping("/api/drafting/referrals/{candidateId}/draft/edits")
	@ApiResponse(responseCode = "200", description = "Reset")
	@ApiResponse(responseCode = "404", description = "No such candidate, or it has no draft", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Its posting is neither qualifying nor applied; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	ReferralDraftView resetReferralDraft(@PathVariable UUID candidateId) {
		return edits.reset(candidateId);
	}

	@ExceptionHandler(ReferralDraftEdits.InvalidReferralDraftException.class)
	ProblemDetail invalid(ReferralDraftEdits.InvalidReferralDraftException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

	@ExceptionHandler(ReferralDrafter.ReferralDraftFailedException.class)
	ProblemDetail failed(ReferralDrafter.ReferralDraftFailedException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage());
	}

}
