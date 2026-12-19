package com.jobhunt.drafting.template;

import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * The trusted application-email template, {@code application-email.txt} in the templates directory
 * ({@code jobhunt.templates.dir}; the repository ships {@code config/templates/application-email.example.txt} to copy,
 * following message-templates.md §1): its first line is {@code Subject: <subject>}, then a blank line, then the body.
 * Only the placeholders in {@link Placeholders#ALL} are ever filled; no code and no Claude answer changes the rest. At
 * startup the body must say the profile's {@code availability}, literally or as {@code {availability}}
 * ({@link #load(Path, String)}); everything else is
 * checked on the filled text of every draft ({@link DraftChecks}), so a wrong edit of the template fails each draft
 * instead of reaching Gmail.
 */
public record ApplicationEmailTemplate(String subject, String body) {

	/** The file name in the templates directory. */
	public static final String FILE = "application-email.txt";

	private static final String SUBJECT = "Subject:";

	public ApplicationEmailTemplate {
		Objects.requireNonNull(subject, "subject");
		Objects.requireNonNull(body, "body");
	}

	/** The template in {@code dir}; a missing file fails with a message naming it and the example to copy. */
	public static ApplicationEmailTemplate load(Path dir) {
		return parse(TemplateFiles.read(dir, FILE, "application-email"));
	}

	/**
	 * The template in {@code dir}, whose body must {@linkplain DraftChecks#says say} {@code availability}, word for word
	 * or through the {@code {availability}} placeholder (checked with it filled); otherwise every draft would fail its
	 * checks, so startup fails instead, naming both files.
	 */
	public static ApplicationEmailTemplate load(Path dir, String availability) {
		ApplicationEmailTemplate template = load(dir);
		String body = Placeholders.fill(template.body(), Map.of(Placeholders.AVAILABILITY, availability));
		if (!DraftChecks.says(body, availability)) {
			throw new IllegalStateException("The application-email template "
					+ dir.resolve(FILE).toAbsolutePath().normalize() + " does not say the candidate profile's availability \""
					+ availability + "\", which every application email must contain: make"
					+ " config/templates/application-email.txt say it word for word or use the {availability}"
					+ " placeholder, or change 'availability' in config/candidate-profile.yaml");
		}
		return template;
	}

	/** A template from its text: the {@code Subject:} line, a blank line, then the body. */
	public static ApplicationEmailTemplate parse(String text) {
		String normalized = text.replace("\r\n", "\n");
		int newline = normalized.indexOf('\n');
		String first = newline < 0 ? normalized : normalized.substring(0, newline);
		if (!first.startsWith(SUBJECT)) {
			throw new IllegalStateException("The application-email template must start with \"" + SUBJECT + "\"");
		}
		String rest = newline < 0 ? "" : normalized.substring(newline + 1);
		if (rest.startsWith("\n")) {
			rest = rest.substring(1);
		}
		return new ApplicationEmailTemplate(first.substring(SUBJECT.length()).strip(), rest);
	}

}
