package com.jobhunt.resumes.controller;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import com.jobhunt.resumes.ResumeVersion;
import com.jobhunt.resumes.ResumeVersions;
import com.jobhunt.resumes.store.ResumeFileException;
import com.jobhunt.resumes.store.ResumeFiles;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * The resume versions (CAP-8, AD-6): upload, list and open. There is deliberately no endpoint to change, rename or
 * remove one. A version is opened by its hash only, which must be 64 lowercase hex characters, so no path from the
 * request reaches the file system.
 */
@RestController
class ResumesController {

	private static final Logger log = LoggerFactory.getLogger(ResumesController.class);

	private final ResumeUploadService uploads;

	private final ResumeVersions versions;

	private final ResumeFiles files;

	ResumesController(ResumeUploadService uploads, ResumeVersions versions, ResumeFiles files) {
		this.uploads = uploads;
		this.versions = versions;
		this.files = files;
	}

	/** Every stored version, newest first. */
	@GetMapping("/api/resumes")
	@ApiResponse(responseCode = "200", description = "The versions")
	ResumeVersionList listResumes() {
		return new ResumeVersionList(versions.list().stream().map(ResumeVersionView::of).toList());
	}

	/**
	 * Stores a resume PDF (at most 10 MB, starting with {@code %PDF-}) under its SHA-256. The same bytes uploaded again
	 * return the version already stored (200), its label and time unchanged.
	 */
	@PostMapping(path = "/api/resumes", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	@ApiResponse(responseCode = "201", description = "Stored as a new version")
	@ApiResponse(responseCode = "200", description = "These bytes were already stored; the existing version")
	@ApiResponse(responseCode = "400", description = "No file, an empty file, a file over 10 MB, not a PDF, or a label over 100 characters",
			content = @Content(mediaType = "application/problem+json",
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<ResumeVersionView> uploadResume(
			@Parameter(description = "The PDF") @RequestPart("file") MultipartFile file,
			@Parameter(description = "At most 100 characters; the file name without .pdf when absent") @RequestPart(
					name = "label", required = false) String label) {
		byte[] bytes;
		try {
			bytes = file.getBytes();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Could not read the upload", ex);
		}
		ResumeUploadService.Upload upload = uploads.upload(file.getOriginalFilename(), bytes, label);
		return ResponseEntity.status(upload.created() ? HttpStatus.CREATED : HttpStatus.OK)
			.body(ResumeVersionView.of(upload.version()));
	}

	/**
	 * The version's PDF, byte for byte as uploaded, shown inline. Its SHA-256 is recomputed as it is read and checked
	 * before any byte is sent.
	 */
	@GetMapping("/api/resumes/{hash}")
	@ApiResponse(responseCode = "200", description = "The PDF", content = @Content(mediaType = "application/pdf",
			schema = @Schema(type = "string", format = "binary")))
	@ApiResponse(responseCode = "400", description = "The hash is not 64 lowercase hex characters", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "No such version, or its file is missing", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "500", description = "The stored file no longer matches its hash", content = @Content(
			mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<byte[]> openResume(
			@Parameter(description = "The version's SHA-256, 64 lowercase hex characters") @PathVariable String hash) {
		if (!ResumeVersion.validHash(hash)) {
			throw new ResumeProblem(HttpStatus.BAD_REQUEST,
					"A resume version is named by its SHA-256: 64 lowercase hex characters.");
		}
		ResumeVersion version = versions.find(hash)
			.orElseThrow(() -> new ResumeProblem(HttpStatus.NOT_FOUND, "No resume version " + hash + "."));
		byte[] bytes;
		try {
			bytes = files.read(hash);
		}
		catch (ResumeFileException.Missing ex) {
			log.error("Resume version {} (\"{}\") cannot be opened: {}", hash, version.label(), ex.getMessage());
			throw new ResumeProblem(HttpStatus.NOT_FOUND,
					"The file of resume version “" + version.label() + "” is missing from the store.");
		}
		catch (ResumeFileException.Corrupt ex) {
			log.error("Resume version {} (\"{}\") cannot be opened: {}", hash, version.label(), ex.getMessage(), ex);
			throw new ResumeProblem(HttpStatus.INTERNAL_SERVER_ERROR,
					"The file of resume version “" + version.label() + "” no longer matches its hash (it was changed"
							+ " on disk, or is not a regular file) and is not served.");
		}
		String name = ResumeNames.downloadName(version);
		ContentDisposition disposition = StandardCharsets.US_ASCII.newEncoder().canEncode(name)
				? ContentDisposition.inline().filename(name).build()
				: ContentDisposition.inline().filename(name, StandardCharsets.UTF_8).build();
		return ResponseEntity.ok()
			.contentType(MediaType.APPLICATION_PDF)
			.contentLength(bytes.length)
			.header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
			.header("X-Content-Type-Options", "nosniff")
			.body(bytes);
	}

	@ExceptionHandler(ResumeUploadService.InvalidResumeException.class)
	ProblemDetail invalid(ResumeUploadService.InvalidResumeException ex) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
	}

	@ExceptionHandler(ResumeProblem.class)
	ProblemDetail problem(ResumeProblem ex) {
		return ProblemDetail.forStatusAndDetail(ex.status, ex.getMessage());
	}

	/** Only an upload reaches these three: opening a version handles its own file problems. */
	@ExceptionHandler(ResumeFileException.Corrupt.class)
	ProblemDetail corruptStore(ResumeFileException.Corrupt ex) {
		log.error("Resume upload refused, the store holds another entry under its name: {}", ex.getMessage(), ex);
		return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
				"The store already holds an entry under this file's hash that no longer matches it (changed on disk,"
						+ " or not a regular file); it is left as it is and the upload is not stored.");
	}

	@ExceptionHandler(ResumeFileException.Missing.class)
	ProblemDetail vanishedDuringUpload(ResumeFileException.Missing ex) {
		log.error("Resume upload failed, the stored file vanished while it was checked: {}", ex.getMessage());
		return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
				"The stored copy of this file disappeared while it was being checked; upload it again.");
	}

	@ExceptionHandler(UncheckedIOException.class)
	ProblemDetail storeFailed(UncheckedIOException ex) {
		log.error("Resume upload failed: {}", ex.getMessage(), ex);
		return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
				"The file could not be written to the resume store (is the disk full, or the store directory not"
						+ " writable?); nothing was stored.");
	}

	/** An answer for the user, with its status. */
	static final class ResumeProblem extends RuntimeException {

		private final HttpStatus status;

		ResumeProblem(HttpStatus status, String message) {
			super(message);
			this.status = status;
		}

	}

}
