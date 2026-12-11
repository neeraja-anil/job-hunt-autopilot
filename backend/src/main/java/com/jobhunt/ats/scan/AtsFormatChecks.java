package com.jobhunt.ats.scan;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.jobhunt.profile.CandidateProfile;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * What an ATS needs from any resume's extracted text, as the resume-pipeline lens checks it ({@code lens.py}:
 * {@code HEADINGS}, {@code EMAIL}, {@code PHONE}, {@code format_checks}). The header is the text's first
 * {@value #HEADER_LINES} lines, split as Python's {@code str.splitlines} splits them. Titles and cities match with the
 * vocabulary's whole-term rule ({@link AtsVocabulary#termPattern}); a city entry is first split into places as the lens
 * splits it ({@link #cityParts}), and blank titles are skipped. The headings check is looser than the lens's (story
 * 19b): each section passes on any of its common headings ({@link #SECTIONS}), in any case, alone on a line.
 */
@Component
class AtsFormatChecks {

	/** The lines that make up the header. */
	static final int HEADER_LINES = 6;

	/**
	 * The four sections every resume needs, each with the headings that name it (in lower case). A section is found
	 * when one of its headings is a whole line of the text, ignoring case, surrounding spaces and one trailing colon.
	 */
	static final List<Section> SECTIONS = List.of(
			new Section("Summary",
					Set.of("summary", "professional summary", "profile", "professional profile", "career summary",
							"career profile", "about me", "objective", "career objective")),
			new Section("Skills",
					Set.of("skills", "technical skills", "core skills", "key skills", "skills & tools", "technologies",
							"tech stack", "core competencies")),
			new Section("Experience",
					Set.of("experience", "professional experience", "work experience", "employment",
							"employment history", "work history", "career history")),
			new Section("Education",
					Set.of("education", "academic background", "educational qualifications", "qualifications")));

	/** {@code lens.py}'s {@code EMAIL}; Python's {@code \w} is Unicode-aware, hence the flag. */
	private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+",
			Pattern.UNICODE_CHARACTER_CLASS);

	/** {@code lens.py}'s {@code PHONE}. */
	private static final Pattern PHONE = Pattern.compile("\\+?\\d[\\d\\s-]{8,}\\d", Pattern.UNICODE_CHARACTER_CLASS);

	/** The line boundaries of Python's {@code str.splitlines}. */
	private static final Pattern LINE_BREAK = Pattern
		.compile("\\r\\n|[\\n\\r\\x0B\\f\\x1C\\x1D\\x1E\\x85\\u2028\\u2029]");

	/** Spaces in a heading line, as PDF extraction gives them: any run of these is one space. */
	private static final Pattern SPACES = Pattern.compile("[\\s\\u00A0\\u2007\\u202F]+");

	/** {@code lens.py}'s {@code city_parts}: an entry is split on these. */
	private static final Pattern CITY_SEPARATORS = Pattern.compile("[/,()]");

	/** {@code lens.py}'s {@code city_parts}: work styles are not places. */
	private static final Set<String> WORK_STYLES = Set.of("hybrid", "onsite", "on-site", "remote", "wfh");

	private final List<Pattern> titles;

	private final List<Pattern> cities;

	@Autowired
	AtsFormatChecks(CandidateProfile profile) {
		this(profile.searchTerms(), profile.locations().onsiteHybrid());
	}

	/**
	 * @param titles the target titles (the profile's {@code search_terms})
	 * @param cities the target cities (the profile's {@code locations.onsite_hybrid}), each split by {@link #cityParts}
	 */
	AtsFormatChecks(List<String> titles, List<String> cities) {
		this.titles = titles.stream().map(String::strip).filter(title -> !title.isEmpty())
			.map(AtsVocabulary::termPattern).toList();
		this.cities = cities.stream().flatMap(AtsFormatChecks::cityParts).map(AtsVocabulary::termPattern).toList();
	}

	/**
	 * {@code lens.py}'s {@code city_parts}: "Kochi / Ernakulam, Kerala, India" is Kochi, Ernakulam, Kerala and India;
	 * an entry starting "remote" names no place. Parts of two characters or fewer, and work styles, are dropped.
	 */
	static Stream<String> cityParts(String entry) {
		if (entry.strip().toLowerCase(Locale.ROOT).startsWith("remote")) {
			return Stream.empty();
		}
		return CITY_SEPARATORS.splitAsStream(entry)
			.map(String::strip)
			.filter(part -> part.length() > 2 && !WORK_STYLES.contains(part.toLowerCase(Locale.ROOT)));
	}

	/** The five checks on {@code resumeText}, in the lens's order. */
	List<AtsFormatCheckView> check(String resumeText) {
		String header = header(resumeText);
		List<String> missing = missingSections(resumeText);
		return List.of(new AtsFormatCheckView(AtsFormatCheck.HEADINGS, AtsFormatCheck.HEADINGS.label(),
				missing.isEmpty(), missing), view(AtsFormatCheck.TITLE_IN_HEADER, anyIn(titles, header)),
				view(AtsFormatCheck.EMAIL, EMAIL.matcher(resumeText).find()),
				view(AtsFormatCheck.PHONE, PHONE.matcher(resumeText).find()),
				view(AtsFormatCheck.CITY_IN_HEADER, anyIn(cities, header)));
	}

	/** The names of the {@link #SECTIONS} with no heading line in {@code text}, in their order. */
	static List<String> missingSections(String text) {
		Set<String> lines = LINE_BREAK.splitAsStream(text)
			.map(AtsFormatChecks::headingKey)
			.collect(Collectors.toSet());
		return SECTIONS.stream()
			.filter(section -> section.headings().stream().noneMatch(lines::contains))
			.map(Section::name)
			.toList();
	}

	/**
	 * A line as a heading: every run of spaces (no-break spaces included) made one space, trimmed, one trailing colon
	 * dropped, in lower case.
	 */
	private static String headingKey(String line) {
		String key = SPACES.matcher(line).replaceAll(" ").strip();
		if (key.endsWith(":")) {
			key = key.substring(0, key.length() - 1).strip();
		}
		return key.toLowerCase(Locale.ROOT);
	}

	/** The first {@value #HEADER_LINES} lines, joined with newlines. */
	static String header(String text) {
		String[] lines = LINE_BREAK.split(text, -1);
		return String.join("\n", List.of(lines).subList(0, Math.min(HEADER_LINES, lines.length)));
	}

	private static boolean anyIn(List<Pattern> patterns, String text) {
		return patterns.stream().anyMatch(pattern -> pattern.matcher(text).find());
	}

	private static AtsFormatCheckView view(AtsFormatCheck check, boolean pass) {
		return new AtsFormatCheckView(check, check.label(), pass, List.of());
	}

	/**
	 * A section a resume needs.
	 * @param name the section, as the page names it when missing
	 * @param headings the headings that name it, in lower case
	 */
	record Section(String name, Set<String> headings) {
	}

}
