package com.jobhunt.tracking.user;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import com.jobhunt.contacts.ReferralProgress;
import com.jobhunt.sourcing.WorkMode;
import com.jobhunt.tracking.ApplicationStatus;
import com.jobhunt.tracking.store.ApplicationFilter;
import com.jobhunt.tracking.store.ApplicationStore;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The application tracker (CAP-7, CAP-15): the list with search and filters, one application with its history, and
 * the user's writes. Removed applications answer 404 everywhere.
 */
@RestController
class ApplicationsController {

	private final ApplicationService service;

	ApplicationsController(ApplicationService service) {
		this.service = service;
	}

	/**
	 * Shown applications matching every given filter, newest applied first, at most {@value ApplicationStore#MAX_LISTED}.
	 * An empty {@code status} value is ignored.
	 */
	@GetMapping("/api/tracking/applications")
	@ApiResponse(responseCode = "200", description = "The list")
	@ApiResponse(responseCode = "400", description = "An unknown status or work mode", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	TrackerApplications listApplications(
			@Parameter(description = "Found, case-insensitively, in the company, role, location or contact name") @RequestParam(
					required = false) String q,
			@Parameter(description = "Any of these statuses; repeat the parameter for several") @RequestParam(
					required = false) List<ApplicationStatus> status,
			@Parameter(description = "The company, compared case-insensitively") @RequestParam(
					required = false) String company,
			@RequestParam(required = false) WorkMode workMode,
			@Parameter(description = "Only applications with a contact email") @RequestParam(
					defaultValue = "false") boolean hasContactEmail,
			@Parameter(description = "Got reply: only applications with a reply recorded or in status Replied, newest reply first") @RequestParam(
					defaultValue = "false") boolean reply,
			@Parameter(description = "Referral state: requested (the posting has a candidate whose note or message was sent, or who connected) or referred (one referred the user)",
					schema = @Schema(type = "string", allowableValues = { "requested", "referred" })) @RequestParam(
							required = false) String referral) {
		return service.list(new ApplicationFilter(q, status == null ? null
				: status.stream().filter(Objects::nonNull).collect(Collectors.toSet()), company,
				workMode, hasContactEmail, reply), referralFilter(referral));
	}

	/** {@code requested} or {@code referred}; {@code null} for blank or absent; 400 for anything else. */
	static ReferralProgress referralFilter(String referral) {
		if (referral == null || referral.isBlank()) {
			return null;
		}
		return switch (referral.strip().toLowerCase(java.util.Locale.ROOT)) {
			case "requested" -> ReferralProgress.REQUESTED;
			case "referred" -> ReferralProgress.REFERRED;
			default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"Unknown referral state; use requested or referred.");
		};
	}

	/**
	 * Adds an application by hand. An explicit {@code postingId} is linked (409 when its slot is taken); otherwise a
	 * matching qualifying posting with no open application is linked, else none.
	 */
	@PostMapping("/api/tracking/applications")
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "201", description = "Added")
	@ApiResponse(responseCode = "400", description = "No company, role or status, a field too long or invalid, a future date, an unknown posting, or an unknown resume version",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The given postingId already has an open application; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	TrackerApplicationDetail addApplication(@RequestBody NewApplicationRequest request) {
		return service.add(request);
	}

	/**
	 * "Mark as applied" on a qualifying posting: an Applied application prefilled from the posting and its first
	 * contact, by portal, today, with the latest resume version if any. The posting moves to APPLIED.
	 */
	@PostMapping("/api/tracking/postings/{postingId}/applications")
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "201", description = "Added")
	@ApiResponse(responseCode = "404", description = "No such posting", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The posting is not qualifying, or already has an open application; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	TrackerApplicationDetail markPostingApplied(@PathVariable UUID postingId) {
		return service.markApplied(postingId);
	}

	/**
	 * "Open in Gmail" on a draft (AD-7), the single entry point: records an Applied application by email with the
	 * chosen resume, linked to the draft, and moves the posting to APPLIED, then returns the Gmail compose URL built
	 * from the posting's current contact email. Idempotent: while the draft's application is open, a second call
	 * returns it and a fresh URL, and writes nothing. Nothing is ever sent.
	 */
	@PostMapping("/api/tracking/applications/from-draft")
	@ApiResponse(responseCode = "200", description = "Recorded, or the draft's open application returned")
	@ApiResponse(responseCode = "400", description = "No draft, no resume version, or an unknown one", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such draft", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The posting has no contact email, or already has another open application; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	FromDraftResponse applyFromDraft(@RequestBody FromDraftRequest request) {
		return service.fromDraft(request);
	}

	/**
	 * "Undo applied" on an application sent from a draft, while it is Applied: appends a Withdrawn row noted "Undo
	 * applied". The draft can be sent again; the posting stays APPLIED.
	 */
	@PostMapping("/api/tracking/applications/{id}/undo-applied")
	@ApiResponse(responseCode = "200", description = "Undone")
	@ApiResponse(responseCode = "404", description = "No such application, or it was removed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Not sent from a draft, or no longer Applied; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	TrackerApplicationDetail undoApplied(@PathVariable UUID id) {
		return service.undoApplied(id);
	}

	/** One application with every field and its status history, newest first. */
	@GetMapping("/api/tracking/applications/{id}")
	@ApiResponse(responseCode = "200", description = "The application")
	@ApiResponse(responseCode = "404", description = "No such application, or it was removed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	TrackerApplicationDetail applicationDetail(@PathVariable UUID id) {
		return service.detail(id);
	}

	/** Moves the application to another status, appending it to the history. */
	@PutMapping("/api/tracking/applications/{id}/status")
	@ApiResponse(responseCode = "200", description = "Changed")
	@ApiResponse(responseCode = "400", description = "No status, or the current one", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such application, or it was removed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Reopening it would give its posting a second open application; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	TrackerApplicationDetail changeApplicationStatus(@PathVariable UUID id, @RequestBody StatusChangeRequest request) {
		return service.changeStatus(id, request);
	}

	/**
	 * "Mark replied": records when a reply came and who sent it, replacing any reply recorded before. From Applied,
	 * Referral requested, Referred or No response the application moves to Replied (a history row); from any other
	 * status only the reply is recorded.
	 */
	@PutMapping("/api/tracking/applications/{id}/reply")
	@ApiResponse(responseCode = "200", description = "Recorded")
	@ApiResponse(responseCode = "400", description = "No one named, a name over 200 characters, a future date, or a date before the date applied",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such application, or it was removed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Moving it back to Replied would give its posting a second open application; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	TrackerApplicationDetail markReplied(@PathVariable UUID id, @RequestBody ReplyRequest request) {
		return service.markReplied(id, request);
	}

	/** "Clear reply": removes the reply date and who replied; the status and history are left as they are. */
	@DeleteMapping("/api/tracking/applications/{id}/reply")
	@ApiResponse(responseCode = "200", description = "Cleared, or there was no reply")
	@ApiResponse(responseCode = "404", description = "No such application, or it was removed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	TrackerApplicationDetail clearReply(@PathVariable UUID id) {
		return service.clearReply(id);
	}

	/** Replaces the fields other than the status, the resume version included. */
	@PutMapping("/api/tracking/applications/{id}")
	@ApiResponse(responseCode = "200", description = "Edited")
	@ApiResponse(responseCode = "400", description = "No company or role, a field too long or invalid, a future date, or an unknown resume version",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such application, or it was removed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	TrackerApplicationDetail editApplication(@PathVariable UUID id, @RequestBody ApplicationEditRequest request) {
		return service.edit(id, request);
	}

	/** Removes the application: hidden from every view; its posting stays APPLIED. */
	@DeleteMapping("/api/tracking/applications/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@ApiResponse(responseCode = "204", description = "Removed")
	@ApiResponse(responseCode = "404", description = "No such application, or it was already removed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	void removeApplication(@PathVariable UUID id) {
		service.remove(id);
	}

	@ExceptionHandler(ApplicationInput.InvalidApplicationException.class)
	ProblemDetail invalid(ApplicationInput.InvalidApplicationException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

}
