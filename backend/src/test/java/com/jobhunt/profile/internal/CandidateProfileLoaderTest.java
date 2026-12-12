package com.jobhunt.profile.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.Ats;
import com.jobhunt.profile.CandidateProfile.AtsKeyword;
import com.jobhunt.profile.CandidateProfile.ExperienceRange;
import com.jobhunt.profile.CandidateProfile.KeywordScoring;
import com.jobhunt.profile.CandidateProfile.Locations;
import com.jobhunt.profile.CandidateProfile.RemoteScope;
import com.jobhunt.profile.CandidateProfile.Thresholds;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class CandidateProfileLoaderTest {

	/** The committed profile, as the app reads it from {@code backend/}. */
	/** The committed example profile, the one a new user copies (the user's own is not in git). */
	static final Path SHIPPED = Path.of("../config/candidate-profile.example.yaml");

	private static final String VALID = """
			facts:
			  - id: java
			    text: Java 17 with Spring Boot.
			  - id: notice
			    text: Can join immediately.
			search_terms:
			  - Java Developer
			  - Spring Boot Developer
			exclude:
			  company:
			    - Example Tech
			  title_terms:
			    - intern
			    - lead
			  semantic:
			    - Python-only role
			experience_years:
			  min: 2
			  max: 6
			pay_floor_lpa: 7
			locations:
			  remote: any
			  base_city: Kochi
			  onsite_hybrid:
			    - Kochi
			    - Bangalore
			availability: can join immediately
			thresholds:
			  prelim: 40
			  full: 60
			""";

	@TempDir
	Path dir;

	@Test
	void loadsTheShippedProfile() {
		CandidateProfile profile = CandidateProfileLoader.load(SHIPPED);

		assertThat(profile.searchTerms()).contains("Java Developer", "Java Backend Developer", "Java Backend Engineer",
				"Senior Java Developer")
			.doesNotHaveDuplicates()
			.allSatisfy(term -> assertThat(term).doesNotContain("/"));
		assertThat(profile.facts()).isNotEmpty().allSatisfy(fact -> {
			assertThat(fact.id()).matches("[a-z0-9-]+");
			assertThat(fact.text()).doesNotContainIgnoringCase("LPA").doesNotContainIgnoringCase("CTC");
		});
		assertThat(profile.exclude().company()).containsExactly("Example Tech");
		assertThat(profile.exclude().titleTerms()).isNotEmpty()
			.noneSatisfy(term -> assertThat(term).containsIgnoringCase("senior"));
		assertThat(profile.exclude().semantic()).isNotEmpty();
		// The user tunes experience, pay floor, locations and thresholds by editing the file; the loader's own
		// validation covers their ranges, so only their presence is checked here.
		assertThat(profile.experienceYears()).isNotNull();
		assertThat(profile.payFloorLpa()).isNotNull();
		assertThat(profile.locations().onsiteHybrid()).isNotEmpty().doesNotHaveDuplicates();
		assertThat(profile.thresholds()).isNotNull();
		assertThat(profile.keywordScoring().skills()).isNotEmpty();
		assertThat(profile.version()).matches("[0-9a-f]{64}");
	}

	@Test
	void bothProfileFilesSpellOutTheBuiltInKeywordScoringLists() {
		assertThat(CandidateProfileLoader.load(SHIPPED).keywordScoring()).isEqualTo(KeywordScoring.DEFAULTS);
		assertThat(TestProfiles.load().keywordScoring()).isEqualTo(KeywordScoring.DEFAULTS);
	}

	@Test
	void withoutAKeywordScoringSectionTheBuiltInListsApply() throws IOException {
		assertThat(VALID).doesNotContain("keyword_scoring");

		assertThat(CandidateProfileLoader.load(write(VALID)).keywordScoring()).isEqualTo(KeywordScoring.DEFAULTS);
		assertThat(KeywordScoring.DEFAULTS.skills()).contains("Java", "Spring Boot", "AWS").hasSize(29);
		assertThat(KeywordScoring.DEFAULTS.negativeTitleTerms()).containsExactly("QA", "SDET", "Tester",
				"Test Automation", "Selenium", "Data Scientist");
		assertThat(KeywordScoring.DEFAULTS.negativeUnlessJava()).containsExactly("JavaScript", "Node.js", "Python",
				"iOS", "Android", ".NET", "PHP", "Golang", "Ruby");
	}

	@Test
	void readsTheKeywordScoringSectionAndDefaultsAListItOmits() throws IOException {
		CandidateProfile profile = CandidateProfileLoader.load(write(VALID + """
				keyword_scoring:
				  skills:
				    - Java
				    - " Spring Boot "
				  negative_title_terms: []
				"""));

		assertThat(profile.keywordScoring()).isEqualTo(new KeywordScoring(List.of("Java", "Spring Boot"), List.of(),
				KeywordScoring.DEFAULTS.negativeUnlessJava()));
	}

	@Test
	void withoutAnAtsSectionTheVocabularyIsEmpty() throws IOException {
		assertThat(VALID).doesNotContain("ats:");

		assertThat(CandidateProfileLoader.load(write(VALID)).ats()).isEqualTo(Ats.EMPTY);
		assertThat(CandidateProfileLoader.load(write(VALID + "ats:\n")).ats()).isEqualTo(Ats.EMPTY);
	}

	@Test
	void readsTheAtsVocabularyWithOptionalAliases() throws IOException {
		CandidateProfile profile = CandidateProfileLoader.load(write(VALID + """
				ats:
				  keywords:
				    - term: " Spring Boot "
				      aliases: [SpringBoot, Spring framework]
				      weight: 3
				    - term: MySQL
				      aliases: []
				      weight: 2
				    - term: GraphQL
				      weight: 1
				"""));

		assertThat(profile.ats().keywords()).containsExactly(
				new AtsKeyword("Spring Boot", List.of("SpringBoot", "Spring framework"), 3),
				new AtsKeyword("MySQL", List.of(), 2), new AtsKeyword("GraphQL", List.of(), 1));
	}

	/** The seed: target.json's base list plus its backend and full-stack lists, one entry per term. */
	@Test
	void bothProfileFilesCarryTheSeededAtsVocabulary() {
		for (CandidateProfile profile : List.of(CandidateProfileLoader.load(SHIPPED), TestProfiles.load())) {
			List<AtsKeyword> keywords = profile.ats().keywords();
			assertThat(keywords).hasSize(41);
			assertThat(keywords).first().isEqualTo(new AtsKeyword("Java", List.of("Core Java", "Java 17", "Java 8", "J2EE"), 3));
			assertThat(keywords).as("without the bare 'Spring' alias, removed by the user")
				.contains(new AtsKeyword("Spring Boot", List.of("SpringBoot", "Spring framework"), 3));
			assertThat(keywords).as("the full-stack list's weight wins over the base list's")
				.contains(new AtsKeyword("React", List.of("React.js", "ReactJS"), 3),
						new AtsKeyword("TypeScript", List.of(), 3))
				.as("terms only the full-stack list has")
				.contains(new AtsKeyword("JavaScript", List.of("ES6"), 2), new AtsKeyword("Responsive design",
						List.of("responsive"), 1));
			assertThat(keywords).extracting(keyword -> keyword.term().toLowerCase(java.util.Locale.ROOT))
				.doesNotHaveDuplicates();
		}
	}

	@Test
	void withoutLinkedInGeoIdsNoPlaceHasOne() throws IOException {
		assertThat(VALID).doesNotContain("linkedin_geo_ids");

		CandidateProfile profile = CandidateProfileLoader.load(write(VALID));

		assertThat(profile.locations().linkedinGeoIds()).isEmpty();
		assertThat(profile.locations().linkedinGeoId("Kochi")).isNull();
		assertThat(CandidateProfileLoader.load(write(geoBlockOnly())).locations().linkedinGeoIds()).isEmpty();
	}

	@Test
	void readsLinkedInGeoIdsAsNumbersOrQuotedDigits() throws IOException {
		CandidateProfile profile = CandidateProfileLoader
			.load(write(VALID.replace("    - Bangalore\n", geoBlock("Kochi: 100100512") + "    Bangalore: \"105214831\"\n")));

		assertThat(profile.locations().linkedinGeoIds()).containsExactly(entry("Kochi", "100100512"),
				entry("Bangalore", "105214831"));
		assertThat(profile.locations().linkedinGeoId("Kochi")).isEqualTo("100100512");
		assertThat(CandidateProfileLoader.load(write(VALID.replace("    - Bangalore\n", geoBlock("Kochi: 9876543210"))))
			.locations()
			.linkedinGeoIds()).as("an unquoted 10-digit value, read by YAML as a long")
			.containsExactly(entry("Kochi", "9876543210"));
		assertThat(CandidateProfileLoader.load(write(VALID.replace("    - Bangalore\n", geoBlock("Kochi: 123456789012"))))
			.locations()
			.linkedinGeoIds()).as("12 digits, the most allowed").containsExactly(entry("Kochi", "123456789012"));
		assertThatThrownBy(() -> profile.locations().linkedinGeoIds().clear())
			.isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	void bothProfileFilesCarryTheSeededLinkedInGeoIds() {
		CandidateProfile shipped = CandidateProfileLoader.load(SHIPPED);

		assertThat(shipped.locations().linkedinGeoIds()).containsExactly(entry("Kochi", "100100512"),
				entry("Bangalore", "105214831"), entry("Thiruvananthapuram", "109045472"),
				entry("Hyderabad", "105556991"));
		assertThat(shipped.locations().onsiteHybrid()).as("places still without a geoId").contains("Kerala", "Mumbai");
		assertThat(TestProfiles.load().locations().linkedinGeoIds()).containsExactly(entry("Kochi", "100100512"),
				entry("Bangalore", "105214831"));
	}

	@Test
	void aLeadingZeroGeoIdIsRefusedWithTheRule() throws IOException {
		Path invalid = write(VALID.replace("    - Bangalore\n", geoBlock("Kochi: \"0123\"")));

		assertThatThrownBy(() -> CandidateProfileLoader.load(invalid))
			.hasMessageContaining("'locations.linkedin_geo_ids.Kochi' must be a LinkedIn geoId of 1–12 digits, no leading zero");
	}

	@Test
	void locationsRefuseANullGeoIdPlaceOrValue() {
		Map<String, String> nullValue = new HashMap<>();
		nullValue.put("Kochi", null);
		Map<String, String> nullPlace = new HashMap<>();
		nullPlace.put(null, "100100512");

		assertThatThrownBy(() -> new Locations(RemoteScope.ANY, List.of("Kochi"), nullValue, "Kochi"))
			.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> new Locations(RemoteScope.ANY, List.of("Kochi"), nullPlace, "Kochi"))
			.isInstanceOf(NullPointerException.class);
	}

	@Test
	void aGeoIdForAnUnknownPlaceFailsStartupNamingTheKey() throws IOException {
		Path invalid = write(VALID.replace("    - Bangalore\n", geoBlock("Pune: 123")));

		new ApplicationContextRunner().withUserConfiguration(ProfileConfiguration.class)
			.withPropertyValues("jobhunt.profile.path=" + invalid)
			.run(context -> {
				assertThat(context).hasFailed();
				assertThat(context.getStartupFailure()).rootCause()
					.isInstanceOf(InvalidCandidateProfileException.class)
					.hasMessageContaining("'locations.linkedin_geo_ids.Pune' is not one of locations.onsite_hybrid's");
			});
	}

	@Test
	void theSignatureIsOptionalAndReadLineByLine() throws IOException {
		assertThat(CandidateProfileLoader.load(write(VALID)).signature()).isEmpty();
		assertThat(CandidateProfileLoader.load(write(VALID + "signature:\n")).signature()).isEmpty();
		assertThat(CandidateProfileLoader.load(SHIPPED).signature()).as("commented out until filled in").isEmpty();

		CandidateProfile profile = CandidateProfileLoader.load(write(VALID + """
				signature:
				  - " +91 98470 12345 "
				  - https://www.linkedin.com/in/asha-menon
				"""));

		assertThat(profile.signature()).containsExactly("+91 98470 12345", "https://www.linkedin.com/in/asha-menon");
	}

	@Test
	void rejectsABlankTooLongPayMentioningOrBracedSignature() throws IOException {
		Path blank = write(VALID + "signature:\n  - \"  \"\n");
		Path six = write(VALID + "signature:\n  - a\n  - b\n  - c\n  - d\n  - e\n  - f\n");
		Path pay = write(VALID + "signature:\n  - Current CTC on request\n");
		Path braces = write(VALID + "signature:\n  - +91 98470 12345\n  - \"{first_name}\"\n");

		assertThatThrownBy(() -> CandidateProfileLoader.load(blank)).hasMessageContaining("'signature[0]' must not be blank");
		assertThatThrownBy(() -> CandidateProfileLoader.load(six)).hasMessageContaining("at most 5");
		assertThatThrownBy(() -> CandidateProfileLoader.load(pay)).hasMessageContaining("'signature[0]' must not contain pay");
		assertThatThrownBy(() -> CandidateProfileLoader.load(braces))
			.hasMessageContaining("'signature[1]' must not contain { or }");
	}

	@Test
	void readsEveryKeyOfAValidProfile() throws IOException {
		CandidateProfile profile = CandidateProfileLoader.load(write(VALID));

		assertThat(profile.facts()).extracting(CandidateProfile.Fact::id).containsExactly("java", "notice");
		assertThat(profile.searchTerms()).containsExactly("Java Developer", "Spring Boot Developer");
		assertThat(profile.exclude().titleTerms()).containsExactly("intern", "lead");
		assertThat(profile.exclude().semantic()).containsExactly("Python-only role");
		assertThat(profile.locations().onsiteHybrid()).containsExactly("Kochi", "Bangalore");
		assertThat(profile.locations().baseCity()).isEqualTo("Kochi");
		assertThat(profile.availability()).isEqualTo("can join immediately");
	}

	@Test
	void readsTheBaseCityAndAvailabilityAsSpelledStripped() throws IOException {
		CandidateProfile profile = CandidateProfileLoader.load(write(VALID.replace("base_city: Kochi", "base_city: \" Bengaluru \"")
			.replace("availability: can join immediately", "availability: \" Can join in 30 days \"")));

		assertThat(profile.locations().baseCity()).isEqualTo("Bengaluru");
		assertThat(profile.availability()).isEqualTo("Can join in 30 days");
		assertThat(CandidateProfileLoader.load(write(VALID.replace("availability: can join immediately",
				"availability: " + "a".repeat(CandidateProfile.MAX_AVAILABILITY_LENGTH))))
			.availability()).as("80 characters, the most allowed").hasSize(80);
	}

	@Test
	void bothProfileFilesKeepTheOriginalBaseCityAndAvailability() {
		for (CandidateProfile profile : List.of(CandidateProfileLoader.load(SHIPPED), TestProfiles.load())) {
			assertThat(profile.locations().baseCity()).isEqualTo("Kochi");
			assertThat(profile.availability()).isEqualTo("can join immediately");
		}
	}

	@Test
	void aBaseCityWithSeveralPartsIsRefusedAskingForOneCity() throws IOException {
		Path invalid = write(VALID.replace("base_city: Kochi", "base_city: Kochi, Kerala"));

		assertThatThrownBy(() -> CandidateProfileLoader.load(invalid))
			.hasMessageContaining("'locations.base_city' must be one city, e.g. Kochi")
			.hasMessageContaining("('Kochi, Kerala')");
	}

	@Test
	void theBaseCitysInnerSpacesAreCollapsed() throws IOException {
		CandidateProfile profile = CandidateProfileLoader
			.load(write(VALID.replace("base_city: Kochi", "base_city: \"  New   Delhi \"")));

		assertThat(profile.locations().baseCity()).isEqualTo("New Delhi");
		assertThat(CandidateProfileLoader.load(write(VALID.replace("base_city: Kochi", "base_city: Navi-Mumbai")))
			.locations()
			.baseCity()).as("an unspaced hyphen is part of a name").isEqualTo("Navi-Mumbai");
	}

	@Test
	void aStateAsTheBaseCityFailsStartupNamingTheKey() throws IOException {
		Path invalid = write(VALID.replace("base_city: Kochi", "base_city: Kerala"));

		new ApplicationContextRunner().withUserConfiguration(ProfileConfiguration.class)
			.withPropertyValues("jobhunt.profile.path=" + invalid)
			.run(context -> {
				assertThat(context).hasFailed();
				assertThat(context.getStartupFailure()).rootCause()
					.isInstanceOf(InvalidCandidateProfileException.class)
					.hasMessageContaining("'locations.base_city' must be a city, not a country, region or state ('Kerala')");
			});
	}

	@Test
	void acceptsTheBoundaryValues() throws IOException {
		String yaml = VALID.replace("prelim: 40", "prelim: 0")
			.replace("full: 60", "full: 100")
			.replace("  min: 2\n  max: 6\n", "  min: 4\n  max: 4\n");
		assertThat(yaml).isNotEqualTo(VALID);

		CandidateProfile profile = CandidateProfileLoader.load(write(yaml));

		assertThat(profile.thresholds()).isEqualTo(new Thresholds(0, 100));
		assertThat(profile.experienceYears()).isEqualTo(new ExperienceRange(4, 4));
	}

	@Test
	void reportsTheLineAndColumnOfAYamlSyntaxError() throws IOException {
		String yaml = VALID.replace("  - Spring Boot Developer\n", "  - \"Spring Boot Developer\n");
		assertThat(yaml).isNotEqualTo(VALID);

		assertThatThrownBy(() -> CandidateProfileLoader.load(write(yaml)))
			.isInstanceOf(InvalidCandidateProfileException.class)
			.hasMessageMatching("(?s).*\\(line \\d+, column \\d+\\).*");
	}

	@Test
	void exposesAnImmutableProfile() throws IOException {
		CandidateProfile profile = CandidateProfileLoader.load(write(VALID));

		assertThatThrownBy(() -> profile.searchTerms().add("x")).isInstanceOf(UnsupportedOperationException.class);
		assertThatThrownBy(() -> profile.locations().onsiteHybrid().clear())
			.isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	void versionChangesWithTheFileContent() throws IOException {
		String first = CandidateProfileLoader.load(write(VALID)).version();
		String edited = CandidateProfileLoader.load(write(VALID.replace("prelim: 40", "prelim: 45"))).version();

		assertThat(edited).isNotEqualTo(first);
	}

	static Stream<Arguments> invalidProfiles() {
		return Stream.of( //
				invalid("senior in title_terms", "    - lead\n", "    - lead\n    - Senior\n", "exclude.title_terms[2]"),
				invalid("senior inside a title term", "    - lead\n", "    - lead\n    - senior engineer\n",
						"exclude.title_terms[2]"),
				invalid("Sr in title_terms", "    - lead\n", "    - lead\n    - Sr\n", "exclude.title_terms[2]"),
				invalid("Sr. in title_terms", "    - lead\n", "    - lead\n    - Sr. Engineer\n",
						"exclude.title_terms[2]"),
				invalid("Snr in title_terms", "    - lead\n", "    - lead\n    - snr\n", "exclude.title_terms[2]"),
				invalid("unknown top-level key", "pay_floor_lpa: 7\n", "pay_floor_lpa: 7\nsalary: 12\n", "salary"),
				invalid("unknown nested key", "  min: 2\n", "  min: 2\n  mid: 4\n", "experience_years.mid"),
				invalid("unknown key in a fact", "    text: Can join immediately.\n",
						"    text: Can join immediately.\n    tags: []\n", "facts[1].tags"),
				invalid("missing top-level key", "pay_floor_lpa: 7\n", "", "pay_floor_lpa"),
				invalid("missing nested key", "  semantic:\n    - Python-only role\n", "", "exclude.semantic"),
				invalid("missing fact text", "    text: Can join immediately.\n", "", "facts[1].text"),
				invalid("empty search_terms", "search_terms:\n  - Java Developer\n  - Spring Boot Developer\n",
						"search_terms: []\n", "search_terms"),
				invalid("blank search term", "  - Spring Boot Developer\n", "  - \" \"\n", "search_terms[1]"),
				invalid("prelim threshold above 100", "prelim: 40", "prelim: 101", "thresholds.prelim"),
				invalid("full threshold below 0", "full: 60", "full: -1", "thresholds.full"),
				invalid("non-numeric threshold", "prelim: 40", "prelim: forty", "thresholds.prelim"),
				invalid("fractional threshold", "prelim: 40", "prelim: 40.5", "thresholds.prelim"),
				invalid("experience min above max", "  min: 2\n  max: 6\n", "  min: 7\n  max: 6\n",
						"experience_years"),
				invalid("negative experience min", "  min: 2\n", "  min: -1\n", "experience_years.min"),
				invalid("negative pay floor", "pay_floor_lpa: 7", "pay_floor_lpa: -1", "pay_floor_lpa"),
				invalid("remote scope other than any", "remote: any", "remote: india", "locations.remote"),
				invalid("missing base city", "  base_city: Kochi\n", "", "locations.base_city"),
				invalid("blank base city", "base_city: Kochi", "base_city: \" \"", "locations.base_city"),
				invalid("a state as the base city", "base_city: Kochi", "base_city: Kerala", "locations.base_city"),
				invalid("a country as the base city", "base_city: Kochi", "base_city: India", "locations.base_city"),
				invalid("a region as the base city", "base_city: Kochi", "base_city: Delhi NCR", "locations.base_city"),
				invalid("punctuation as the base city", "base_city: Kochi", "base_city: \"--\"", "locations.base_city"),
				invalid("city and state as the base city", "base_city: Kochi", "base_city: Kochi, Kerala",
						"locations.base_city"),
				invalid("state and country as the base city", "base_city: Kochi", "base_city: Kerala, India",
						"locations.base_city"),
				invalid("a slash in the base city", "base_city: Kochi", "base_city: India / Remote",
						"locations.base_city"),
				invalid("a bar in the base city", "base_city: Kochi", "base_city: Kochi | Pune", "locations.base_city"),
				invalid("a semicolon in the base city", "base_city: Kochi", "base_city: Kochi; Pune", "locations.base_city"),
				invalid("brackets in the base city", "base_city: Kochi", "base_city: Kochi (Kerala)", "locations.base_city"),
				invalid("a spaced dash in the base city", "base_city: Kochi", "base_city: Kochi - Kerala",
						"locations.base_city"),
				invalid("remote in the base city", "base_city: Kochi", "base_city: Remote Kochi", "locations.base_city"),
				invalid("hybrid in the base city", "base_city: Kochi", "base_city: Hybrid Pune", "locations.base_city"),
				invalid("on-site in the base city", "base_city: Kochi", "base_city: Pune on-site", "locations.base_city"),
				invalid("missing availability", "availability: can join immediately\n", "", "availability"),
				invalid("blank availability", "availability: can join immediately", "availability: \"  \"",
						"availability"),
				invalid("CTC in availability", "availability: can join immediately",
						"availability: can join immediately, CTC negotiable", "availability"),
				invalid("salary in availability", "availability: can join immediately",
						"availability: can join after salary talks", "availability"),
				invalid("LPA in availability", "availability: can join immediately", "availability: can join at 12 LPA",
						"availability"),
				invalid("rupee in availability", "availability: can join immediately",
						"availability: can join for \u20b912,00,000", "availability"),
				invalid("braces in availability", "availability: can join immediately",
						"availability: can join {notice}", "availability"),
				invalid("availability over 80 characters", "availability: can join immediately",
						"availability: " + "a".repeat(81), "availability"),
				invalid("availability on two lines", "availability: can join immediately",
						"availability: \"can join\\nimmediately\"", "availability"),
				invalid("pay figure in a fact", "Can join immediately.", "Current CTC 9.5 LPA.", "facts[1].text"),
				invalid("rupee figure in a fact", "Can join immediately.", "Earns \u20b99,50,000.", "facts[1].text"),
				invalid("lakh figure in a fact", "Can join immediately.", "Earns 9.5 lakh.", "facts[1].text"),
				invalid("lakhs figure in a fact", "Can join immediately.", "Wants 12 lakhs.", "facts[1].text"),
				invalid("INR figure in a fact", "Can join immediately.", "Earns INR 950000.", "facts[1].text"),
				invalid("Rs. figure in a fact", "Can join immediately.", "Earns Rs. 9,50,000.", "facts[1].text"),
				invalid("per annum figure in a fact", "Can join immediately.", "Earns 950000 per annum.",
						"facts[1].text"),
				invalid("salary in a fact", "Can join immediately.", "Salary is negotiable.", "facts[1].text"),
				invalid("repeated fact id", "  - id: notice\n", "  - id: java\n", "facts[1].id"),
				invalid("list where a scalar belongs", "pay_floor_lpa: 7", "pay_floor_lpa: [7]", "pay_floor_lpa"),
				invalid("scalar where a list belongs",
						"search_terms:\n  - Java Developer\n  - Spring Boot Developer\n",
						"search_terms: Java Developer\n", "search_terms"),
				invalid("repeated key", "pay_floor_lpa: 7\n", "pay_floor_lpa: 7\npay_floor_lpa: 8\n",
						"pay_floor_lpa"),
				invalid("blank keyword skill", "  full: 60\n", "  full: 60\nkeyword_scoring:\n  skills:\n    - Java\n    - \" \"\n",
						"keyword_scoring.skills[1]"),
				invalid("null keyword skill", "  full: 60\n", "  full: 60\nkeyword_scoring:\n  skills:\n    -\n",
						"keyword_scoring.skills[0]"),
				invalid("blank negative title term", "  full: 60\n",
						"  full: 60\nkeyword_scoring:\n  negative_title_terms:\n    - \"\"\n",
						"keyword_scoring.negative_title_terms[0]"),
				invalid("blank negative-unless-Java term", "  full: 60\n",
						"  full: 60\nkeyword_scoring:\n  negative_unless_java:\n    - \" \"\n",
						"keyword_scoring.negative_unless_java[0]"),
				invalid("unknown key in keyword_scoring", "  full: 60\n",
						"  full: 60\nkeyword_scoring:\n  weights: []\n", "keyword_scoring.weights"),
				invalid("ATS weight above 3", "  full: 60\n", "  full: 60\n" + ats("Java", "[]", "5"),
						"ats.keywords[0].weight"),
				invalid("ATS weight below 1", "  full: 60\n", "  full: 60\n" + ats("Java", "[]", "0"),
						"ats.keywords[0].weight"),
				invalid("missing ATS weight", "  full: 60\n", "  full: 60\nats:\n  keywords:\n    - term: Java\n",
						"ats.keywords[0].weight"),
				invalid("blank ATS term", "  full: 60\n", "  full: 60\n" + ats("\" \"", "[]", "2"),
						"ats.keywords[0].term"),
				invalid("missing ATS term", "  full: 60\n", "  full: 60\nats:\n  keywords:\n    - weight: 2\n",
						"ats.keywords[0].term"),
				invalid("blank ATS alias", "  full: 60\n", "  full: 60\n" + ats("Java", "[Core Java, \"\"]", "3"),
						"ats.keywords[0].aliases[1]"),
				invalid("repeated ATS term, ignoring case", "  full: 60\n",
						"  full: 60\n" + ats("Java", "[]", "3") + "    - term: JAVA\n      aliases: []\n      weight: 2\n",
						"ats.keywords[1].term"),
				invalid("ATS section without keywords", "  full: 60\n", "  full: 60\nats:\n  terms: []\n",
						"ats.terms"),
				invalid("geoId for a place not in onsite_hybrid", "    - Bangalore\n", geoBlock("Pune: 123"),
						"locations.linkedin_geo_ids.Pune"),
				invalid("geoId place in another case", "    - Bangalore\n", geoBlock("kochi: 100100512"),
						"locations.linkedin_geo_ids.kochi"),
				invalid("geoId of letters", "    - Bangalore\n", geoBlock("Kochi: abc"),
						"locations.linkedin_geo_ids.Kochi"),
				invalid("negative geoId", "    - Bangalore\n", geoBlock("Kochi: -100100512"),
						"locations.linkedin_geo_ids.Kochi"),
				invalid("fractional geoId", "    - Bangalore\n", geoBlock("Kochi: 1001.5"),
						"locations.linkedin_geo_ids.Kochi"),
				invalid("blank geoId", "    - Bangalore\n", geoBlock("Kochi: \" \""),
						"locations.linkedin_geo_ids.Kochi"),
				invalid("missing geoId", "    - Bangalore\n", geoBlock("Kochi:"),
						"locations.linkedin_geo_ids.Kochi"),
				invalid("geoId list", "    - Bangalore\n", geoBlock("Kochi: [1]"),
						"locations.linkedin_geo_ids.Kochi"),
				invalid("geoId with a leading zero", "    - Bangalore\n", geoBlock("Kochi: \"0100100512\""),
						"locations.linkedin_geo_ids.Kochi"),
				invalid("geoId of zeros", "    - Bangalore\n", geoBlock("Kochi: \"00\""),
						"locations.linkedin_geo_ids.Kochi"),
				invalid("geoId of 13 digits", "    - Bangalore\n", geoBlock("Kochi: 1234567890123"),
						"locations.linkedin_geo_ids.Kochi"),
				invalid("unknown key in an ATS entry", "  full: 60\n",
						"  full: 60\n" + ats("Java", "[]", "3") + "      must_have: true\n", "ats.keywords[0].must_have"));
	}

	/** The Bangalore list entry followed by a {@code linkedin_geo_ids} map with one entry. */
	private static String geoBlock(String entry) {
		return "    - Bangalore\n  linkedin_geo_ids:\n    " + entry + "\n";
	}

	/** {@link #VALID} with an empty {@code linkedin_geo_ids} key. */
	private static String geoBlockOnly() {
		return VALID.replace("    - Bangalore\n", "    - Bangalore\n  linkedin_geo_ids:\n");
	}

	/** An {@code ats} section with one entry. */
	private static String ats(String term, String aliases, String weight) {
		return "ats:\n  keywords:\n    - term: " + term + "\n      aliases: " + aliases + "\n      weight: " + weight + "\n";
	}

	@Test
	void aBadAtsWeightNamesTheEntryAndItsTerm() throws IOException {
		Path invalid = write(VALID + ats("Kafka", "[]", "5"));

		assertThatThrownBy(() -> CandidateProfileLoader.load(invalid))
			.isInstanceOf(InvalidCandidateProfileException.class)
			.hasMessageContaining("'ats.keywords[0].weight' (term 'Kafka') must be 1, 2 or 3, not 5");
		new ApplicationContextRunner().withUserConfiguration(ProfileConfiguration.class)
			.withPropertyValues("jobhunt.profile.path=" + invalid)
			.run(context -> assertThat(context).hasFailed());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidProfiles")
	void rejectsAnInvalidProfileNamingTheKey(String scenario, String find, String replace, String key)
			throws IOException {
		String yaml = VALID.replace(find, replace);
		assertThat(yaml).as("fixture edit applied for: %s", scenario).isNotEqualTo(VALID);

		assertThatThrownBy(() -> CandidateProfileLoader.load(write(yaml)))
			.isInstanceOf(InvalidCandidateProfileException.class)
			.hasMessageContaining("'" + key + "'");
	}

	@Test
	void rejectsAnEmptyFile() throws IOException {
		assertThatThrownBy(() -> CandidateProfileLoader.load(write("")))
			.isInstanceOf(InvalidCandidateProfileException.class)
			.hasMessageContaining("empty");
	}

	@Test
	void rejectsAMissingFileNamingTheExampleToCopyAndThePathProperty() {
		assertThatThrownBy(() -> CandidateProfileLoader.load(dir.resolve("nope.yaml")))
			.isInstanceOf(InvalidCandidateProfileException.class)
			.hasMessageContaining("nope.yaml")
			.hasMessageContaining(
					"file not found: copy config/candidate-profile.example.yaml to config/candidate-profile.yaml")
			.hasMessageContaining("jobhunt.profile.path");
		assertThat(SHIPPED).as("the example the message names exists").isRegularFile();
	}

	@Test
	void reportsEveryProblemAtOnce() throws IOException {
		String yaml = VALID.replace("prelim: 40", "prelim: 140").replace("    - lead\n", "    - senior\n");

		assertThatThrownBy(() -> CandidateProfileLoader.load(write(yaml)))
			.isInstanceOf(InvalidCandidateProfileException.class)
			.hasMessageContaining("'thresholds.prelim'")
			.hasMessageContaining("'exclude.title_terms[1]'");
	}

	@Test
	void anInvalidProfileFailsStartupWithAMessageNamingTheKey() throws IOException {
		Path invalid = write(VALID.replace("    - lead\n", "    - Senior\n"));

		new ApplicationContextRunner().withUserConfiguration(ProfileConfiguration.class)
			.withPropertyValues("jobhunt.profile.path=" + invalid)
			.run(context -> {
				assertThat(context).hasFailed();
				assertThat(context.getStartupFailure()).rootCause()
					.isInstanceOf(InvalidCandidateProfileException.class)
					.hasMessageContaining("'exclude.title_terms[1]'")
					.hasMessageContaining("senior");
			});
	}

	@Test
	void theShippedProfileStartsTheProfileModule() {
		new ApplicationContextRunner().withUserConfiguration(ProfileConfiguration.class)
			.withPropertyValues("jobhunt.profile.path=" + SHIPPED)
			.run(context -> assertThat(context).hasNotFailed().hasSingleBean(CandidateProfile.class));
	}

	private Path write(String yaml) throws IOException {
		Path file = Files.createTempFile(dir, "candidate-profile", ".yaml");
		Files.writeString(file, yaml);
		return file;
	}

	private static Arguments invalid(String scenario, String find, String replace, String key) {
		return Arguments.of(scenario, find, replace, key);
	}

}
