package com.jobhunt.ats.scan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;

import com.jobhunt.ats.scan.AtsVocabulary.Coverage;
import com.jobhunt.ats.scan.Tailoring.Addition;
import com.jobhunt.ats.scan.Tailoring.Gap;
import com.jobhunt.ats.scan.Tailoring.Placement;
import com.jobhunt.ats.scan.Tailoring.Source;
import com.jobhunt.profile.CandidateProfile.AtsKeyword;
import com.jobhunt.profile.CandidateProfile.Fact;
import org.junit.jupiter.api.Test;

/** Story 25's I/O matrix and the tailoring rules (CAP-21). */
class TailoringTest {

	private static final AtsKeyword JAVA = new AtsKeyword("Java", List.of("Core Java"), 3);

	private static final AtsKeyword REDIS = new AtsKeyword("Redis", List.of("caching"), 2);

	private static final AtsKeyword DOCKER = new AtsKeyword("Docker", List.of("containers"), 2);

	private static final AtsVocabulary VOCABULARY = new AtsVocabulary(List.of(JAVA, REDIS, DOCKER));

	private static final Fact STORES = new Fact("stores", "PostgreSQL, MySQL and Redis.");

	private static final Fact EVENTS = new Fact("events", "Built event pipelines with Apache Kafka for order tracking.");

	private static final Fact LANGUAGES = new Fact("languages", "Services in Golang and Java.");

	/** The keyword match of {@code description} against {@code resume}. */
	private static Coverage coverage(String description, String resume) {
		return VOCABULARY.coverage(VOCABULARY.mentionedIn(description), resume);
	}

	/** The suggestions for skill gaps alone (no known keyword), from {@code facts}. */
	private static Tailoring forGaps(List<String> skillGaps, Fact... facts) {
		return Tailoring.of(null, skillGaps, List.of(facts), VOCABULARY);
	}

	@Test
	void backedKeywordInAListFact() {
		Tailoring tailoring = Tailoring.of(coverage("Java and Redis", "Java"), List.of(), List.of(EVENTS, STORES),
				VOCABULARY);

		assertThat(tailoring.add()).containsExactly(
				new Addition("Redis", Source.KEYWORD, "stores", STORES.text(), "Redis", Placement.SKILLS));
		assertThat(tailoring.gaps()).isEmpty();
	}

	@Test
	void backedSkillInAWorkFact() {
		Tailoring tailoring = Tailoring.of(coverage("Java", "Java"), List.of("Kafka"), List.of(STORES, EVENTS),
				VOCABULARY);

		assertThat(tailoring.add()).containsExactly(new Addition("Kafka", Source.SKILL, "events", EVENTS.text(),
				"Apache Kafka", Placement.SKILLS_AND_EXPERIENCE));
	}

	@Test
	void anUnbackedSkillIsARealGapOnly() {
		Tailoring tailoring = Tailoring.of(coverage("Java and Docker", "Java"), List.of("Terraform"),
				List.of(STORES, EVENTS, LANGUAGES), VOCABULARY);

		assertThat(tailoring.add()).isEmpty();
		assertThat(tailoring.gaps()).containsExactly(new Gap("Docker", Source.KEYWORD),
				new Gap("Terraform", Source.SKILL));
	}

	@Test
	void theFirstBackingFactInProfileOrderIsCited() {
		Fact work = new Fact("cache-work", "Cut page loads in half by putting Redis in front of the catalogue.");

		assertThat(Tailoring.of(coverage("Redis", "Java"), List.of(), List.of(work, STORES), VOCABULARY).add())
			.containsExactly(new Addition("Redis", Source.KEYWORD, "cache-work", work.text(), "Redis",
					Placement.SKILLS_AND_EXPERIENCE));
		assertThat(Tailoring.of(coverage("Redis", "Java"), List.of(), List.of(STORES, work), VOCABULARY).add())
			.containsExactly(new Addition("Redis", Source.KEYWORD, "stores", STORES.text(), "Redis", Placement.SKILLS));
	}

	@Test
	void aKeywordBackedThroughAProfileAliasShowsTheAlias() {
		Fact fact = new Fact("perf", "Added caching to the search service.");

		assertThat(Tailoring.of(coverage("Redis", "Java"), List.of(), List.of(fact), VOCABULARY).add())
			.extracting(Addition::term, Addition::factId, Addition::matched)
			.containsExactly(tuple("Redis", "perf", "caching"));
	}

	@Test
	void leadWithTheFiveHighestFoundKeywords() {
		AtsVocabulary vocabulary = new AtsVocabulary(List.of(new AtsKeyword("Spring", List.of(), 3),
				new AtsKeyword("Java", List.of(), 3), new AtsKeyword("SQL", List.of(), 2),
				new AtsKeyword("Kafka", List.of(), 2), new AtsKeyword("AWS", List.of(), 2),
				new AtsKeyword("Linux", List.of(), 1), new AtsKeyword("Git", List.of(), 1),
				new AtsKeyword("Docker", List.of(), 2)));
		String all = "Spring, Java, SQL, Kafka, AWS, Linux, Git, Docker";
		Coverage coverage = vocabulary.coverage(vocabulary.mentionedIn(all), "Spring Java SQL Kafka AWS Linux Git");

		Tailoring tailoring = Tailoring.of(coverage, List.of(), List.of(), vocabulary);

		assertThat(tailoring.leadWith()).containsExactly("Java", "Spring", "AWS", "Kafka", "SQL");
		assertThat(tailoring.gaps()).as("Docker is missing and unbacked")
			.containsExactly(new Gap("Docker", Source.KEYWORD));
	}

	@Test
	void noKnownKeywordsGivesAdditionsAndGapsButNothingToLeadWith() {
		Tailoring tailoring = forGaps(List.of("Golang", "Terraform"), STORES, LANGUAGES);

		assertThat(tailoring.add()).containsExactly(
				new Addition("Golang", Source.SKILL, "languages", LANGUAGES.text(), "Golang", Placement.SKILLS));
		assertThat(tailoring.gaps()).containsExactly(new Gap("Terraform", Source.SKILL));
		assertThat(tailoring.leadWith()).isEmpty();
	}

	@Test
	void unscoredHasNoSuggestions() {
		assertThat(Tailoring.NONE.add()).isEmpty();
		assertThat(Tailoring.NONE.gaps()).isEmpty();
		assertThat(Tailoring.NONE.leadWith()).isEmpty();
		assertThat(Tailoring.of(null, List.of(), List.of(STORES), VOCABULARY)).isEqualTo(Tailoring.NONE);
	}

	@Test
	void anExactNameInAFactBacksTheSkill() {
		assertThat(forGaps(List.of("Golang"), LANGUAGES).add()).extracting(Addition::term, Addition::matched)
			.containsExactly(tuple("Golang", "Golang"));
		assertThat(forGaps(List.of("Golang"), new Fact("lower", "Services in golang.")).add())
			.extracting(Addition::matched)
			.as("a skill that is not case-sensitive matches in any case, shown as the fact spells it")
			.containsExactly("golang");
	}

	@Test
	void aVersionNumberRightAfterTheNameStillBacksIt() {
		Fact versioned = new Fact("lang", "python3 and C++17.");

		assertThat(forGaps(List.of("Python", "C++"), versioned).add())
			.extracting(Addition::term, Addition::matched, Addition::where)
			.containsExactly(tuple("Python", "python3", Placement.SKILLS), tuple("C++", "C++17", Placement.SKILLS));
	}

	@Test
	void aShortFormIsNotEnough() {
		Tailoring go = forGaps(List.of("Golang"), new Fact("languages", "Services in Go and Java."),
				new Fact("launch", "Led the Go-live."));

		assertThat(go.add()).isEmpty();
		assertThat(go.gaps()).containsExactly(new Gap("Golang", Source.SKILL));
	}

	@Test
	void anEnglishWordInAFactDoesNotBackACaseSensitiveSkill() {
		Tailoring tailoring = forGaps(List.of("REST", "Spring", "React"),
				new Fact("rota", "Covered the rest of the on-call rota."),
				new Fact("intake", "Joined in the spring and helped the team react to incidents."));

		assertThat(tailoring.add()).isEmpty();
		assertThat(tailoring.gaps()).extracting(Gap::term).containsExactly("REST", "Spring", "React");
		assertThat(forGaps(List.of("REST"), new Fact("apis", "Designed REST APIs for partners.")).add())
			.extracting(Addition::matched)
			.as("the exact spelling backs it; the longest name at the earliest place is shown")
			.containsExactly("REST APIs");
	}

	@Test
	void anEnglishWordInAFactDoesNotBackACaseSensitiveKeyword() {
		AtsVocabulary vocabulary = new AtsVocabulary(List.of(new AtsKeyword("Java", List.of(), 3),
				new AtsKeyword("REST", List.of(), 2), new AtsKeyword("Spring", List.of(), 2)));
		Coverage coverage = vocabulary.coverage(vocabulary.mentionedIn("Java, REST and Spring"), "Java");

		Tailoring english = Tailoring.of(coverage, List.of(), List.of(
				new Fact("rota", "Covered the rest of the on-call rota."),
				new Fact("intake", "Joined in the spring and helped the team react to incidents."),
				new Fact("boot", "Services in Spring Boot.")), vocabulary);
		Tailoring exact = Tailoring.of(coverage, List.of(),
				List.of(new Fact("apis", "Designed REST APIs and Spring services.")), vocabulary);

		assertThat(english.add()).isEmpty();
		assertThat(english.gaps()).containsExactly(new Gap("REST", Source.KEYWORD), new Gap("Spring", Source.KEYWORD));
		assertThat(exact.add()).extracting(Addition::term, Addition::matched)
			.as("a dictionary name of the same skill backs the keyword")
			.containsExactly(tuple("REST", "REST APIs"), tuple("Spring", "Spring"));
		assertThat(Tailoring.placement("Java for the rest.", vocabulary)).as("for, the, rest: rest is a word")
			.isEqualTo(Placement.SKILLS_AND_EXPERIENCE);
	}

	@Test
	void theLongerNameInAFactWins() {
		Tailoring tailoring = forGaps(List.of("REST", "Spring", "Spring Boot"),
				new Fact("tests", "API tests in REST Assured."), new Fact("services", "Services in Spring Boot."));

		assertThat(tailoring.add()).extracting(Addition::term, Addition::factId, Addition::matched)
			.containsExactly(tuple("Spring Boot", "services", "Spring Boot"));
		assertThat(tailoring.gaps()).extracting(Gap::term).containsExactly("REST", "Spring");
	}

	@Test
	void aProfileAliasEqualToADictionaryNameBacksTheKeyword() {
		AtsVocabulary vocabulary = new AtsVocabulary(List.of(new AtsKeyword("AWS", List.of("Azure"), 2)));
		Coverage coverage = vocabulary.coverage(vocabulary.mentionedIn("AWS"), "Java");

		assertThat(Tailoring.of(coverage, List.of(), List.of(new Fact("cloud", "Deployed on Azure.")), vocabulary)
			.add()).extracting(Addition::term, Addition::matched).containsExactly(tuple("AWS", "Azure"));
	}

	@Test
	void theEarliestNameInTheFactIsShown() {
		Fact fact = new Fact("java", "Core Java, then Java 17.");

		assertThat(Tailoring.of(coverage("Java", "Python"), List.of(), List.of(fact), VOCABULARY).add())
			.extracting(Addition::matched)
			.containsExactly("Core Java");
	}

	@Test
	void placementTakesOutVocabularyAliases() {
		assertThat(Tailoring.placement("Core Java, caching and containers for search.", VOCABULARY))
			.as("for, search")
			.isEqualTo(Placement.SKILLS);
	}

	@Test
	void aVocabularyAndADictionaryNameOnTheSameSpanCountOnce() {
		Fact fact = new Fact("ops", "Docker and Redis for teams.");

		assertThat(Tailoring.placement(fact.text(), VOCABULARY)).as("for, teams").isEqualTo(Placement.SKILLS);
		assertThat(Tailoring.of(null, List.of("Docker"), List.of(fact), VOCABULARY).add())
			.as("the vocabulary's Docker wins the span and still backs the dictionary's Docker")
			.containsExactly(new Addition("Docker", Source.SKILL, "ops", fact.text(), "Docker", Placement.SKILLS));
	}

	@Test
	void javaScriptDoesNotBackJava() {
		AtsVocabulary vocabulary = new AtsVocabulary(List.of(new AtsKeyword("Java", List.of(), 3)));
		Fact web = new Fact("web", "Built dashboards in JavaScript.");

		Tailoring keyword = Tailoring.of(vocabulary.coverage(vocabulary.mentionedIn("Java"), "Python"), List.of(),
				List.of(web), vocabulary);
		Tailoring skill = forGaps(List.of("Java"), web);

		assertThat(keyword.add()).isEmpty();
		assertThat(keyword.gaps()).containsExactly(new Gap("Java", Source.KEYWORD));
		assertThat(skill.add()).isEmpty();
		assertThat(skill.gaps()).containsExactly(new Gap("Java", Source.SKILL));
	}

	@Test
	void aSkillGapThatIsNotADictionaryTermFailsLoudly() {
		assertThatThrownBy(() -> forGaps(List.of("Apache Kafka"), EVENTS)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("Apache Kafka");
	}

	@Test
	void missingKeywordsComeBeforeSkillGapsEachInTheirOwnOrder() {
		Fact all = new Fact("all", "Docker, Redis, Terraform and Kafka.");

		Tailoring tailoring = Tailoring.of(coverage("Redis, Docker, Java", "Java"), List.of("Terraform", "Kafka"),
				List.of(all), VOCABULARY);

		assertThat(tailoring.add()).extracting(Addition::term).containsExactly("Docker", "Redis", "Terraform", "Kafka");
		assertThat(tailoring.leadWith()).containsExactly("Java");
	}

	@Test
	void placementCountsTheWordsLeftOnceNamesAndJoinersAreTakenOut() {
		assertThat(Tailoring.placement("Java 8, 17 and 21 with Spring Boot, Hibernate and Docker.", VOCABULARY))
			.isEqualTo(Placement.SKILLS);
		assertThat(Tailoring.placement("Tests with JUnit, Mockito or Jest, plus Cypress using Docker.", VOCABULARY))
			.isEqualTo(Placement.SKILLS);
		assertThat(Tailoring.placement("Expert in Kafka and Redis.", VOCABULARY)).as("one word left")
			.isEqualTo(Placement.SKILLS);
		assertThat(Tailoring.placement("Designs Kafka pipelines.", VOCABULARY)).as("two words left")
			.isEqualTo(Placement.SKILLS);
		assertThat(Tailoring.placement("Designs and builds Kafka pipelines.", VOCABULARY)).as("three words left")
			.isEqualTo(Placement.SKILLS_AND_EXPERIENCE);
	}

	@Test
	void aCapitalisedJoinerIsStillAJoiner() {
		assertThat(Tailoring.placement("Using Kafka for messaging.", VOCABULARY)).as("for, messaging")
			.isEqualTo(Placement.SKILLS);
		assertThat(forGaps(List.of("Kafka"), new Fact("msg", "Using Kafka for messaging.")).add())
			.extracting(Addition::where)
			.containsExactly(Placement.SKILLS);
	}

	@Test
	void placementDoesNotTakeOutEnglishWordsAsSkillNames() {
		assertThat(Tailoring.placement("Covered the rest with Kafka.", VOCABULARY))
			.as("covered, the, rest are words: REST is case-sensitive")
			.isEqualTo(Placement.SKILLS_AND_EXPERIENCE);
		assertThat(Tailoring.placement("Go and Kafka at launch.", VOCABULARY)).as("Go is a word in a fact")
			.isEqualTo(Placement.SKILLS_AND_EXPERIENCE);
	}

	@Test
	void theSameInputsGiveTheSameSuggestions() {
		Coverage coverage = coverage("Java, Redis and Docker", "Java");
		List<Fact> facts = List.of(STORES, EVENTS, LANGUAGES);

		assertThat(Tailoring.of(coverage, List.of("Kafka", "Golang"), facts, VOCABULARY))
			.isEqualTo(Tailoring.of(coverage, List.of("Kafka", "Golang"), facts, VOCABULARY));
	}

}
