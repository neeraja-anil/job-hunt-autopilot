package com.jobhunt.drafting.engine;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * The {@code {first_name}} rules: the first word of the recorded contact's name, or "Hiring Team".
 * <ul>
 * <li>A name splits on spaces; each word loses trailing commas, semicolons and full stops ("Mathew," is
 * "Mathew").</li>
 * <li>Leading honorifics are skipped: Mr, Mrs, Ms, Miss, Dr, Prof, Shri, Smt ("Dr. Anu Mathew" greets "Anu").</li>
 * <li>A name whose first remaining word is a role rather than a person (HR, Talent, Recruiter, Recruitment, Hiring,
 * Team, Careers, Admin), or that has no letters at all, greets "Hiring Team".</li>
 * </ul>
 */
public final class FirstNames {

	public static final String HIRING_TEAM = "Hiring Team";

	private static final Set<String> HONORIFICS = Set.of("mr", "mrs", "ms", "miss", "dr", "prof", "shri", "smt");

	private static final Set<String> ROLES = Set.of("hr", "talent", "recruiter", "recruitment", "hiring", "team",
			"careers", "admin");

	private FirstNames() {
	}

	/** The greeting for a contact's name: its first personal word, or "Hiring Team". */
	public static String of(String name) {
		return words(name).stream().findFirst().orElse(HIRING_TEAM);
	}

	/**
	 * The personal words of a name, honorifics skipped; empty when it names no person (a role, no letters, blank or
	 * {@code null}).
	 */
	public static List<String> words(String name) {
		if (name == null) {
			return List.of();
		}
		List<String> words = Arrays.stream(name.strip().split("[\\s\\p{Z}]+"))
			.map(word -> word.replaceAll("[,;.]+$", ""))
			.filter(word -> !word.isEmpty())
			.dropWhile(word -> HONORIFICS.contains(word.toLowerCase(Locale.ROOT)))
			.toList();
		if (words.isEmpty() || ROLES.contains(words.getFirst().toLowerCase(Locale.ROOT))
				|| words.stream().noneMatch(word -> word.codePoints().anyMatch(Character::isLetter))) {
			return List.of();
		}
		return words;
	}

	/**
	 * The word of {@code contactName} that {@code said} names, ignoring case, as the name records it; when the name
	 * names no person ({@link #words} is empty), "Hiring Team" when {@code said} is that. Empty when it names neither.
	 */
	public static Optional<String> matching(String said, String contactName) {
		if (said == null || said.isBlank()) {
			return Optional.empty();
		}
		String wanted = said.strip().replaceAll("[,;.]+$", "").toLowerCase(Locale.ROOT);
		List<String> words = words(contactName);
		if (words.isEmpty()) {
			return wanted.equals(HIRING_TEAM.toLowerCase(Locale.ROOT)) ? Optional.of(HIRING_TEAM) : Optional.empty();
		}
		return words.stream().filter(word -> word.toLowerCase(Locale.ROOT).equals(wanted)).findFirst();
	}

}
