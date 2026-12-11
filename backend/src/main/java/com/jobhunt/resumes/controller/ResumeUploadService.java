package com.jobhunt.resumes.controller;

import java.time.Clock;
import java.util.Arrays;

import com.jobhunt.resumes.ResumeVersion;
import com.jobhunt.resumes.store.ResumeFiles;
import com.jobhunt.resumes.store.ResumeVersionStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores an uploaded resume (AD-6): a PDF of at most 10 MB, kept once under its SHA-256. A byte-identical re-upload
 * returns the version already stored, its label and time unchanged.
 */
@Service
class ResumeUploadService {

	private static final Logger log = LoggerFactory.getLogger(ResumeUploadService.class);

	private static final byte[] PDF_MAGIC = { '%', 'P', 'D', 'F', '-' };

	private final ResumeFiles files;

	private final ResumeVersionStore versions;

	private final Clock clock;

	ResumeUploadService(ResumeFiles files, ResumeVersionStore versions, Clock clock) {
		this.files = files;
		this.versions = versions;
		this.clock = clock;
	}

	/**
	 * Stores the file, then its row.
	 * @param fileName the name the upload carried; may be {@code null}
	 * @param label the user's label; blank or {@code null} for the file name without {@code .pdf}
	 * @throws InvalidResumeException when the file is empty, too large or not a PDF, or the label too long
	 */
	@Transactional
	Upload upload(String fileName, byte[] bytes, String label) {
		if (bytes == null || bytes.length == 0) {
			throw new InvalidResumeException("The file is empty.");
		}
		if (bytes.length > ResumeFiles.MAX_BYTES) {
			throw new InvalidResumeException("The file is larger than 10 MB.");
		}
		if (bytes.length < PDF_MAGIC.length
				|| !Arrays.equals(bytes, 0, PDF_MAGIC.length, PDF_MAGIC, 0, PDF_MAGIC.length)) {
			throw new InvalidResumeException("Only PDF files can be stored; this file does not start with %PDF-.");
		}
		String name = ResumeNames.fileName(fileName);
		String storedLabel;
		try {
			storedLabel = ResumeNames.label(label, name);
		}
		catch (IllegalArgumentException ex) {
			throw new InvalidResumeException(ex.getMessage());
		}
		String hash = files.store(bytes);
		boolean created = versions
			.insertIfAbsent(new ResumeVersion(hash, storedLabel, name, bytes.length, clock.instant()));
		ResumeVersion version = versions.find(hash)
			.orElseThrow(() -> new IllegalStateException("resume version " + hash + " vanished"));
		if (created) {
			log.info("Resume version {} uploaded: \"{}\" ({} bytes)", hash, version.label(), version.sizeBytes());
		}
		else {
			log.info("Resume version {} uploaded again; kept as \"{}\"", hash, version.label());
		}
		return new Upload(version, created);
	}

	/**
	 * @param created {@code false} when the same bytes were already stored
	 */
	record Upload(ResumeVersion version, boolean created) {
	}

	/** The upload cannot be stored; the message says why, for the user. */
	static final class InvalidResumeException extends RuntimeException {

		InvalidResumeException(String message) {
			super(message);
		}

	}

}
