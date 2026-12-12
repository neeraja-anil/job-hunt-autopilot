package com.jobhunt.ats.scan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.AtsKeyword;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * The profile's {@code ats.keywords} with their patterns compiled, and the resume-pipeline lens's rules over them
 * ({@code lens.py}: {@code term_regex}, {@code hits}, {@code coverage}):
 * <ul>
 * <li>A term or alias matches case-insensitively where it does not touch an ASCII letter or digit on either side
 * ({@code (?<![A-Za-z0-9])term(?![A-Za-z0-9])}, the term quoted), so "React" is not found in "Reactive".</li>
 * <li>A keyword is <em>mentioned</em> by a description when its term or an alias appears in it, and <em>found</em> in
 * a resume when one appears in the resume's text.</li>
 * <li>The score is {@code round(100 × weight found ÷ weight mentioned)} over the mentioned keywords, rounded half to
 * even as Python's {@code round} does; {@value #PASS_MARK} or more passes.</li>
 * </ul>
 */
@Component
public class AtsVocabulary {

	/** The lens's pass mark, in percent. */
	public static final int PASS_MARK = 80;

	/** Most important first: weight descending, then term ignoring case. */
	private static final Comparator<AtsKeyword> BY_WEIGHT_THEN_TERM = Comparator
		.comparingInt((AtsKeyword keyword) -> -keyword.weight())
		.thenComparing(keyword -> keyword.term().toLowerCase(Locale.ROOT));

	private final List<Entry> entries;

	private final List<NamedPattern> namedPatterns;

	@Autowired
	AtsVocabulary(CandidateProfile profile) {
		this(profile.ats().keywords());
	}

	public AtsVocabulary(List<AtsKeyword> keywords) {
		this.entries = keywords.stream()
			.map(keyword -> new Entry(keyword, Stream.concat(Stream.of(keyword.term()), keyword.aliases().stream())
				.map(AtsVocabulary::termPattern)
				.toList()))
			.toList();
		this.namedPatterns = keywords.stream()
			.flatMap(keyword -> Stream.concat(Stream.of(keyword.term()), keyword.aliases().stream()))
			.map(name -> new NamedPattern(name, termPattern(name)))
			.toList();
	}

	/** {@code lens.py}'s {@code term_regex}. */
	static Pattern termPattern(String term) {
		return termPattern(term, false);
	}

	/**
	 * {@code lens.py}'s {@code term_regex}, or with {@code caseSensitive} the same whole-term rule matching only the
	 * exact spelling.
	 */
	static Pattern termPattern(String term, boolean caseSensitive) {
		return Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(term) + "(?![A-Za-z0-9])",
				caseSensitive ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}

	/**
	 * Every keyword's term and aliases, each with its pattern, in a fixed order: the skill dictionary weighs its matches
	 * against these (CAP-20). Scoring does not use it.
	 */
	List<NamedPattern> namedPatterns() {
		return namedPatterns;
	}

	/** The keywords {@code description} mentions, most important first. */
	public List<AtsKeyword> mentionedIn(String description) {
		if (description == null) {
			return List.of();
		}
		return entries.stream().filter(entry -> entry.in(description)).map(Entry::keyword).sorted(BY_WEIGHT_THEN_TERM)
			.toList();
	}

	/**
	 * Each of {@code mentioned} found or missing in {@code resumeText}, and the weighted score.
	 * @param mentioned at least one keyword of this vocabulary
	 */
	public Coverage coverage(List<AtsKeyword> mentioned, String resumeText) {
		if (mentioned.isEmpty()) {
			throw new IllegalArgumentException("no mentioned keywords to score");
		}
		List<KeywordResult> results = new ArrayList<>();
		int total = 0;
		int found = 0;
		for (AtsKeyword keyword : mentioned.stream().sorted(BY_WEIGHT_THEN_TERM).toList()) {
			boolean has = entry(keyword).in(resumeText);
			results.add(new KeywordResult(keyword, has));
			total += keyword.weight();
			found += has ? keyword.weight() : 0;
		}
		int score = (int) Math.rint(100.0 * found / total);
		return new Coverage(score, score >= PASS_MARK, List.copyOf(results));
	}

	private Entry entry(AtsKeyword keyword) {
		return entries.stream()
			.filter(entry -> entry.keyword().equals(keyword))
			.findFirst()
			.orElseThrow(() -> new IllegalArgumentException("not in the vocabulary: " + keyword.term()));
	}

	/** The weighted score, 0–100, whether it reaches the pass mark, and each mentioned keyword, most important first. */
	public record Coverage(int score, boolean pass, List<KeywordResult> keywords) {
	}

	public record KeywordResult(AtsKeyword keyword, boolean found) {
	}

	/** A keyword's term or alias and its {@link #termPattern}. */
	record NamedPattern(String name, Pattern pattern) {
	}

	private record Entry(AtsKeyword keyword, List<Pattern> patterns) {

		boolean in(String text) {
			return text != null && patterns.stream().anyMatch(pattern -> pattern.matcher(text).find());
		}

	}

}
