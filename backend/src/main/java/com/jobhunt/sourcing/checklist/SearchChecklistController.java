package com.jobhunt.sourcing.checklist;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/sourcing/checklist")
class SearchChecklistController {

	private final SearchChecklistService checklist;

	SearchChecklistController(SearchChecklistService checklist) {
		this.checklist = checklist;
	}

	/** Today's LinkedIn and Naukri search links (IST date), created on the day's first view. */
	@GetMapping("/today")
	SearchChecklist today() {
		return checklist.today();
	}

	/** Ticks a link as opened ({@code true}) or clears the tick ({@code false}). */
	@PutMapping("/links/{id}/opened")
	SearchLinkView setOpened(@PathVariable UUID id, @Valid @RequestBody OpenedRequest request) {
		return checklist.setOpened(id, request.opened())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No search link with id " + id));
	}

}
