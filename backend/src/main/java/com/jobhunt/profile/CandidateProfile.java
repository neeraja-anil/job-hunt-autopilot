package com.jobhunt.profile;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The candidate profile (AD-12), read once at startup from {@code config/candidate-profile.yaml}. It is the single
 * source of truth for search links, the rule prefilter and scoring. Immutable: inject this bean to read it; to change
 * a setting, edit the file and restart. Only the {@code profile} module reads the file.
 *
 * @param version SHA-256 (hex) of the file's bytes, so a draft can record which profile it was made with (AD-11)
 * @param facts canonical, grounded statements that drafts cite by id; never pay figures
 * @param searchTerms broad search terms for source queries and search links, in file order; never empty
 * @param exclude deterministic and semantic exclusions
 * @param experienceYears the experience band, judged by Claude in the full score
 * @param payFloorLpa drop only when a posting's stated maximum pay is below this
 * @param locations where remote and on-site/hybrid roles are accepted
 * @param thresholds score cut-offs, 0–100
 * @param keywordScoring what the free keyword scoring engine counts; {@link KeywordScoring#DEFAULTS} when the file
 * has no {@code keyword_scoring} section
 * @param signature the lines (phone, LinkedIn URL…) that end an application email after the name, in file order;
 * empty when the file has none. Inserted by code only, never sent to Claude
 * @param ats the ATS keyword vocabulary (CAP-18); {@link Ats#EMPTY} when the file has no {@code ats} section
 * @param availability when the candidate can join, as every application email must say it (such as "can join in 30
 * days"); a draft whose body does not contain it, ignoring case, fails its checks
 */
public record CandidateProfile(String version, List<Fact> facts, List<String> searchTerms, Exclusions exclude,
		ExperienceRange experienceYears, BigDecimal payFloorLpa, Locations locations, Thresholds thresholds,
		KeywordScoring keywordScoring, List<String> signature, Ats ats, String availability) {

	/** At most this many signature lines. */
	public static final int MAX_SIGNATURE_LINES = 5;

	/** At most this many characters in {@code availability}. */
	public static final int MAX_AVAILABILITY_LENGTH = 80;

	/** A profile with no ATS vocabulary. */
	public CandidateProfile(String version, List<Fact> facts, List<String> searchTerms, Exclusions exclude,
			ExperienceRange experienceYears, BigDecimal payFloorLpa, Locations locations, Thresholds thresholds,
			KeywordScoring keywordScoring, List<String> signature, String availability) {
		this(version, facts, searchTerms, exclude, experienceYears, payFloorLpa, locations, thresholds, keywordScoring,
				signature, Ats.EMPTY, availability);
	}

	/** A profile with no signature and no ATS vocabulary. */
	public CandidateProfile(String version, List<Fact> facts, List<String> searchTerms, Exclusions exclude,
			ExperienceRange experienceYears, BigDecimal payFloorLpa, Locations locations, Thresholds thresholds,
			KeywordScoring keywordScoring, String availability) {
		this(version, facts, searchTerms, exclude, experienceYears, payFloorLpa, locations, thresholds, keywordScoring,
				List.of(), Ats.EMPTY, availability);
	}

	public CandidateProfile {
		Objects.requireNonNull(version, "version");
		facts = List.copyOf(facts);
		searchTerms = List.copyOf(searchTerms);
		Objects.requireNonNull(exclude, "exclude");
		Objects.requireNonNull(experienceYears, "experienceYears");
		Objects.requireNonNull(payFloorLpa, "payFloorLpa");
		Objects.requireNonNull(locations, "locations");
		Objects.requireNonNull(thresholds, "thresholds");
		Objects.requireNonNull(keywordScoring, "keywordScoring");
		signature = signature == null ? List.of() : List.copyOf(signature);
		ats = ats == null ? Ats.EMPTY : ats;
		Objects.requireNonNull(availability, "availability");
	}

	/** The fact with that id; {@code null} when there is none. */
	public Fact fact(String id) {
		return facts.stream().filter(fact -> fact.id().equals(id)).findFirst().orElse(null);
	}

	/** A grounded statement about the candidate, cited by {@code id} (AD-11). */
	public record Fact(String id, String text) {

		public Fact {
			Objects.requireNonNull(id, "id");
			Objects.requireNonNull(text, "text");
		}

	}

	/**
	 * @param company companies never applied to (normalized comparison is the caller's job)
	 * @param titleTerms terms matched against titles on whole words, case-insensitive; never contains "senior"
	 * @param semantic hard disqualifiers given to Claude in the full score
	 */
	public record Exclusions(List<String> company, List<String> titleTerms, List<String> semantic) {

		public Exclusions {
			company = List.copyOf(company);
			titleTerms = List.copyOf(titleTerms);
			semantic = List.copyOf(semantic);
		}

	}

	/** Inclusive experience band in years; {@code min <= max}. */
	public record ExperienceRange(int min, int max) {
	}

	/**
	 * @param remote which remote roles are accepted
	 * @param onsiteHybrid places where on-site or hybrid roles are accepted, in file order
	 * @param linkedinGeoIds LinkedIn's numeric {@code geoId} for some {@code onsiteHybrid} places, keyed by the place
	 * exactly as listed there, in file order; empty when the file has no {@code linkedin_geo_ids} map
	 * @param baseCity the city the candidate lives in, as the profile spells it (never a country, region or state): an
	 * on-site posting there gets "happy to work from the &lt;base city&gt; office"
	 */
	public record Locations(RemoteScope remote, List<String> onsiteHybrid, Map<String, String> linkedinGeoIds,
			String baseCity) {

		/** Places with no LinkedIn geoIds. */
		public Locations(RemoteScope remote, List<String> onsiteHybrid, String baseCity) {
			this(remote, onsiteHybrid, Map.of(), baseCity);
		}

		public Locations {
			Objects.requireNonNull(remote, "remote");
			Objects.requireNonNull(baseCity, "baseCity");
			onsiteHybrid = List.copyOf(onsiteHybrid);
			Map<String, String> geoIds = new LinkedHashMap<>();
			if (linkedinGeoIds != null) {
				linkedinGeoIds.forEach((place, geoId) -> geoIds.put(Objects.requireNonNull(place, "linkedinGeoIds place"),
						Objects.requireNonNull(geoId, "linkedinGeoIds geoId")));
			}
			linkedinGeoIds = Collections.unmodifiableMap(geoIds);
		}

		/** The LinkedIn geoId for {@code place}, or {@code null} when it has none. */
		public String linkedinGeoId(String place) {
			return linkedinGeoIds.get(place);
		}

	}

	public enum RemoteScope {

		/** Remote roles in any country; restrictions that exclude India are rejected. */
		ANY

	}

	/**
	 * @param prelim minimum preliminary score (title, company and location only), 0–100
	 * @param full minimum full score (from a full description), 0–100
	 */
	public record Thresholds(int prelim, int full) {
	}

	/**
	 * The keyword engine's lists (the keyword counterparts of {@code exclude.semantic}, applied only by that engine).
	 * @param skills each one found in a description, as a whole word or phrase, adds to the keyword score
	 * @param negativeTitleTerms a title containing one, as a whole word, is excluded
	 * @param negativeUnlessJava a title containing one, as a whole word, is excluded unless it also has the whole
	 * word "Java" ("Java / JavaScript Developer" is kept, "JavaScript Developer" is not)
	 */
	public record KeywordScoring(List<String> skills, List<String> negativeTitleTerms, List<String> negativeUnlessJava) {

		/** The built-in lists, used when the profile has no {@code keyword_scoring} section or omits one of them. */
		public static final KeywordScoring DEFAULTS = new KeywordScoring(
				List.of("Java", "Spring Boot", "Spring", "Spring MVC", "Spring Data", "JPA", "Hibernate", "Spring Batch",
						"Microservices", "REST", "Kafka", "MQTT", "SQL", "Oracle", "PostgreSQL", "MongoDB", "React",
						"TypeScript", "Angular", "GraphQL", "Docker", "Kubernetes", "Maven", "Jenkins", "Git", "Linux",
						"JUnit", "Mockito", "AWS"),
				List.of("QA", "SDET", "Tester", "Test Automation", "Selenium", "Data Scientist"),
				List.of("JavaScript", "Node.js", "Python", "iOS", "Android", ".NET", "PHP", "Golang", "Ruby"));

		public KeywordScoring {
			skills = List.copyOf(skills);
			negativeTitleTerms = List.copyOf(negativeTitleTerms);
			negativeUnlessJava = List.copyOf(negativeUnlessJava);
		}

	}

	/**
	 * The ATS keyword vocabulary (CAP-18), copied once from the resume-pipeline skill's {@code target.json}. Separate
	 * from {@link KeywordScoring#skills()}, which only the free scoring engine reads.
	 * @param keywords the entries in file order; no two share a term, ignoring case
	 */
	public record Ats(List<AtsKeyword> keywords) {

		/** No vocabulary: the profile has no {@code ats} section. */
		public static final Ats EMPTY = new Ats(List.of());

		public Ats {
			keywords = List.copyOf(keywords);
		}

	}

	/**
	 * One ATS keyword.
	 * @param term the keyword as the report names it
	 * @param aliases other spellings that count as the same keyword; may be empty
	 * @param weight {@value #MUST_HAVE} must-have, {@value #STRONG} strong, {@value #NICE} nice to have
	 */
	public record AtsKeyword(String term, List<String> aliases, int weight) {

		public static final int NICE = 1;

		public static final int STRONG = 2;

		public static final int MUST_HAVE = 3;

		public AtsKeyword {
			Objects.requireNonNull(term, "term");
			aliases = List.copyOf(aliases);
			if (weight < NICE || weight > MUST_HAVE) {
				throw new IllegalArgumentException("weight must be 1, 2 or 3, not " + weight);
			}
		}

	}

}
