package com.jobhunt.inbox.postings;

import java.util.Arrays;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The morning view's postings, read through {@code inbox} (AD-18). Query-only: Dismiss and Restore are posted to
 * {@code pipeline}.
 */
@RestController
class InboxPostingsController {

	private final InboxPostingsService service;

	InboxPostingsController(InboxPostingsService service) {
		this.service = service;
	}

	/**
	 * One list, sorted by score (highest first), then newest first seen, the first 200: {@code today} (qualifying, or
	 * restored and waiting to be scored, first seen in the last 24 hours), {@code week} (the same, last 7 days), {@code below} ({@code DROPPED(BELOW_THRESHOLD)}, last 7
	 * days) or {@code dismissed} ({@code DROPPED(USER_DISMISSED)}, last 7 days).
	 */
	@GetMapping("/api/inbox/postings")
	@ApiResponse(responseCode = "200", description = "The list")
	@ApiResponse(responseCode = "400", description = "Unknown view", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	InboxPostings list(@Parameter(schema = @Schema(type = "string",
			allowableValues = { "today", "week", "below", "dismissed" },
			defaultValue = "today")) @RequestParam(defaultValue = "today") String view) {
		InboxView parsed = InboxView.parse(view)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown view; use one of "
					+ Arrays.stream(InboxView.values()).map(InboxView::param).toList() + "."));
		return service.list(parsed);
	}

	/**
	 * Every stored posting, in any stage, newest first seen first, the first 200, with the total matched (CAP-19). Each
	 * filter is optional: {@code q} in the title, company or location (case-insensitive); {@code source} a source name
	 * ({@code alerts} covers the LinkedIn, Indeed and Naukri alert sources); {@code status} one of {@code qualified},
	 * {@code below}, {@code too-old}, {@code excluded}, {@code dismissed}, {@code applied}, {@code processing};
	 * {@code run} (with {@code source}) that source's postings first stored during that Run.
	 */
	@GetMapping("/api/inbox/postings/all")
	@ApiResponse(responseCode = "200", description = "The postings")
	@ApiResponse(responseCode = "400", description = "Unknown status, or a run without a source", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such Run", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	AllPostings all(@RequestParam(required = false) String q, @RequestParam(required = false) String source,
			@Parameter(schema = @Schema(type = "string", allowableValues = { "qualified", "below", "too-old",
					"excluded", "dismissed", "applied", "processing" })) @RequestParam(required = false) String status,
			@RequestParam(required = false) UUID run) {
		AllJobsStatus parsed = blank(status) ? null : AllJobsStatus.parse(status)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown status; use one of "
					+ Arrays.stream(AllJobsStatus.values()).map(AllJobsStatus::param).toList() + "."));
		String sourceName = blank(source) ? null : source.strip();
		if (run != null && sourceName == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A run filter needs a source.");
		}
		return service.all(blank(q) ? null : q, sourceName, parsed, run)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No Run with id " + run));
	}

	private static boolean blank(String value) {
		return value == null || value.isBlank();
	}

	/** One posting with its credits, score, insights and description, in any stage. */
	@GetMapping("/api/inbox/postings/{id}")
	@ApiResponse(responseCode = "200", description = "The posting")
	@ApiResponse(responseCode = "404", description = "No such posting", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	InboxPostingDetail detail(@PathVariable UUID id) {
		return service.detail(id)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No posting with id " + id));
	}

}
