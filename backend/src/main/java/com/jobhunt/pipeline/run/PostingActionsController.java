package com.jobhunt.pipeline.run;

import java.util.List;
import java.util.UUID;

import com.jobhunt.pipeline.RunTrigger;
import com.jobhunt.pipeline.Runs;
import com.jobhunt.sourcing.AttachOutcome;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.IntakeOutcome;
import com.jobhunt.sourcing.IntakeResult;
import com.jobhunt.sourcing.PastedPostingConflictException;
import com.jobhunt.sourcing.PastedPostingRejectedException;
import com.jobhunt.sourcing.PostingIntake;
import com.jobhunt.sourcing.PostingQueries;
import com.jobhunt.sourcing.PostingStages;
import com.jobhunt.sourcing.Stage;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The user's Dismiss and Restore of a posting, the morning view's two writes (AD-16, AD-18), and the user's paste of a
 * job and attach of a full description (CAP-11). They live in {@code pipeline} because Restore, paste and attach start
 * targeted Runs (AD-13), and they change postings only through {@code sourcing}'s APIs (AD-3). Each write is committed
 * before its Run is queued: if queuing fails, the answer is still 202, with no Run id, and the next full Run processes
 * the posting.
 */
@RestController
class PostingActionsController {

	private static final Logger log = LoggerFactory.getLogger(PostingActionsController.class);

	private final PostingStages stages;

	private final PostingQueries postings;

	private final PostingIntake intake;

	private final Runs runs;

	PostingActionsController(PostingStages stages, PostingQueries postings, PostingIntake intake, Runs runs) {
		this.stages = stages;
		this.postings = postings;
		this.intake = intake;
		this.runs = runs;
	}

	/**
	 * Dismisses a qualifying posting: {@code DROPPED(USER_DISMISSED)}, by compare-and-set against the stage the user
	 * saw. When the stage has moved on since, nothing changes and the answer is 409.
	 */
	@PostMapping("/api/postings/{id}/dismiss")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@ApiResponse(responseCode = "204", description = "Dismissed")
	@ApiResponse(responseCode = "400", description = "The seen stage is not a qualifying stage", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such posting", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The posting is no longer in the seen stage; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	void dismiss(@PathVariable UUID id, @Valid @RequestBody DismissRequest request) {
		if (!request.seen().qualifying()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
					"Only a qualifying posting can be dismissed, not one in " + request.seen() + ".");
		}
		if (stages.drop(id, request.seen(), DropReason.USER_DISMISSED)) {
			log.info("Posting {} dismissed from {}", id, request.seen());
			return;
		}
		Stage now = postings.stageOf(id).orElseThrow(() -> notFound(id));
		throw new ResponseStatusException(HttpStatus.CONFLICT, now == request.seen()
				? "The posting changed while dismissing; refresh and try again."
				: "The posting is now " + now + ", not " + request.seen() + "; refresh and try again.");
	}

	/**
	 * Restores a dropped posting: back to {@code NEW}, marked restored, then a targeted Run qualifies it whatever its
	 * score, reusing its stored score when it has one. The Run executes in the background. The Restore is committed
	 * before the Run is queued: if queuing fails, the answer is still 202, with no Run id, and the next full Run
	 * scores the posting (it is {@code NEW} and marked restored).
	 */
	@PostMapping("/api/postings/{id}/restore")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@ApiResponse(responseCode = "202",
			description = "Restored; the targeted Run that qualifies it is queued (no Run id when it could not be)")
	@ApiResponse(responseCode = "404", description = "No such posting", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The posting is not dropped; nothing changed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	RestoreStarted restore(@PathVariable UUID id) {
		if (!stages.restore(id)) {
			Stage now = postings.stageOf(id).orElseThrow(() -> notFound(id));
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Only a dropped posting can be restored; this one is " + now + ".");
		}
		return new RestoreStarted(startTargeted(id, RunTrigger.RESTORE));
	}

	/**
	 * Adds a job the user pasted: stored through the same dedupe and credit path as collected postings, exempt from the
	 * 24h rule; nothing is fetched, whatever the URL. When the paste left its posting {@code NEW} (a new posting, or a
	 * full description attached), a targeted Run scores it, finds its contacts and drafts it now.
	 */
	@PostMapping("/api/postings/intake")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@ApiResponse(responseCode = "202",
			description = "Stored or matched; the Run id names the targeted Run that processes it, when one started")
	@ApiResponse(responseCode = "400",
			description = "Title, company or description missing, or a field invalid (such as a URL that is not http(s))",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The same job was being added at the same time; try again",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	IntakeStarted paste(@RequestBody PasteRequest request) {
		IntakeResult result;
		try {
			result = intake.intake(request.pasted());
		}
		catch (PastedPostingRejectedException ex) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
		}
		catch (PastedPostingConflictException ex) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "The same job was being added at the same time. Try again.");
		}
		UUID run = result.runNeeded() ? startTargeted(result.postingId(), RunTrigger.PASTE) : null;
		return new IntakeStarted(result.outcome(), result.postingId(), run, result.stage(), result.dropReason());
	}

	/**
	 * Attaches the full description the user pasted to a preliminary posting: back to {@code NEW}, then a targeted Run
	 * scores it in full (it qualifies or is dropped by the full score), and goes on to contacts and the draft.
	 */
	@PostMapping("/api/postings/{id}/description")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@ApiResponse(responseCode = "202",
			description = "Attached; the targeted Run that scores it is queued (no Run id when it could not be)")
	@ApiResponse(responseCode = "400", description = "The description is blank or too long", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such posting", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409",
			description = "The posting has a description already, or is not PRELIM_SCORED; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	IntakeStarted attachDescription(@PathVariable UUID id, @RequestBody AttachDescriptionRequest request) {
		AttachOutcome outcome;
		try {
			outcome = intake.attachDescription(id, request.description());
		}
		catch (PastedPostingRejectedException ex) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
		}
		return switch (outcome) {
			case ATTACHED -> new IntakeStarted(IntakeOutcome.UPDATED, id, startTargeted(id, RunTrigger.ATTACH),
					Stage.NEW, null);
			case NOT_FOUND -> throw notFound(id);
			case HAS_DESCRIPTION -> throw new ResponseStatusException(HttpStatus.CONFLICT,
					"The posting has a description already.");
			case NOT_PRELIMINARY -> throw new ResponseStatusException(HttpStatus.CONFLICT,
					"Only a posting with a preliminary score takes a description; this one is "
							+ postings.stageOf(id).map(Stage::name).orElse("gone") + ".");
		};
	}

	/** Queues a targeted Run over one posting; {@code null} when it could not be (the next full Run processes it). */
	private UUID startTargeted(UUID postingId, RunTrigger trigger) {
		try {
			return runs.startTargeted(List.of(postingId), trigger);
		}
		catch (RuntimeException ex) {
			log.warn("Posting {}: its targeted Run ({}) could not be queued; the next full Run processes it", postingId,
					trigger, ex);
			return null;
		}
	}

	private static ResponseStatusException notFound(UUID id) {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "No posting with id " + id);
	}

}
