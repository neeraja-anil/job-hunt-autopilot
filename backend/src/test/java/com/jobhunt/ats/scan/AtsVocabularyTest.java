package com.jobhunt.ats.scan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.jobhunt.ats.scan.AtsVocabulary.Coverage;
import com.jobhunt.ats.scan.AtsVocabulary.KeywordResult;
import com.jobhunt.profile.CandidateProfile.AtsKeyword;
import com.jobhunt.profile.internal.TestProfiles;
import org.junit.jupiter.api.Test;

/** The resume-pipeline lens's matching and scoring rules, ported. */
class AtsVocabularyTest {

	static final AtsKeyword JAVA = new AtsKeyword("Java", List.of("Core Java", "J2EE"), 3);

	static final AtsKeyword SPRING_BOOT = new AtsKeyword("Spring Boot", List.of("SpringBoot", "Spring framework"), 3);

	static final AtsKeyword KAFKA = new AtsKeyword("Apache Kafka", List.of("Kafka"), 2);

	static final AtsKeyword REDIS = new AtsKeyword("Redis", List.of(), 2);

	static final AtsKeyword CI_CD = new AtsKeyword("CI/CD", List.of("Jenkins"), 2);

	static final AtsKeyword REACT = new AtsKeyword("React", List.of("React.js", "ReactJS"), 1);

	static final AtsVocabulary VOCABULARY = new AtsVocabulary(List.of(REACT, REDIS, JAVA, KAFKA, SPRING_BOOT, CI_CD));

	@Test
	void aTermMatchesIgnoringCaseAsAWholeTerm() {
		assertThat(VOCABULARY.mentionedIn("We use JAVA daily")).containsExactly(JAVA);
		assertThat(VOCABULARY.mentionedIn("Java/Kotlin, (Redis)")).containsExactly(JAVA, REDIS);
		assertThat(VOCABULARY.mentionedIn("JavaScript only")).isEmpty();
		assertThat(VOCABULARY.mentionedIn("Java8 or Java2")).as("a digit touching the term blocks it").isEmpty();
		assertThat(VOCABULARY.mentionedIn("myJava")).isEmpty();
	}

	@Test
	void reactIsNotFoundInReactive() {
		assertThat(VOCABULARY.mentionedIn("Build reactive systems with Reactive Streams")).isEmpty();
		assertThat(VOCABULARY.mentionedIn("Build with react.")).containsExactly(REACT);
	}

	@Test
	void anAliasCountsAsItsKeyword() {
		assertThat(VOCABULARY.mentionedIn("SpringBoot services")).containsExactly(SPRING_BOOT);
		assertThat(VOCABULARY.coverage(List.of(SPRING_BOOT), "Built on the Spring framework").keywords())
			.containsExactly(new KeywordResult(SPRING_BOOT, true));
		assertThat(VOCABULARY.mentionedIn("ReactJS front end")).containsExactly(REACT);
	}

	@Test
	void termsWithPunctuationAreMatchedLiterally() {
		assertThat(VOCABULARY.mentionedIn("A CI/CD pipeline")).containsExactly(CI_CD);
		assertThat(VOCABULARY.mentionedIn("A CI CD pipeline")).isEmpty();
		assertThat(VOCABULARY.mentionedIn("React.js apps")).containsExactly(REACT);
	}

	@Test
	void mentionedKeywordsComeByWeightThenTerm() {
		assertThat(VOCABULARY.mentionedIn("React, Redis, Kafka, Spring Boot and Java"))
			.containsExactly(JAVA, SPRING_BOOT, KAFKA, REDIS, REACT);
	}

	@Test
	void theScoreIsWeightFoundOverWeightMentioned() {
		List<AtsKeyword> mentioned = VOCABULARY.mentionedIn("Java, Kafka and Redis");

		Coverage coverage = VOCABULARY.coverage(mentioned, "Java 17 and Redis caching");

		assertThat(coverage.score()).isEqualTo(71);
		assertThat(coverage.pass()).isFalse();
		assertThat(coverage.keywords()).containsExactly(new KeywordResult(JAVA, true), new KeywordResult(KAFKA, false),
				new KeywordResult(REDIS, true));
	}

	@Test
	void eightyPercentPasses() {
		// Weights 3 + 3 + 2 + 2 = 10; missing Redis (2) leaves 8 of 10.
		Coverage coverage = VOCABULARY.coverage(List.of(JAVA, SPRING_BOOT, KAFKA, REDIS), "Java, Spring Boot, Kafka");

		assertThat(coverage.score()).isEqualTo(80);
		assertThat(coverage.pass()).isTrue();
		assertThat(VOCABULARY.coverage(List.of(JAVA), "Java").score()).isEqualTo(100);
	}

	@Test
	void roundsHalfToEvenAsPythonDoes() {
		AtsKeyword nice = new AtsKeyword("Linux", List.of(), 1);
		List<AtsKeyword> eightWeights = List.of(nice, new AtsKeyword("A1", List.of(), 1), new AtsKeyword("B1",
				List.of(), 2), new AtsKeyword("C1", List.of(), 2), new AtsKeyword("D1", List.of(), 2));
		AtsVocabulary vocabulary = new AtsVocabulary(eightWeights);

		// 1 of 8 = 12.5%: Python's round(12.5) is 12.
		assertThat(vocabulary.coverage(eightWeights, "Linux").score()).isEqualTo(12);
	}

	@Test
	void anEmptyVocabularyMentionsNothing() {
		assertThat(new AtsVocabulary(List.of()).mentionedIn("Java, Kafka")).isEmpty();
	}

	@Test
	void theSeededVocabularyKeepsTheLensRules() {
		AtsVocabulary seeded = new AtsVocabulary(TestProfiles.load().ats().keywords());

		assertThat(seeded.mentionedIn("Reactive programming")).extracting(AtsKeyword::term).doesNotContain("React");
		assertThat(seeded.mentionedIn("SpringBoot")).extracting(AtsKeyword::term).containsExactly("Spring Boot");
		assertThat(seeded.coverage(seeded.mentionedIn("SpringBoot"), "Spring framework").score()).isEqualTo(100);
		assertThat(seeded.mentionedIn("Spring Batch jobs")).extracting(AtsKeyword::term)
			.as("Spring Batch is not Spring Boot")
			.containsExactly("Spring Batch");
		assertThat(seeded.mentionedIn("Spring Security")).extracting(AtsKeyword::term).doesNotContain("Spring Boot");
		assertThat(seeded.coverage(seeded.mentionedIn("Spring Boot"), "Spring Batch, Spring Security").score())
			.as("a resume naming only Spring Batch lacks Spring Boot")
			.isZero();
	}

}
