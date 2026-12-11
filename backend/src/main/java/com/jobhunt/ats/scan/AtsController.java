package com.jobhunt.ats.scan;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

import com.jobhunt.resumes.ResumeTextUnavailableException;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * A posting's ATS match and the ATS scanner (CAP-18). Read-only: nothing is stored, the resume is never changed, and a
 * pasted description is never logged.
 */
@RestController
class AtsController {

	private static final Logger log = LoggerFactory.getLogger(AtsController.class);

	/** Lenient like Spring's own: an unknown property is ignored. */
	private static final JsonMapper JSON = JsonMapper.builder()
		.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
		.build();

	private final AtsScanService scans;

	AtsController(AtsScanService scans) {
		this.scans = scans;
	}

	/**
	 * How a resume version reads to an ATS for this posting: the weighted match over the vocabulary's keywords the
	 * description mentions, each found in the resume PDF's extracted text or missing. A posting with no description, no
	 * resume uploaded, a description naming no known keyword, or a PDF with no text gives a state and no score.
	 */
	@GetMapping("/api/ats/postings/{postingId}")
	@ApiResponse(responseCode = "200", description = "The match, or why there is none")
	@ApiResponse(responseCode = "404", description = "No such posting, or no such resume version", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "500", description = "The resume version's stored file is missing or changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	AtsPostingMatch postingMatch(@PathVariable UUID postingId,
			@Parameter(description = "The resume version's SHA-256; the latest version when absent") @RequestParam(
					required = false) String resume) {
		return scans.scan(postingId, resume);
	}

	/**
	 * The ATS scanner: any pasted job description against a resume version, as the resume-pipeline lens reads it: the
	 * keyword match, the five format checks on the resume's text and the overall verdict. The description is never
	 * stored or logged.
	 */
	@PostMapping(path = "/api/ats/scan", consumes = "application/json")
	@ApiResponse(responseCode = "200", description = "The scan, or why there is no score")
	@ApiResponse(responseCode = "400",
			description = "The description is blank or longer than 50,000 characters, the resume is not a SHA-256 in"
					+ " lower-case hex, or the body is not the request's JSON",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such resume version", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "500", description = "The resume version's stored file is missing or changed",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "415", description = "The body is not application/json")
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = AtsScanRequest.class)))
	AtsDescriptionScan scan(InputStream body) throws IOException {
		AtsScanRequest request = request(body);
		return scans.scanDescription(request.description(), request.resume());
	}

	/**
	 * The body read here rather than by Spring's {@code @RequestBody}: Spring logs a body it cannot parse in its
	 * exception (Jackson quotes the offending token) and logs what it read at DEBUG, and either could be the pasted
	 * text. A body that is not the request's JSON is a 400 that quotes nothing.
	 */
	private static AtsScanRequest request(InputStream body) throws IOException {
		try {
			AtsScanRequest request = JSON.readValue(body, AtsScanRequest.class);
			return request == null ? new AtsScanRequest(null, null) : request;
		}
		catch (JacksonException ex) {
			throw new AtsScanService.InvalidScanRequestException(
					"The request is not valid JSON: send {\"description\": \"…\", \"resume\": null}.");
		}
	}

	@ExceptionHandler(AtsScanService.InvalidScanRequestException.class)
	ProblemDetail invalid(AtsScanService.InvalidScanRequestException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

	@ExceptionHandler(AtsScanService.NotFoundException.class)
	ProblemDetail notFound(AtsScanService.NotFoundException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
	}

	@ExceptionHandler(ResumeTextUnavailableException.class)
	ProblemDetail unreadable(ResumeTextUnavailableException ex) {
		log.error("ATS scan failed: {}", ex.getMessage(), ex);
		return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, ex.getMessage());
	}

}
