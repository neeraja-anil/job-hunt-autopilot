package com.jobhunt.scoring.score;

import static com.jobhunt.scoring.score.Postings.posting;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.CandidateProfile.KeywordScoring;
import com.jobhunt.profile.internal.TestProfiles;
import com.jobhunt.scoring.ExperienceFit;
import com.jobhunt.scoring.ScoreKind;
import com.jobhunt.scoring.ScoringEngine;
import com.jobhunt.sourcing.DropReason;
import com.jobhunt.sourcing.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The keyword engine's arithmetic, one test per I/O matrix row of story 6b, against the test profile. */
class KeywordScorerTest {

	private static final CandidateProfile PROFILE = TestProfiles.load();

	private final KeywordScorer scorer = new KeywordScorer(PROFILE);

	@Test
	void strongMatchScores100() {
		ScoreResult score = scorer.score(posting().title("Java Backend Developer")
			.description("Java, Spring Boot, Kafka, REST and Microservices on Docker. 3-5 years of experience.")
			.build());

		assertThat(score.engine()).isEqualTo(ScoringEngine.KEYWORD);
		assertThat(score.kind()).isEqualTo(ScoreKind.FULL);
		assertThat(score.score()).as("40 + 40 (capped) + 20").isEqualTo(100);
		assertThat(score.disqualifier()).isNull();
		assertThat(score.experienceFit()).isEqualTo(ExperienceFit.WITHIN);
		assertThat(score.model()).isNull();
		assertThat(score.inputTokens()).isZero();
		assertThat(score.outputTokens()).isZero();
		assertThat(score.summary())
			.isEqualTo("Title matches “Java Backend Developer”; 6 of your skills; asks 3–5 years.");
		assertThat(score.insights()).containsExactly("Title matches your search term “Java Backend Developer” (40/40)",
				"Your skills in the description: Java, Spring Boot, Microservices, REST, Kafka, Docker (40/40)",
				"Asks 3–5 years, within your 2–6 years (20/20)");
		assertThat(decision(score)).isEqualTo(new Decision(Stage.SCORED, null));
	}

	@Test
	void javaTitleWithFewSkills() {
		ScoreResult score = scorer.score(
				posting().title("Senior Java Engineer").description("Java and SQL. 4+ years in backend work.").build());

		assertThat(score.score()).as("30 + 16 + 20").isEqualTo(66);
		assertThat(score.summary()).isEqualTo("Title mentions Java; 2 of your skills; asks 4+ years.");
		assertThat(score.insights()).containsExactly("Title mentions Java (30/40)",
				"Your skills in the description: Java, SQL (16/40)", "Asks 4+ years, within your 2–6 years (20/20)");
		assertThat(decision(score)).isEqualTo(new Decision(Stage.SCORED, null));
	}

	@Test
	void genericTitleIsBelowThreshold() {
		ScoreResult score = scorer
			.score(posting().title("Software Engineer").description("React front ends. 8+ years required.").build());

		assertThat(score.score()).as("15 + 8 + 0").isEqualTo(23);
		assertThat(score.experienceFit()).isEqualTo(ExperienceFit.ABOVE);
		assertThat(score.insights()).contains("Asks 8+ years, above your 2–6 years (0/20)");
		assertThat(decision(score)).isEqualTo(new Decision(Stage.DROPPED, DropReason.BELOW_THRESHOLD));
	}

	@Test
	void aJavaAndJavaScriptTitleIsNotDisqualified() {
		ScoreResult score = scorer.score(posting().title("Java / JavaScript Full Stack Developer").build());

		assertThat(score.disqualifier()).isNull();
		assertThat(score.insights()).first().isEqualTo("Title mentions Java (30/40)");
	}

	@Test
	void aJavaScriptOnlyTitleIsExcluded() {
		ScoreResult score = scorer.score(posting().title("JavaScript Developer").build());

		assertThat(score.disqualifier()).isEqualTo("JavaScript");
		assertThat(score.summary()).endsWith("; excluded: title has “JavaScript”.");
		assertThat(score.insights()).last().isEqualTo("Title has the excluded term “JavaScript”, so it is dropped");
		assertThat(decision(score)).isEqualTo(new Decision(Stage.DROPPED, DropReason.EXCLUDED));
	}

	@Test
	void aQaTitleIsExcludedEvenWithJava() {
		CandidateProfile qa = withKeywordScoring(new KeywordScoring(KeywordScoring.DEFAULTS.skills(), List.of("qa"),
				KeywordScoring.DEFAULTS.negativeUnlessJava()));

		ScoreResult score = new KeywordScorer(qa).score(posting().title("QA Automation Engineer (Java)").build());

		assertThat(score.disqualifier()).isEqualTo("qa");
		assertThat(decision(score)).isEqualTo(new Decision(Stage.DROPPED, DropReason.EXCLUDED));
		assertThat(scorer.score(posting().title("QA Automation Engineer (Java)").build()).disqualifier())
			.as("the built-in list").isEqualTo("QA");
	}

	@Test
	void preliminarySearchTermTitleDoublesTo80() {
		ScoreResult score = scorer.score(posting().title("Java Developer").description(null).build());

		assertThat(score.kind()).isEqualTo(ScoreKind.PRELIM);
		assertThat(score.score()).isEqualTo(80);
		assertThat(score.experienceFit()).isNull();
		assertThat(score.summary()).isEqualTo("Title matches “Java Developer”; no description yet.");
		assertThat(score.insights()).containsExactly(
				"Title matches your search term “Java Developer” (40/40, doubled with no description)",
				"No description yet: skills and experience not checked");
		assertThat(decision(score)).isEqualTo(new Decision(Stage.PRELIM_SCORED, null));
	}

	@Test
	void preliminaryJavaTitleQualifiesAndAGenericOneIsDropped() {
		ScoreResult java = scorer.score(posting().title("Java Engineer").description(null).build());
		ScoreResult generic = scorer.score(posting().title("Product Engineer").description(null).build());
		ScoreResult none = scorer.score(posting().title("Civil Site Supervisor").description(null).build());

		assertThat(java.score()).isEqualTo(60);
		assertThat(decision(java)).isEqualTo(new Decision(Stage.PRELIM_SCORED, null));
		assertThat(generic.score()).isEqualTo(30);
		assertThat(decision(generic)).isEqualTo(new Decision(Stage.DROPPED, DropReason.BELOW_THRESHOLD));
		assertThat(none.score()).isZero();
	}

	@Test
	void aPreliminaryNegativeTitleIsExcluded() {
		ScoreResult score = scorer.score(posting().title("Python Developer").description(null).build());

		assertThat(score.disqualifier()).isEqualTo("Python");
		assertThat(decision(score)).isEqualTo(new Decision(Stage.DROPPED, DropReason.EXCLUDED));
	}

	@ParameterizedTest(name = "{0}: {1}")
	@CsvSource(delimiter = '|', value = { //
			"Java Developer | 40", // a search term
			"Senior Java Developer (Payments) | 40", // a longer search term
			"java-developer | 40", // punctuation ignored
			"Software Engineer | 15", // "Senior Software Engineer" is a term, but only as a whole phrase
			"Senior Java Engineer | 30", "JAVA engineer | 30", //
			"JavaScript Engineer | 15", // "JavaScript" is not "Java"
			"SDE | 15", "Programmer | 15", "Backend Lead | 15", "Back-end Lead | 15", "Full-Stack Lead | 15",
			"Fullstack Lead | 15", //
			"Engineering Manager | 0", "Product Designer | 0" })
	void titlePoints(String title, int points) {
		assertThat(scorer.title(title).points()).isEqualTo(points);
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', value = { //
			"Selenium Tester | Tester", //
			"Test Automation Engineer | Test Automation", //
			"SDET II | SDET", //
			"Data Scientist | Data Scientist", //
			"Node.js Developer | Node.js", //
			"ASP.NET Developer | .NET", //
			"iOS Engineer | iOS", //
			"Golang Backend Engineer | Golang" })
	void negativeTitleTerms(String title, String term) {
		assertThat(scorer.score(posting().title(title).build()).disqualifier()).isEqualTo(term);
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', value = { //
			"Java Developer (Python a plus)", //
			"Java Android Developer", //
			"Product Engineer", //
			"Rubyist Wanted", // whole words only
			"Senior QAnalyst" })
	void titlesWithNoNegativeTerm(String title) {
		assertThat(scorer.score(posting().title(title).build()).disqualifier()).isNull();
	}

	@Test
	void skillsAreWholeWordsAndAShorterSkillInsideALongerOneCountsOnce() {
		assertThat(scorer.skillsIn("Spring Boot, Spring Data JPA, and PostgreSQL. JavaScript, RESTful, GitHub."))
			.containsExactly("Spring Boot", "Spring Data", "JPA", "PostgreSQL");
		assertThat(scorer.skillsIn("Spring Boot and plain Spring.")).containsExactly("Spring Boot", "Spring");
		assertThat(scorer.skillsIn("JAVA, java and Java")).containsExactly("Java");
		assertThat(scorer.skillsIn("Nothing relevant here.")).isEmpty();
	}

	@Test
	void allCapsAndCommonWordSkillsMatchOnlyInTheirOwnCase() {
		assertThat(scorer.skillsIn("REST APIs on AWS with SQL")).containsExactly("REST", "SQL", "AWS");
		assertThat(scorer.skillsIn("the rest of the team, aws and sql chores")).isEmpty();
		assertThat(scorer.skillsIn("React front ends, Oracle, Git and Spring")).containsExactly("Spring", "Oracle",
				"React", "Git");
		assertThat(scorer.skillsIn("react quickly in spring 2027; an oracle of git commands")).isEmpty();
		assertThat(scorer.skillsIn("spring boot, hibernate and junit")).as("other skills ignore case")
			.containsExactly("Spring Boot", "Hibernate", "JUnit");
		assertThat(KeywordScorer.caseSensitive("REST")).isTrue();
		assertThat(KeywordScorer.caseSensitive("Spring Boot")).isFalse();
	}

	@Test
	void nonBreakingSpacesCountAsSpaces() {
		ScoreResult score = scorer.score(posting().title("Java\u00a0Backend Developer")
			.description("Spring\u00a0Boot services. 3\u00a0years of experience.")
			.build());

		assertThat(score.insights()).containsExactly("Title matches your search term “Java Backend Developer” (40/40)",
				"Your skills in the description: Spring Boot (8/40)", "Asks 3 years, within your 2–6 years (20/20)");
	}

	@Test
	void experienceWithACueWinsOverAnEarlierCompanyAge() {
		assertThat(scorer.experience("Founded over 25 years in business, we are growing. You need 3-5 years of"
				+ " experience in Java.").summary()).isEqualTo("asks 3–5 years");
		assertThat(scorer.experience("For 20 years we have built banks. Experience of 4 years in Spring.").summary())
			.isEqualTo("asks 4 years");
		assertThat(scorer.experience("25 years in business. 3+ years of relevant work.").summary())
			.as("a cue in the next sentence belongs to it").isEqualTo("asks 3+ years");
		assertThat(scorer.experience("A 30 years old firm. Hiring for 2 years.").summary())
			.as("no cue: the first").isEqualTo("asks 30 years");
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', value = { "Test-Automation Engineer | Test Automation",
			"Test/Automation Engineer | Test Automation", "Data-Scientist | Data Scientist" })
	void multiWordNegativeTermsIgnorePunctuation(String title, String term) {
		assertThat(scorer.score(posting().title(title).build()).disqualifier()).isEqualTo(term);
	}

	@Test
	void skillsWrapAcrossLinesAndListAtMostSix() {
		ScoreResult score = scorer.score(posting().title("Java Developer")
			.description("Java, Spring\nBoot, Hibernate, Kafka, MQTT, Oracle, MongoDB, Docker and AWS.")
			.build());

		assertThat(score.insights()).contains(
				"Your skills in the description: Java, Spring Boot, Hibernate, Kafka, MQTT, Oracle and 3 more (40/40)");
		assertThat(score.summary()).contains("; 9 of your skills; experience not stated.");
	}

	@ParameterizedTest(name = "{0}")
	@CsvSource(delimiter = '|', value = { //
			"3-5 years of Java | 20 | WITHIN | asks 3–5 years", //
			"3 – 5 yrs | 20 | WITHIN | asks 3–5 years", //
			"2 to 4 years | 20 | WITHIN | asks 2–4 years", //
			"6+ years | 20 | WITHIN | asks 6+ years", //
			"2.5 years | 20 | WITHIN | asks 2.5 years", //
			"1 year of Java | 10 | BELOW | asks 1 year", //
			"0-2 years | 10 | BELOW | asks 0–2 years", //
			"7+ years | 0 | ABOVE | asks 7+ years", //
			"at least 12 years, including 5+ years leading | 0 | ABOVE | asks 12 years", //
			"Join a team of 40 engineers | 10 | NOT_STATED | experience not stated", //
			"Java 17 and 1M+ requests a day | 10 | NOT_STATED | experience not stated" })
	void experience(String description, int points, ExperienceFit fit, String summary) {
		KeywordScorer.Experience experience = scorer.experience(description);

		assertThat(experience.points()).isEqualTo(points);
		assertThat(experience.fit()).isEqualTo(fit);
		assertThat(experience.summary()).isEqualTo(summary);
	}

	@Test
	void anEmptyListMeansNothingCounts() {
		KeywordScorer bare = new KeywordScorer(withKeywordScoring(new KeywordScoring(List.of(), List.of(), List.of())));

		ScoreResult score = bare.score(posting().title("JavaScript Developer").description("Java. 3 years.").build());

		assertThat(score.disqualifier()).isNull();
		assertThat(score.score()).as("15 + 0 + 20").isEqualTo(35);
		assertThat(score.insights()).contains("None of your skills found in the description (0/40)");
		assertThat(score.summary()).contains("none of your skills");
	}

	private static Decision decision(ScoreResult score) {
		return Decision.of(score.kind(), score.score(), score.disqualified(), PROFILE.thresholds());
	}

	private static CandidateProfile withKeywordScoring(KeywordScoring keywordScoring) {
		return new CandidateProfile(PROFILE.version(), PROFILE.facts(), PROFILE.searchTerms(), PROFILE.exclude(),
				PROFILE.experienceYears(), PROFILE.payFloorLpa(), PROFILE.locations(), PROFILE.thresholds(),
				keywordScoring, PROFILE.availability());
	}

}
