package com.jobhunt.resumes;

import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One stored resume PDF (AD-6). Never changes once stored.
 * @param hash the lowercase hex SHA-256 of the file's bytes, which names the file
 * @param label the user's name for it, at most {@value #MAX_LABEL} characters
 * @param fileName the uploaded file's name, without any directory part
 * @param sizeBytes the file's size
 * @param uploadedAt when it was first uploaded, from the platform clock
 */
public record ResumeVersion(String hash, String label, String fileName, long sizeBytes, Instant uploadedAt) {

	/** The longest label. */
	public static final int MAX_LABEL = 100;

	private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");

	public ResumeVersion {
		Objects.requireNonNull(hash, "hash");
		Objects.requireNonNull(label, "label");
		Objects.requireNonNull(fileName, "fileName");
		Objects.requireNonNull(uploadedAt, "uploadedAt");
		if (!validHash(hash)) {
			throw new IllegalArgumentException("not a lowercase hex SHA-256: " + hash);
		}
	}

	/** Whether {@code value} has the form of a version's hash: 64 lowercase hex characters. */
	public static boolean validHash(String value) {
		return value != null && HASH.matcher(value).matches();
	}

}
