package com.jobhunt.resumes.controller;

import java.util.Locale;

import com.jobhunt.resumes.ResumeVersion;

/** The names a version is stored and served with, made safe from what the upload carried. */
final class ResumeNames {

	/** The longest stored file name. */
	static final int MAX_FILE_NAME = 255;

	private static final String FALLBACK = "resume.pdf";

	private ResumeNames() {
	}

	/**
	 * The uploaded file's name without any directory part, control characters, quotes or backslashes, cut to
	 * {@value #MAX_FILE_NAME} characters; {@code resume.pdf} when nothing is left.
	 */
	static String fileName(String uploaded) {
		if (uploaded == null) {
			return FALLBACK;
		}
		String name = uploaded;
		int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
		if (slash >= 0) {
			name = name.substring(slash + 1);
		}
		String cleaned = printable(name).replace("\"", "").strip();
		while (cleaned.startsWith(".")) {
			cleaned = cleaned.substring(1).strip();
		}
		if (cleaned.isEmpty()) {
			return FALLBACK;
		}
		return cleaned.length() <= MAX_FILE_NAME ? cleaned : cut(cleaned, MAX_FILE_NAME);
	}

	/**
	 * The label to store, without control or format (bidi) characters: the given one trimmed, or when that is blank
	 * the file name without {@code .pdf}, cut to {@value ResumeVersion#MAX_LABEL} characters. Characters are counted
	 * as code points, as Postgres's {@code char_length} counts them.
	 * @throws IllegalArgumentException when a given label is longer than {@value ResumeVersion#MAX_LABEL} characters
	 */
	static String label(String given, String fileName) {
		String label = given == null ? "" : printable(given).strip();
		if (!label.isEmpty()) {
			if (label.codePointCount(0, label.length()) > ResumeVersion.MAX_LABEL) {
				throw new IllegalArgumentException(
						"The label is longer than " + ResumeVersion.MAX_LABEL + " characters.");
			}
			return label;
		}
		String name = printable(fileName).strip();
		String base = name.toLowerCase(Locale.ROOT).endsWith(".pdf") ? name.substring(0, name.length() - 4).strip()
				: name;
		if (base.isEmpty()) {
			base = "Resume";
		}
		return base.codePointCount(0, base.length()) <= ResumeVersion.MAX_LABEL ? base
				: base.substring(0, base.offsetByCodePoints(0, ResumeVersion.MAX_LABEL)).strip();
	}

	/** {@code value} without control characters or format characters (such as bidi overrides). */
	private static String printable(String value) {
		StringBuilder kept = new StringBuilder();
		value.codePoints()
			.filter(c -> !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT)
			.forEach(kept::appendCodePoint);
		return kept.toString();
	}

	/** The name a download is offered as: the stored file name, ending in {@code .pdf}. */
	static String downloadName(ResumeVersion version) {
		String name = fileName(version.fileName());
		return name.toLowerCase(Locale.ROOT).endsWith(".pdf") ? name : name + ".pdf";
	}

	/** At most {@code max} characters, never splitting a surrogate pair. */
	private static String cut(String value, int max) {
		int end = max;
		if (Character.isHighSurrogate(value.charAt(end - 1))) {
			end--;
		}
		return value.substring(0, end).strip();
	}

}
