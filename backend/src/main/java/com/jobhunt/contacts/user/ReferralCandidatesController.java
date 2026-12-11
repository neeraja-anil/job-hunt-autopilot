package com.jobhunt.contacts.user;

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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The user's writes to referral candidates (CAP-6, AD-18): the posting detail page reads them, with their drafts,
 * through {@code inbox} and writes them here. Every write answers 409 when the posting is neither qualifying nor
 * applied, and changes nothing. Nothing is sent and LinkedIn is never requested: the user pastes the note and message.
 */
@RestController
class ReferralCandidatesController {

	private final ReferralCandidateService service;

	ReferralCandidatesController(ReferralCandidateService service) {
		this.service = service;
	}

	/** Adds a person the user found, as PICKED; their connection note and message are drafted right after. */
	@PostMapping("/api/contacts/postings/{postingId}/referrals")
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "201", description = "Added")
	@ApiResponse(responseCode = "400", description = "No name, a field too long, or a profile link that is not an https:// linkedin.com link",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such posting", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The posting is neither qualifying nor applied; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	ReferralCandidateResponse addReferralCandidate(@PathVariable UUID postingId,
			@RequestBody ReferralCandidateRequest request) {
		return ReferralCandidateResponse.of(service.add(postingId, request));
	}

	/** Replaces a candidate's name, role, profile link and notes; the state is kept. */
	@PutMapping("/api/contacts/referrals/{candidateId}")
	@ApiResponse(responseCode = "200", description = "Edited")
	@ApiResponse(responseCode = "400", description = "No name, a field too long, or a profile link that is not an https:// linkedin.com link",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such candidate", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Its posting is neither qualifying nor applied; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	ReferralCandidateResponse editReferralCandidate(@PathVariable UUID candidateId,
			@RequestBody ReferralCandidateRequest request) {
		return ReferralCandidateResponse.of(service.edit(candidateId, request));
	}

	/** Sets the candidate's state, any state from any state, recording when. */
	@PutMapping("/api/contacts/referrals/{candidateId}/state")
	@ApiResponse(responseCode = "200", description = "Set")
	@ApiResponse(responseCode = "400", description = "No state, or an unknown one", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such candidate", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Its posting is neither qualifying nor applied; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	ReferralCandidateResponse setReferralState(@PathVariable UUID candidateId,
			@RequestBody ReferralStateRequest request) {
		return ReferralCandidateResponse.of(service.setState(candidateId, request));
	}

	/** Deletes a candidate; the user's edits of its note and message are cleared by the next retention run. */
	@DeleteMapping("/api/contacts/referrals/{candidateId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@ApiResponse(responseCode = "204", description = "Deleted")
	@ApiResponse(responseCode = "404", description = "No such candidate", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Its posting is neither qualifying nor applied; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	void deleteReferralCandidate(@PathVariable UUID candidateId) {
		service.delete(candidateId);
	}

	@ExceptionHandler(ContactInput.InvalidContactException.class)
	ProblemDetail invalid(ContactInput.InvalidContactException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

}
