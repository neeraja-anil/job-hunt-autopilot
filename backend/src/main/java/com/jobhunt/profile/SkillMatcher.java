package com.jobhunt.profile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the profile's {@code keyword_scoring.skills} in text, by one set of rules shared by the keyword scoring engine
 * and drafting, so a skill "found in the description" means the same thing to both:
 * <ul>
 * <li>A skill matches as a whole word or phrase: an edge that is a letter or digit must not touch another letter or
 * digit ("Java" is not in "JavaScript"); an edge that is punctuation needs no boundary.</li>
 * <li>An all-caps skill (REST, SQL, AWS) and a skill that is also a common English word (React, Spring, Oracle, Git)
 * match case-sensitively, so "the rest of the team" or "react quickly" do not count; the others ignore case.</li>
 * <li>A skill found only inside a longer skill's match ("Spring" inside "Spring Boot") is not counted again.</li>
 * <li>Non-breaking and other Unicode spaces count as plain spaces. A skill repeated in the list (ignoring case) counts
 * once, in its first position.</li>
 * </ul>
 */
public final class SkillMatcher {

	/** Skills that are also common English words: matched case-sensitively, as all-caps entries are. */
	public static final Set<String> COMMON_WORD_SKILLS = Set.of("react", "spring", "oracle", "git");

	/** Any run of whitespace, including non-breaking and other Unicode spaces. */
	private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");

	private final Map<String, Pattern> patterns;

	public SkillMatcher(List<String> skills) {
		Objects.requireNonNull(skills, "skills");
		Map<String, Pattern> byName = new LinkedHashMap<>();
		List<String> seen = new ArrayList<>();
		for (String raw : skills) {
			String skill = raw == null ? "" : raw.strip();
			String key = skill.toLowerCase(Locale.ROOT);
			if (key.isEmpty() || seen.contains(key)) {
				continue;
			}
			seen.add(key);
			byName.put(skill, pattern(spaces(skill)));
		}
		this.patterns = byName;
	}

	/** The skills, stripped and each once, in list order. */
	public List<String> skills() {
		return List.copyOf(patterns.keySet());
	}

	/**
	 * The distinct skills {@code text} has, in list order. A skill counts when at least one of its matches is not
	 * inside a match of a longer skill.
	 */
	public List<String> skillsIn(String text) {
		if (text == null || text.isBlank()) {
			return List.of();
		}
		String normalized = spaces(text);
		Map<String, List<int[]>> spans = new LinkedHashMap<>();
		patterns.forEach((skill, pattern) -> {
			Matcher matcher = pattern.matcher(normalized);
			List<int[]> found = new ArrayList<>();
			while (matcher.find()) {
				found.add(new int[] { matcher.start(), matcher.end() });
			}
			if (!found.isEmpty()) {
				spans.put(skill, found);
			}
		});
		List<String> counted = new ArrayList<>();
		spans.forEach((skill, own) -> {
			boolean standsAlone = own.stream()
				.anyMatch(span -> spans.entrySet()
					.stream()
					.filter(other -> other.getKey().length() > skill.length())
					.flatMap(other -> other.getValue().stream())
					.noneMatch(longer -> longer[0] <= span[0] && span[1] <= longer[1]));
			if (standsAlone) {
				counted.add(skill);
			}
		});
		return counted;
	}

	/**
	 * Whether {@code text} mentions {@code skill} at all, by the same whole-word and case rules, even inside a longer
	 * skill ("Spring Boot" mentions "Spring"). A skill not in the list is matched by the same rules.
	 */
	public boolean mentions(String text, String skill) {
		if (text == null || skill == null || skill.isBlank()) {
			return false;
		}
		Pattern pattern = patterns.get(skill.strip());
		if (pattern == null) {
			pattern = pattern(spaces(skill.strip()));
		}
		return pattern.matcher(spaces(text)).find();
	}

	/** An all-caps entry (its letters, at least two, all upper case) or a common-word skill. */
	public static boolean caseSensitive(String skill) {
		long letters = skill.codePoints().filter(Character::isLetter).count();
		boolean allCaps = letters >= 2 && skill.codePoints().filter(Character::isLetter).allMatch(Character::isUpperCase);
		return allCaps || COMMON_WORD_SKILLS.contains(skill.toLowerCase(Locale.ROOT));
	}

	/** The skill, with a word boundary on each edge where it starts or ends with a letter or digit. */
	private static Pattern pattern(String skill) {
		String before = Character.isLetterOrDigit(skill.codePointAt(0)) ? "(?<![\\p{L}\\p{N}])" : "";
		String after = Character.isLetterOrDigit(skill.codePointBefore(skill.length())) ? "(?![\\p{L}\\p{N}])" : "";
		String regex = before + Pattern.quote(skill) + after;
		return caseSensitive(skill) ? Pattern.compile(regex)
				: Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}

	private static String spaces(String text) {
		return SPACES.matcher(text).replaceAll(" ");
	}

}
