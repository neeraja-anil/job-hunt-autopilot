package com.jobhunt.scoring.score;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.ExperienceRange;
import com.jobhunt.profile.CandidateProfile.KeywordScoring;
import com.jobhunt.profile.SkillMatcher;
import com.jobhunt.scoring.ExperienceFit;
import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.scoring.ScoringEngine;
import com.jobhunt.sourcing.PostingForScoring;

import org.springframework.stereotype.Component;

/**
 * The free scoring engine: deterministic, no network, no API key. The score is a sum, clamped to 0–100:
 * <ul>
 * <li><b>Title</b> (up to 40): 40 when it contains a {@code search_terms} phrase (whole words, case-insensitive,
 * punctuation ignored); otherwise 30 when it has the whole word "Java" ("JavaScript" does not count); otherwise 15 for
 * a generic engineering word (engineer, developer, SDE, programmer, backend, full stack / fullstack); otherwise 0.</li>
 * <li><b>Skills</b> (up to 40, full kind only): 8 for each distinct {@code keyword_scoring.skills} entry found in the
 * description as a whole word or phrase. An entry found only inside a longer entry's match ("Spring" inside "Spring
 * Boot") is not counted again. An all-caps entry (REST, SQL, AWS) and a skill that is also a common English word
 * (React, Spring, Oracle, Git) match case-sensitively, so "the rest of the team" or "react quickly" do not count; the
 * others ignore case.</li>
 * <li><b>Experience</b> (up to 20, full kind only): the first "N years", "N+ years", "N–M years" or "N to M years" in
 * the description that has an experience cue (experience, exp, relevant, professional, minimum) within
 * {@value #CUE_WINDOW} characters after it in the same phrase, or "experience of" just before it; the first one at all when none has a
 * cue ("over 25 years in business" is skipped for a later "3-5 years of experience"). 20 when its lower bound is within
 * {@code experience_years}, 10 when none is stated or it is below, 0 when it is above the maximum.</li>
 * <li><b>Preliminary kind</b> (no description): the title points × 2, capped at 100.</li>
 * </ul>
 * A title with a {@code keyword_scoring.negative_title_terms} entry, or a {@code negative_unless_java} entry when it
 * does not have the whole word "Java", sets that entry as the disqualifier, so the decision is
 * {@code DROPPED(EXCLUDED)}: the keyword counterpart of Claude's semantic disqualifier. Negative terms are matched as
 * whole words with punctuation ignored, as titles are ("Test-Automation" has "Test Automation").
 * <p>
 * Non-breaking and other Unicode spaces count as plain spaces. A bean, so tests can replace it.
 */
@Component
public class KeywordScorer implements Scorer {

	static final int TITLE_SEARCH_TERM = 40;

	static final int TITLE_JAVA = 30;

	static final int TITLE_GENERIC = 15;

	static final int TITLE_MAX = 40;

	static final int SKILL_POINTS = 8;

	static final int SKILLS_MAX = 40;

	static final int EXPERIENCE_WITHIN = 20;

	static final int EXPERIENCE_NOT_STATED_OR_BELOW = 10;

	static final int EXPERIENCE_MAX = 20;

	/** At most this many skills are named in the insight. */
	static final int SKILLS_LISTED = 6;

	static final String JAVA = "java";

	/** Generic engineering words, normalized as {@link Prefilter#words} leaves them. */
	static final List<String> GENERIC_WORDS = List.of("engineer", "developer", "sde", "programmer", "backend",
			"back end", "full stack", "fullstack");

	/** How far after a stated experience its cue may be, in characters. */
	static final int CUE_WINDOW = 40;

	/** A word after "N years" that says it is the experience asked for. */
	private static final Pattern CUE_AFTER = Pattern.compile(
			"(?<![\\p{L}\\p{N}])(experience|experienced|exp|relevant|professional|minimum)(?![\\p{L}\\p{N}])",
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	/** "experience of" just before "N years". */
	private static final Pattern CUE_BEFORE = Pattern.compile("(?<![\\p{L}\\p{N}])experience\\s+of\\s*$",
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	/** The end of a sentence: a full stop, question or exclamation mark, or semicolon, then a space or the end. */
	private static final Pattern SENTENCE_END = Pattern.compile("[.!?;](?:\\s|$)");

	/** Any run of whitespace, including non-breaking and other Unicode spaces. */
	private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");

	/** "3 years", "3+ years", "3-5 years", "3 – 5 yrs", "3 to 5 years"; the lower bound is group 1. */
	private static final Pattern EXPERIENCE = Pattern.compile(
			"(?<![\\p{L}\\p{N}.])(\\d{1,2}(?:\\.\\d+)?)\\s*(\\+)?\\s*(?:(?:-|–|—|to)\\s*(\\d{1,2}(?:\\.\\d+)?)\\s*\\+?\\s*)?(?:years?|yrs?)(?![\\p{L}\\p{N}])",
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

	private final List<String> searchTerms;

	private final ExperienceRange range;

	private final SkillMatcher skills;

	private final List<String> negativeTitleTerms;

	private final List<String> negativeUnlessJava;

	public KeywordScorer(CandidateProfile profile) {
		this.searchTerms = profile.searchTerms();
		this.range = profile.experienceYears();
		KeywordScoring lists = profile.keywordScoring();
		this.skills = new SkillMatcher(lists.skills());
		this.negativeTitleTerms = distinct(lists.negativeTitleTerms());
		this.negativeUnlessJava = distinct(lists.negativeUnlessJava());
	}

	@Override
	public ScoreResult score(PostingForScoring posting) {
		Objects.requireNonNull(posting, "posting");
		Title title = title(posting.title());
		Optional<String> negative = negative(posting.title(), title.java());
		List<String> insights = new ArrayList<>();
		if (!posting.hasDescription()) {
			int score = Math.min(100, title.points() * 2);
			insights.add(title.insight() + " (" + title.points() + "/" + TITLE_MAX + ", doubled with no description)");
			insights.add("No description yet: skills and experience not checked");
			negative.ifPresent(term -> insights.add(negativeInsight(term)));
			String summary = title.summary() + "; no description yet" + negative.map(KeywordScorer::negativeSummary)
				.orElse("") + ".";
			return new ScoreResult(ScoringEngine.KEYWORD, ScoreKind.PRELIM, score, negative.orElse(null), null,
					insights, summary, null, 0, 0);
		}
		String description = SPACES.matcher(posting.description()).replaceAll(" ");
		List<String> found = skillsIn(description);
		int skillPoints = Math.min(SKILLS_MAX, found.size() * SKILL_POINTS);
		Experience experience = experience(description);
		int score = Math.clamp((long) title.points() + skillPoints + experience.points(), 0, 100);
		insights.add(title.insight() + " (" + title.points() + "/" + TITLE_MAX + ")");
		insights.add(skillsInsight(found) + " (" + skillPoints + "/" + SKILLS_MAX + ")");
		insights.add(experience.insight(range) + " (" + experience.points() + "/" + EXPERIENCE_MAX + ")");
		negative.ifPresent(term -> insights.add(negativeInsight(term)));
		String summary = title.summary() + "; " + skillsSummary(found.size()) + "; " + experience.summary()
				+ negative.map(KeywordScorer::negativeSummary).orElse("") + ".";
		return new ScoreResult(ScoringEngine.KEYWORD, ScoreKind.FULL, score, negative.orElse(null),
				experience.fit(), insights, summary, null, 0, 0);
	}

	/** The title's points and how they were earned; the longest matching search term wins, then file order. */
	Title title(String title) {
		String text = Prefilter.words(title);
		boolean java = Prefilter.names(text, JAVA);
		Optional<String> term = searchTerms.stream()
			.filter(candidate -> {
				String wanted = Prefilter.words(candidate);
				return !wanted.isEmpty() && Prefilter.names(text, wanted);
			})
			.max(Comparator.comparingInt(candidate -> Prefilter.words(candidate).length()));
		if (term.isPresent()) {
			return new Title(TITLE_SEARCH_TERM, java, "Title matches your search term “" + term.get() + "”",
					"Title matches “" + term.get() + "”");
		}
		if (java) {
			return new Title(TITLE_JAVA, true, "Title mentions Java", "Title mentions Java");
		}
		if (GENERIC_WORDS.stream().anyMatch(word -> Prefilter.names(text, word))) {
			return new Title(TITLE_GENERIC, false, "Title is a generic engineering role",
					"Generic engineering title");
		}
		return new Title(0, false, "Title matches none of your target roles", "Title matches none of your target roles");
	}

	/** The first negative title term the title has, as the profile writes it. */
	private Optional<String> negative(String title, boolean java) {
		String text = Prefilter.words(title);
		Optional<String> always = firstIn(negativeTitleTerms, text);
		if (always.isPresent() || java) {
			return always;
		}
		return firstIn(negativeUnlessJava, text);
	}

	/** The first term whose words {@code text} (already {@link Prefilter#words}) has as whole words. */
	private static Optional<String> firstIn(List<String> terms, String text) {
		return terms.stream().filter(term -> {
			String wanted = Prefilter.words(term);
			return !wanted.isEmpty() && Prefilter.names(text, wanted);
		}).findFirst();
	}

	/**
	 * The distinct skills the description has, in profile order, by {@link SkillMatcher}'s rules: a skill counts when
	 * at least one of its matches is not inside a match of a longer skill.
	 */
	List<String> skillsIn(String description) {
		return skills.skillsIn(description);
	}

	/**
	 * The stated experience in the description, scored against the profile's range: the first with an experience cue,
	 * else the first at all.
	 */
	Experience experience(String text) {
		String description = SPACES.matcher(text).replaceAll(" ");
		List<MatchResult> found = EXPERIENCE.matcher(description).results().toList();
		if (found.isEmpty()) {
			return new Experience(null, EXPERIENCE_NOT_STATED_OR_BELOW, ExperienceFit.NOT_STATED);
		}
		for (int i = 0; i < found.size(); i++) {
			MatchResult match = found.get(i);
			// The cue must belong to this phrase: the window stops at the sentence's end or the next "N years".
			int end = Math.min(description.length(), match.end() + CUE_WINDOW);
			if (i + 1 < found.size()) {
				end = Math.min(end, found.get(i + 1).start());
			}
			String after = description.substring(match.end(), end);
			Matcher sentenceEnd = SENTENCE_END.matcher(after);
			if (sentenceEnd.find()) {
				after = after.substring(0, sentenceEnd.start());
			}
			if (CUE_AFTER.matcher(after).find() || CUE_BEFORE.matcher(description.substring(0, match.start())).find()) {
				return experience(match);
			}
		}
		return experience(found.getFirst());
	}

	private Experience experience(MatchResult matcher) {
		BigDecimal lower = new BigDecimal(matcher.group(1));
		String asked = number(lower) + (matcher.group(3) != null ? "–" + number(new BigDecimal(matcher.group(3)))
				: matcher.group(2) != null ? "+" : "")
				+ (matcher.group(3) == null && matcher.group(2) == null && lower.compareTo(BigDecimal.ONE) == 0 ? " year"
						: " years");
		if (lower.compareTo(BigDecimal.valueOf(range.max())) > 0) {
			return new Experience(asked, 0, ExperienceFit.ABOVE);
		}
		if (lower.compareTo(BigDecimal.valueOf(range.min())) < 0) {
			return new Experience(asked, EXPERIENCE_NOT_STATED_OR_BELOW, ExperienceFit.BELOW);
		}
		return new Experience(asked, EXPERIENCE_WITHIN, ExperienceFit.WITHIN);
	}

	private static String skillsInsight(List<String> found) {
		if (found.isEmpty()) {
			return "None of your skills found in the description";
		}
		String listed = String.join(", ", found.subList(0, Math.min(SKILLS_LISTED, found.size())));
		int more = found.size() - SKILLS_LISTED;
		return "Your skills in the description: " + listed + (more > 0 ? " and " + more + " more" : "");
	}

	private static String skillsSummary(int count) {
		return count == 0 ? "none of your skills" : count + " of your skills";
	}

	private static String negativeInsight(String term) {
		return "Title has the excluded term “" + term + "”, so it is dropped";
	}

	private static String negativeSummary(String term) {
		return "; excluded: title has “" + term + "”";
	}

	private static String number(BigDecimal value) {
		return value.stripTrailingZeros().toPlainString();
	}

	/** An all-caps entry (its letters, at least two, all upper case) or a common-word skill. */
	static boolean caseSensitive(String skill) {
		return SkillMatcher.caseSensitive(skill);
	}

	/** The entries stripped, in order, each once (ignoring case). */
	private static List<String> distinct(List<String> terms) {
		List<String> result = new ArrayList<>();
		List<String> seen = new ArrayList<>();
		for (String term : terms) {
			String key = term.strip().toLowerCase(Locale.ROOT);
			if (!key.isEmpty() && !seen.contains(key)) {
				seen.add(key);
				result.add(term.strip());
			}
		}
		return result;
	}

	/**
	 * @param java whether the title has the whole word "Java"
	 * @param insight the insight line, without its points
	 * @param summary the summary's title part
	 */
	record Title(int points, boolean java, String insight, String summary) {
	}

	/** @param asked the stated experience as shown ("3–5 years"); {@code null} when none is stated */
	record Experience(String asked, int points, ExperienceFit fit) {

		String summary() {
			return asked == null ? "experience not stated" : "asks " + asked;
		}

		String insight(ExperienceRange range) {
			String band = range.min() + "–" + range.max() + " years";
			return switch (fit) {
				case NOT_STATED -> "Experience not stated";
				case WITHIN -> "Asks " + asked + ", within your " + band;
				case BELOW -> "Asks " + asked + ", below your " + band;
				case ABOVE -> "Asks " + asked + ", above your " + band;
			};
		}

	}

}
