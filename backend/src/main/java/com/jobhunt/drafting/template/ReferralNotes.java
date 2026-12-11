package com.jobhunt.drafting.template;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.jobhunt.drafting.engine.FirstNames;

/**
 * Fitting the referral connection note into LinkedIn's limit (AD-11): at most {@value #MAX} characters once filled.
 * Only the placeholders' values are shortened, never the template, and never by cutting a word. Each step is taken
 * only while the note is still too long, in this order:
 * <ol>
 * <li>the company loses its trailing legal forms ("ThoughtMinds System Pvt Ltd" is "ThoughtMinds System");</li>
 * <li>the company loses anything after " - ", "|" or "(", and any legal form that then ends it ("Acme Pvt Ltd (India)" is
 * "Acme");</li>
 * <li>the role title loses anything after " - ", "|" or "(" ("Senior Backend Engineer - Java | Immediate Joiner" is
 * "Senior Backend Engineer");</li>
 * <li>the role title loses trailing whole words, one at a time, keeping at least one;</li>
 * <li>{@code {first_name}} becomes "{@value #THERE}".</li>
 * </ol>
 * If it still does not fit, the note fails with {@value #TOO_LONG}.
 * <p>
 * The stored note keeps {@code {first_name}} unfilled, so it holds no name; it is filled when read
 * ({@link #greet}). Steps 1 to 4 therefore make the note fit with the longer of the name and "there", so a read can
 * always fall back to "there" when a renamed candidate's first name is too long.
 */
public final class ReferralNotes {

	/** LinkedIn's connection-note limit, less one: "under 200 characters" (message-templates.md §2). */
	public static final int MAX = 199;

	/** The greeting word when no first name fits, or the candidate's name names no person. */
	public static final String THERE = "there";

	public static final String TOO_LONG = "The note can't fit in 199 characters; edit it by hand";

	/** A trailing legal form: Pvt, Private, Ltd, Limited, LLP, LLC, Inc, Corp, Co or "& Co", each with an optional dot. */
	private static final Pattern LEGAL_SUFFIX = Pattern
		.compile("(?i)[\\s,]+(?:&\\s*co|pvt|private|ltd|limited|llp|llc|inc|corp|co)\\.?$");

	/** Where the noise of a company or role starts: a spaced dash, a bar, or an opening bracket. */
	private static final Pattern SEPARATOR = Pattern.compile("\\s+[-–—]\\s+|\\||\\(");

	/**
	 * Punctuation left dangling at the end once words are dropped: a token of punctuation alone ("Engineer -") or a
	 * comma, semicolon or colon on the last word ("Java,"). Punctuation that is part of a word ("C++", "Sr.") stays.
	 */
	private static final Pattern TRAILING_PUNCTUATION = Pattern.compile("(?:\\s+[,;:/&+\\-–—.]+|[,;:]+)+$");

	/** A word that is only punctuation ("-", "&", "/"). */
	private static final Pattern PUNCTUATION_ONLY = Pattern.compile("[,;:/&+\\-–—.]+");

	/** Words that cannot end a shortened title: "Java and" reads as cut. */
	private static final Set<String> CONNECTORS = Set.of("and", "or", "&", "with", "for", "of", "in", "at", "the",
			"a", "an", "to", "on");

	private ReferralNotes() {
	}

	/**
	 * The role title and company that fit {@code template} in {@value #MAX} characters, shortened as little as the
	 * steps allow; empty when even the last step does not fit.
	 * @param firstName the greeting the note is filled with now; {@code null} reads as "there"
	 */
	public static Optional<Fitted> fit(String template, String firstName, String roleTitle, String company) {
		Objects.requireNonNull(template, "template");
		String name = firstName == null || firstName.isBlank() ? THERE : firstName.strip();
		int greeting = Math.max(name.length(), THERE.length());
		String role = roleTitle == null ? "" : roleTitle.strip();
		String firm = company == null ? "" : company.strip();
		if (fits(template, greeting, role, firm)) {
			return Optional.of(new Fitted(role, firm, false));
		}
		firm = withoutLegalSuffix(firm);
		if (fits(template, greeting, role, firm)) {
			return Optional.of(new Fitted(role, firm, false));
		}
		firm = withoutLegalSuffix(beforeSeparator(firm));
		if (fits(template, greeting, role, firm)) {
			return Optional.of(new Fitted(role, firm, false));
		}
		role = beforeSeparator(role);
		if (fits(template, greeting, role, firm)) {
			return Optional.of(new Fitted(role, firm, false));
		}
		for (Optional<String> shorter = withoutLastWord(role); shorter.isPresent(); shorter = withoutLastWord(role)) {
			role = shorter.get();
			if (fits(template, greeting, role, firm)) {
				return Optional.of(new Fitted(role, firm, false));
			}
		}
		if (fits(template, THERE.length(), role, firm)) {
			return Optional.of(new Fitted(role, firm, true));
		}
		return Optional.empty();
	}

	/**
	 * The stored note greeting the candidate: by the first word of their name ({@link FirstNames}), unless that makes
	 * it longer than {@value #MAX} characters or the name names no person; then "there".
	 */
	public static String greet(String storedNote, String candidateName) {
		String filled = Placeholders.fill(storedNote, Map.of(Placeholders.FIRST_NAME, greeting(candidateName)));
		if (filled.length() <= MAX) {
			return filled;
		}
		return Placeholders.fill(storedNote, Map.of(Placeholders.FIRST_NAME, THERE));
	}

	/** The greeting word for a candidate: their first name, or "there" when their name names no person. */
	public static String greeting(String candidateName) {
		List<String> words = FirstNames.words(candidateName);
		return words.isEmpty() ? THERE : words.getFirst();
	}

	/** The note's length once filled with these values and a greeting of {@code greeting} characters. */
	static int length(String template, int greeting, String role, String company) {
		return Placeholders.fill(template, Map.of(Placeholders.FIRST_NAME, "x".repeat(greeting),
				Placeholders.ROLE_TITLE, role, Placeholders.COMPANY, company))
			.length();
	}

	private static boolean fits(String template, int greeting, String role, String company) {
		return length(template, greeting, role, company) <= MAX;
	}

	/** The company with every trailing legal form removed ("Nuvento Pvt. Ltd." is "Nuvento"); never empty. */
	static String withoutLegalSuffix(String company) {
		String name = company;
		String shorter = LEGAL_SUFFIX.matcher(name).replaceFirst("").strip();
		while (!shorter.isEmpty() && !shorter.equals(name)) {
			name = shorter;
			shorter = LEGAL_SUFFIX.matcher(name).replaceFirst("").strip();
		}
		return name;
	}

	/** The text before its first " - ", "|" or "(", tidied; the text itself when nothing would be left. */
	static String beforeSeparator(String text) {
		var matcher = SEPARATOR.matcher(text);
		if (!matcher.find()) {
			return text;
		}
		String before = tidy(text.substring(0, matcher.start()));
		return before.isEmpty() ? text : before;
	}

	/**
	 * The text without its last whole word, and without any connector or punctuation that would then end it; empty
	 * when it has only one word.
	 */
	static Optional<String> withoutLastWord(String text) {
		List<String> words = new ArrayList<>(words(text));
		if (words.size() <= 1) {
			return Optional.empty();
		}
		words.removeLast();
		while (words.size() > 1 && (connector(words.getLast()) || PUNCTUATION_ONLY.matcher(words.getLast()).matches())) {
			words.removeLast();
		}
		String shorter = tidy(String.join(" ", words));
		return shorter.isEmpty() ? Optional.empty() : Optional.of(shorter);
	}

	private static String tidy(String text) {
		return TRAILING_PUNCTUATION.matcher(text.strip()).replaceAll("").strip();
	}

	/**
	 * The values a note fits with.
	 * @param there the greeting has to be "there": no first name fits
	 */
	public record Fitted(String roleTitle, String company, boolean there) {

		public Fitted {
			Objects.requireNonNull(roleTitle, "roleTitle");
			Objects.requireNonNull(company, "company");
		}

	}

	static boolean connector(String word) {
		return CONNECTORS.contains(word.toLowerCase(Locale.ROOT));
	}

	static List<String> words(String text) {
		return Arrays.stream(text.strip().split("\\s+")).filter(word -> !word.isEmpty()).toList();
	}

}
