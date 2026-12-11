package com.jobhunt.drafting.template;

import java.nio.file.Path;
import java.util.Objects;

/**
 * The trusted referral templates (CAP-6, AD-11), in the templates directory ({@code jobhunt.templates.dir}):
 * {@code referral-note.txt}, the LinkedIn connection note (message-templates.md §2), and {@code referral-message.txt},
 * the message after the person connects (§3). The repository ships a {@code .example.txt} twin of each to copy. Only
 * placeholders are ever filled; no code and no Claude answer changes the rest. Trailing line breaks are not part of
 * either.
 */
public record ReferralTemplates(String note, String message) {

	/** The connection note's file name in the templates directory. */
	public static final String NOTE = "referral-note.txt";

	/** The message's file name in the templates directory. */
	public static final String MESSAGE = "referral-message.txt";

	public ReferralTemplates {
		Objects.requireNonNull(note, "note");
		Objects.requireNonNull(message, "message");
		note = note.replace("\r\n", "\n").stripTrailing();
		message = message.replace("\r\n", "\n").stripTrailing();
	}

	/** The templates in {@code dir}; a missing file fails with a message naming it and the example to copy. */
	public static ReferralTemplates load(Path dir) {
		return new ReferralTemplates(TemplateFiles.read(dir, NOTE, "referral-note"),
				TemplateFiles.read(dir, MESSAGE, "referral-message"));
	}

}
