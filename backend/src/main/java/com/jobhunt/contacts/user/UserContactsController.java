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
 * The user's writes to hiring contacts (CAP-4, AD-18): the posting detail page reads contacts through {@code inbox}
 * and writes them here. Every write answers 409 when the posting is not qualifying, and changes nothing.
 */
@RestController
class UserContactsController {

	private final UserContactService service;

	UserContactsController(UserContactService service) {
		this.service = service;
	}

	/** Adds a contact the user found; clears the posting's "not found". */
	@PostMapping("/api/contacts/postings/{postingId}/contacts")
	@ResponseStatus(HttpStatus.CREATED)
	@ApiResponse(responseCode = "201", description = "Added")
	@ApiResponse(responseCode = "400", description = "No field given, a field too long, an invalid email, profile link or phone, or an email or"
					+ " phone the posting already has",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such posting", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The posting is not qualifying; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	ContactResponse add(@PathVariable UUID postingId, @RequestBody ContactRequest request) {
		return ContactResponse.of(service.add(postingId, request));
	}

	/** Replaces a contact's fields, whatever its origin; the origin is kept. */
	@PutMapping("/api/contacts/{contactId}")
	@ApiResponse(responseCode = "200", description = "Edited")
	@ApiResponse(responseCode = "400", description = "No field given, a field too long, an invalid email, profile link or phone, or an email or"
					+ " phone the posting already has",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such contact", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Its posting is not qualifying; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	ContactResponse edit(@PathVariable UUID contactId, @RequestBody ContactRequest request) {
		return ContactResponse.of(service.edit(contactId, request));
	}

	/** Deletes a contact, whatever its origin. */
	@DeleteMapping("/api/contacts/{contactId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@ApiResponse(responseCode = "204", description = "Deleted")
	@ApiResponse(responseCode = "404", description = "No such contact", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "Its posting is not qualifying; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	void delete(@PathVariable UUID contactId) {
		service.delete(contactId);
	}

	/** Marks that no contact could be found for the posting; only when it has none. */
	@PutMapping("/api/contacts/postings/{postingId}/not-found")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@ApiResponse(responseCode = "204", description = "Marked not found")
	@ApiResponse(responseCode = "404", description = "No such posting", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The posting is not qualifying, or has contacts; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	void markNotFound(@PathVariable UUID postingId) {
		service.markNotFound(postingId);
	}

	/** Undoes "not found". */
	@DeleteMapping("/api/contacts/postings/{postingId}/not-found")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@ApiResponse(responseCode = "204", description = "No longer marked not found")
	@ApiResponse(responseCode = "404", description = "No such posting", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The posting is not qualifying; nothing changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	void undoNotFound(@PathVariable UUID postingId) {
		service.undoNotFound(postingId);
	}

	@ExceptionHandler(ContactInput.InvalidContactException.class)
	ProblemDetail invalid(ContactInput.InvalidContactException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

}
