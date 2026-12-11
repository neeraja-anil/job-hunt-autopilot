package com.jobhunt.drafting.template;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The checks every draft passes, from either engine, on its final text (AD-11):
 * <ul>
 * <li>the body says "can join immediately";</li>
 * <li>neither subject nor body mentions pay: "salary" (or "salaries"), "CTC" or "LPA" as whole words, or "₹", ignoring
 * case (whole words, so a name such as "Kalpana" passes);</li>
 * <li>no {@code {…}} placeholder is left unfilled.</li>
 * </ul>
 */
public final class DraftChecks {

	public static final String AVAILABILITY = "can join immediately";

	private static final Pattern PAY = Pattern.compile(
			"(?<![\\p{L}\\p{N}])(salary|salaries|ctc|lpa)(?![\\p{L}\\p{N}])|₹",
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	private static final Pattern UNFILLED = Pattern.compile("\\{[^{}\\s]{1,60}}");

	private DraftChecks() {
	}

	/** What is wrong with the draft, one phrase per problem; empty when it passes. */
	public static List<String> problems(String subject, String body) {
		List<String> problems = new ArrayList<>();
		if (body == null || !body.toLowerCase(java.util.Locale.ROOT).contains(AVAILABILITY)) {
			problems.add("the body does not say \"" + AVAILABILITY + "\"");
		}
		problems.addAll(contentProblems(subject, body));
		return problems;
	}

	/**
	 * What is wrong with a referral note or message (CAP-6): the same pay and placeholder checks, without the
	 * availability phrase, which those templates do not have. Empty when they pass.
	 */
	public static List<String> referralProblems(String note, String message) {
		return contentProblems(note, message);
	}

	/** No pay word and no unfilled placeholder in any of {@code texts} ({@code null}s are skipped). */
	private static List<String> contentProblems(String... texts) {
		List<String> problems = new ArrayList<>();
		Set<String> pay = new LinkedHashSet<>();
		Set<String> unfilled = new LinkedHashSet<>();
		for (String text : texts) {
			if (text == null) {
				continue;
			}
			Matcher payMatch = PAY.matcher(text);
			while (payMatch.find()) {
				pay.add(payMatch.group());
			}
			Matcher placeholder = UNFILLED.matcher(text);
			while (placeholder.find()) {
				unfilled.add(placeholder.group());
			}
		}
		if (!pay.isEmpty()) {
			problems.add("it mentions pay (" + String.join(", ", pay) + ")");
		}
		if (!unfilled.isEmpty()) {
			problems.add("placeholders left unfilled: " + String.join(", ", unfilled));
		}
		return problems;
	}

}
