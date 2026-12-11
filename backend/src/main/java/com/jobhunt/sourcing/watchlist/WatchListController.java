package com.jobhunt.sourcing.watchlist;

import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The watch list (CAP-12, AD-19): every user write to it goes through here. Boards found in pasted links and
 * name-guess proposals are added by {@code sourcing} itself.
 */
@RestController
@RequestMapping("/api/sourcing/watchlist")
class WatchListController {

	private final WatchListService watchList;

	WatchListController(WatchListService watchList) {
		this.watchList = watchList;
	}

	/** The active boards and the proposals. */
	@GetMapping
	WatchListResponse listWatchList() {
		return WatchListResponse.of(watchList.list());
	}

	/**
	 * Adds a board by its link, or its ATS and token. The board is fetched once to check it exists. A removed,
	 * rejected or proposed board becomes active again, and its next fetch is a baseline.
	 */
	@PostMapping
	@ApiResponse(responseCode = "201", description = "Added, or made active again")
	@ApiResponse(responseCode = "200", description = "Already active; nothing changed")
	@ApiResponse(responseCode = "400",
			description = "No link and no ATS and token, a link that is not a board, a bad token, or a board that does"
					+ " not exist or cannot be read; nothing stored",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The company is excluded in the profile; nothing stored",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<WatchListEntry> addToWatchList(@RequestBody AddBoardRequest request) {
		WatchListService.Added added = watchList.add(request);
		return ResponseEntity.status(added.changed() ? HttpStatus.CREATED : HttpStatus.OK)
			.body(WatchListEntry.of(added.entry()));
	}

	/** Removes an active board: no longer fetched, and never added automatically again. */
	@DeleteMapping("/{id}")
	@ApiResponse(responseCode = "200", description = "Removed")
	@ApiResponse(responseCode = "404", description = "No such entry", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The board is not active; nothing changed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	WatchListEntry removeFromWatchList(@PathVariable UUID id) {
		return WatchListEntry.of(watchList.remove(id));
	}

	/** Confirms a proposal: the board becomes active, and its first fetch is a baseline. */
	@PostMapping("/{id}/confirm")
	@ApiResponse(responseCode = "200", description = "Confirmed")
	@ApiResponse(responseCode = "404", description = "No such entry", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Not a proposal, or the company is excluded; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	WatchListEntry confirmProposal(@PathVariable UUID id) {
		return WatchListEntry.of(watchList.confirm(id));
	}

	/** Rejects a proposal: it is never proposed again. */
	@PostMapping("/{id}/reject")
	@ApiResponse(responseCode = "200", description = "Rejected")
	@ApiResponse(responseCode = "404", description = "No such entry", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Not a proposal; nothing changed", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	WatchListEntry rejectProposal(@PathVariable UUID id) {
		return WatchListEntry.of(watchList.reject(id));
	}

	@ExceptionHandler(WatchListException.class)
	ProblemDetail refused(WatchListException ex) {
		HttpStatus status = switch (ex.reason()) {
			case INVALID -> HttpStatus.BAD_REQUEST;
			case NOT_FOUND -> HttpStatus.NOT_FOUND;
			case CONFLICT -> HttpStatus.CONFLICT;
		};
		return ProblemDetail.forStatusAndDetail(status, ex.getMessage());
	}

}
