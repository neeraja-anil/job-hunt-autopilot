package com.jobhunt.ats.scan;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.jobhunt.ats.scan.AtsVocabulary.Coverage;
import com.jobhunt.ats.scan.AtsVocabulary.KeywordResult;
import com.jobhunt.ats.scan.AtsVocabulary.NamedPattern;
import com.jobhunt.ats.scan.SkillDictionary.Skill;
import com.jobhunt.profile.CandidateProfile.AtsKeyword;
import com.jobhunt.profile.CandidateProfile.Fact;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Tailoring suggestions for one scan (CAP-21): which of the job's missing skills the profile backs and can go in the
 * resume, which are real gaps, and which keywords the resume already has to lead with. Suggestions only: nothing is
 * generated, stored or changed, and the same coverage, gaps and profile always give the same suggestions.
 * <ul>
 * <li>The names in a fact are found as {@link SkillDictionary#gaps} finds them in a description: vocabulary names
 * (whole terms, ignoring case) and dictionary names ({@link Skill#factPatterns}: exact spelling for case-sensitive
 * skills, never a resume-only short form such as "Go", also with a version number right after them) in one pool,
 * where the longest match wins (equal length: the vocabulary's) and hides every shorter one it touches. So "REST
 * Assured" does not name REST, and "Spring Boot" does not name Spring. A vocabulary name that equals, ignoring case, a
 * name of a case-sensitive dictionary skill matches only in that skill's spelling, so "the rest of the rota" does not
 * name a REST keyword.</li>
 * <li>A missing skill is <em>backed</em> when a fact names it: a keyword through a found name that is its term or
 * alias, or a dictionary name of a skill with one of those names (ignoring case); a dictionary skill through a found
 * name of its own, or a vocabulary name equal to one of its names (ignoring case). The first such fact, in profile
 * order, is cited with the earliest such name in it, as the fact spells it, so a backing that came through a profile
 * alias ("caching" for Redis) can be judged.</li>
 * <li>Placement, from the cited fact: once the names found in it and the words "and", "or", "with", "plus", "in" and
 * "using" (any case) are taken out, at most {@value #MAX_LIST_WORDS} words with letters left make it a list of skills
 * ({@link Placement#SKILLS}); more describe work ({@link Placement#SKILLS_AND_EXPERIENCE}).</li>
 * <li>An unbacked missing skill is a real gap, never suggested for the resume.</li>
 * <li>Order: missing keywords first (weight descending, then term), then the skill gaps in their own order. Lead with:
 * the keywords found, weight descending then term, at most {@value #MAX_LEAD_WITH}.</li>
 * </ul>
 */
@Schema(name = "Tailoring",
		description = "Suggestions for tailoring the resume to this job; nothing is changed. Given for SCANNED and NO_KNOWN_KEYWORDS, all lists empty otherwise")
record Tailoring(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
		description = "Missing keywords, then skill gaps, that a profile fact names: add them, citing the first such fact in profile order") List<Addition> add,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Missing keywords, then skill gaps, that no profile fact names: learn them or leave them out") List<Gap> gaps,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				description = "Keywords found in the resume to lead with in its summary: weight descending, then term, at most five; empty unless SCANNED") List<String> leadWith) {

	/** The description of a scan's {@code tailoring} field, the same on the posting match and the scanner. */
	static final String FIELD_DESCRIPTION = "Suggestions for tailoring the resume from the profile's facts: filled for SCANNED and NO_KNOWN_KEYWORDS (nothing to lead with there), all lists empty otherwise. They never change the score, pass, keywords, skillGaps or verdict";

	/** No suggestions: the scan has no keyword match or skill gaps to work from. */
	static final Tailoring NONE = new Tailoring(List.of(), List.of(), List.of());

	/** At most this many keywords to lead with. */
	static final int MAX_LEAD_WITH = 5;

	/** A fact with at most this many other words is a list of skills. */
	static final int MAX_LIST_WORDS = 2;

	/** Words that join skills in a list, so they do not count as other words. */
	private static final Set<String> JOINERS = Set.of("and", "or", "with", "plus", "in", "using");

	/** Every dictionary name with its fact pattern, in a fixed order. */
	private static final List<DictionaryName> DICTIONARY_NAMES = SkillDictionary.SKILLS.stream()
		.flatMap(skill -> skill.factPatterns().stream().map(pattern -> new DictionaryName(skill, pattern)))
		.toList();

	/** Lower-cased name → the exact spellings case-sensitive dictionary skills give it. */
	private static final Map<String, List<String>> CASED_SPELLINGS = SkillDictionary.SKILLS.stream()
		.filter(Skill::caseSensitive)
		.flatMap(skill -> skill.names().stream())
		.collect(Collectors.groupingBy(name -> name.toLowerCase(Locale.ROOT), TreeMap::new, Collectors.toList()));

	/** Longest first, the vocabulary before the dictionary at equal length, then leftmost, then by text. */
	private static final Comparator<Found> LONGEST_FIRST = Comparator
		.comparingInt((Found found) -> found.start() - found.end())
		.thenComparing(found -> found.skill() != null)
		.thenComparingInt(Found::start)
		.thenComparing(Found::text);

	private static final Pattern WHITESPACE = Pattern.compile("\\s+");

	/** Not a letter or a digit, at either end of a word. */
	private static final Pattern EDGE_PUNCTUATION = Pattern.compile("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$");

	Tailoring {
		add = List.copyOf(add);
		gaps = List.copyOf(gaps);
		leadWith = List.copyOf(leadWith);
	}

	/**
	 * @param coverage the keyword match; {@code null} when the description mentions no known keyword
	 * @param skillGaps {@link SkillDictionary#gaps}, in its order
	 * @param facts the profile's facts, in profile order
	 * @throws IllegalStateException when a skill gap is not a dictionary term
	 */
	static Tailoring of(Coverage coverage, List<String> skillGaps, List<Fact> facts, AtsVocabulary vocabulary) {
		List<KeywordResult> keywords = coverage == null ? List.of() : coverage.keywords();
		List<NamedPattern> vocabularyNames = factPatterns(vocabulary);
		Map<Fact, List<Found>> found = new LinkedHashMap<>();
		facts.forEach(fact -> found.put(fact, namesIn(fact.text(), vocabularyNames)));
		List<Addition> add = new ArrayList<>();
		List<Gap> gaps = new ArrayList<>();
		for (KeywordResult result : keywords) {
			if (!result.found()) {
				AtsKeyword keyword = result.keyword();
				Set<String> names = Stream.concat(Stream.of(keyword.term()), keyword.aliases().stream())
					.map(name -> name.toLowerCase(Locale.ROOT))
					.collect(Collectors.toSet());
				suggest(keyword.term(), Source.KEYWORD, name -> name.vocabularyName() != null
						? names.contains(name.vocabularyName().toLowerCase(Locale.ROOT))
						: name.skill().names().stream().anyMatch(other -> names.contains(other.toLowerCase(Locale.ROOT))),
						found, add, gaps);
			}
		}
		for (String term : skillGaps) {
			Skill skill = SkillDictionary.byTerm(term)
				.orElseThrow(() -> new IllegalStateException("not a dictionary skill: " + term));
			suggest(term, Source.SKILL, name -> name.skill() == skill || name.vocabularyName() != null
					&& skill.names().stream().anyMatch(other -> other.equalsIgnoreCase(name.vocabularyName())), found,
					add, gaps);
		}
		List<String> leadWith = keywords.stream()
			.filter(KeywordResult::found)
			.map(result -> result.keyword().term())
			.limit(MAX_LEAD_WITH)
			.toList();
		return new Tailoring(add, gaps, leadWith);
	}

	private static void suggest(String term, Source source, Predicate<Found> names, Map<Fact, List<Found>> found,
			List<Addition> add, List<Gap> gaps) {
		for (Map.Entry<Fact, List<Found>> fact : found.entrySet()) {
			Optional<Found> first = fact.getValue().stream().filter(names).findFirst();
			if (first.isPresent()) {
				add.add(new Addition(term, source, fact.getKey().id(), fact.getKey().text(), first.get().text(),
						placement(fact.getKey().text(), fact.getValue())));
				return;
			}
		}
		gaps.add(new Gap(term, source));
	}

	/**
	 * The vocabulary's names with the patterns a fact is read with: the scan's own, except that a name equal (ignoring
	 * case) to a case-sensitive dictionary name matches only in that dictionary spelling.
	 */
	private static List<NamedPattern> factPatterns(AtsVocabulary vocabulary) {
		return vocabulary.namedPatterns().stream().map(named -> {
			List<String> spellings = CASED_SPELLINGS.get(named.name().toLowerCase(Locale.ROOT));
			return spellings == null ? named
					: new NamedPattern(named.name(), Pattern.compile("(?<![A-Za-z0-9])(?:"
							+ spellings.stream().map(Pattern::quote).collect(Collectors.joining("|")) + ")(?![A-Za-z0-9])"));
		}).toList();
	}

	/** The names found in {@code text} once overlaps are resolved (see the class comment), leftmost first. */
	private static List<Found> namesIn(String text, List<NamedPattern> vocabularyNames) {
		List<Found> all = new ArrayList<>();
		for (NamedPattern name : vocabularyNames) {
			Matcher matcher = name.pattern().matcher(text);
			while (matcher.find()) {
				all.add(new Found(matcher.start(), matcher.end(), matcher.group(), name.name(), null));
			}
		}
		for (DictionaryName name : DICTIONARY_NAMES) {
			Matcher matcher = name.pattern().matcher(text);
			while (matcher.find()) {
				all.add(new Found(matcher.start(), matcher.end(), matcher.group(), null, name.skill()));
			}
		}
		all.sort(LONGEST_FIRST);
		BitSet taken = new BitSet(text.length());
		List<Found> kept = new ArrayList<>();
		for (Found found : all) {
			if (taken.get(found.start(), found.end()).isEmpty()) {
				taken.set(found.start(), found.end());
				kept.add(found);
			}
		}
		kept.sort(Comparator.comparingInt(Found::start));
		return kept;
	}

	/** Where a skill a fact backs goes: see the class comment. */
	static Placement placement(String factText, AtsVocabulary vocabulary) {
		return placement(factText, namesIn(factText, factPatterns(vocabulary)));
	}

	private static Placement placement(String factText, List<Found> names) {
		StringBuilder rest = new StringBuilder(factText);
		names.forEach(name -> {
			for (int index = name.start(); index < name.end(); index++) {
				rest.setCharAt(index, ' ');
			}
		});
		long words = WHITESPACE.splitAsStream(rest)
			.map(word -> EDGE_PUNCTUATION.matcher(word).replaceAll(""))
			.filter(word -> word.codePoints().anyMatch(Character::isLetter))
			.filter(word -> !JOINERS.contains(word.toLowerCase(Locale.ROOT)))
			.count();
		return words <= MAX_LIST_WORDS ? Placement.SKILLS : Placement.SKILLS_AND_EXPERIENCE;
	}

	private record DictionaryName(Skill skill, Pattern pattern) {
	}

	/** A name found in a fact: {@code vocabularyName} for a vocabulary name, else the dictionary {@code skill}. */
	private record Found(int start, int end, String text, String vocabularyName, Skill skill) {
	}

	/** A missing skill the profile backs. */
	@Schema(name = "TailoringAddition",
			description = "A missing keyword or skill gap that a profile fact names, with that fact and where to put it in the resume")
	record Addition(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
			description = "The missing skill: a keyword's term or a skill gap, as the scan names it") String term,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
					description = "KEYWORD: a missing ATS keyword, so adding it raises the ATS score; SKILL: one of skillGaps, which does not affect the score") Source source,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
					description = "The id of the first profile fact, in profile order, that names it") String factId,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "That fact's text") String factText,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
					description = "The earliest name in that fact that backs it, as the fact spells it: the term, an alias (a profile alias such as caching for Redis) or the name with a version number") String matched,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
					description = "SKILLS: add it to the Skills section (the fact is a list of skills); SKILLS_AND_EXPERIENCE: add it to Skills and mention it in the experience the fact describes") Placement where) {
	}

	/** A missing skill no profile fact names. */
	@Schema(name = "TailoringGap",
			description = "A missing keyword or skill gap that no profile fact names: a real gap, never suggested for the resume")
	record Gap(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
			description = "The missing skill: a keyword's term or a skill gap, as the scan names it") String term,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
					description = "KEYWORD: a missing ATS keyword, which lowers the ATS score; SKILL: one of skillGaps, which does not affect it") Source source) {
	}

	/** Where a missing skill comes from. */
	enum Source {

		/** A keyword of the ATS vocabulary the resume lacks: adding it raises the score. */
		KEYWORD,

		/** A dictionary skill from {@code skillGaps}: it does not affect the score. */
		SKILL

	}

	/** Where to put a backed skill. */
	enum Placement {

		/** The fact is a list of skills: add it to the Skills section. */
		SKILLS,

		/** The fact describes work: add it to Skills, and mention it in the experience the fact describes. */
		SKILLS_AND_EXPERIENCE

	}

}
