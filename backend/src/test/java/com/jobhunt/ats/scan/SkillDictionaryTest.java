package com.jobhunt.ats.scan;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.jobhunt.ats.scan.SkillDictionary.Skill;
import com.jobhunt.profile.CandidateProfile.AtsKeyword;
import com.jobhunt.profile.internal.TestProfiles;
import org.junit.jupiter.api.Test;

/** Story 24's I/O matrix and the dictionary's own rules (CAP-20). */
class SkillDictionaryTest {

	private static final AtsVocabulary JAVA_ONLY = new AtsVocabulary(
			List.of(new AtsKeyword("Java", List.of("Core Java"), 3)));

	private static final AtsVocabulary NONE = new AtsVocabulary(List.of());

	private static List<String> gaps(String description, String resume) {
		return SkillDictionary.gaps(description, resume, JAVA_ONLY);
	}

	@Test
	void gapFound() {
		assertThat(gaps("Kafka for events, Terraform for infra, and more Kafka.", "Java, Spring"))
			.containsExactly("Kafka", "Terraform");
	}

	@Test
	void alreadyInTheResume() {
		assertThat(gaps("Docker and Terraform.", "Built docker images")).containsExactly("Terraform");
	}

	@Test
	void coveredByTheVocabulary() {
		AtsKeyword kafka = new AtsKeyword("Kafka", List.of("Apache Kafka"), 2);
		AtsVocabulary vocabulary = new AtsVocabulary(List.of(kafka));

		assertThat(SkillDictionary.gaps("Apache Kafka for events", "Java", vocabulary)).isEmpty();
		assertThat(vocabulary.mentionedIn("Apache Kafka for events")).as("it stays a missing keyword")
			.containsExactly(kafka);
	}

	@Test
	void anotherSpellingThanTheVocabularysShows() {
		AtsVocabulary postgres = new AtsVocabulary(List.of(new AtsKeyword("PostgreSQL", List.of(), 2)));

		assertThat(SkillDictionary.gaps("Postgres 16", "Java", postgres)).as("the vocabulary matched nothing here")
			.containsExactly("PostgreSQL");
		assertThat(SkillDictionary.gaps("PostgreSQL and Postgres", "Java", postgres))
			.as("the vocabulary matched one of the skill's names: it is a keyword")
			.isEmpty();
		assertThat(SkillDictionary.gaps("PostgreSQL 16", "Java", NONE)).containsExactly("PostgreSQL");
	}

	@Test
	void theLongerMatchWins() {
		assertThat(gaps("Spring Boot services", "Java")).containsExactly("Spring Boot");
		assertThat(gaps("Spring Boot and Spring", "Java")).as("each mention counted once")
			.containsExactly("Spring", "Spring Boot");
		assertThat(gaps("Spring Boot", "Spring Boot")).isEmpty();
	}

	@Test
	void theLongerNameWinsAcrossBothLists() {
		AtsVocabulary vocabulary = new AtsVocabulary(List.of(new AtsKeyword("React", List.of(), 1),
				new AtsKeyword("AWS", List.of(), 2), new AtsKeyword("Docker", List.of(), 2)));

		assertThat(SkillDictionary.gaps("React Native, AWS Lambda and Docker Compose", "Java", vocabulary))
			.containsExactly("AWS Lambda", "Docker Compose", "React Native");
		assertThat(vocabulary.mentionedIn("React Native, AWS Lambda and Docker Compose")).as("scoring unchanged")
			.hasSize(3);
		AtsVocabulary kafka = new AtsVocabulary(List.of(new AtsKeyword("Kafka", List.of("Apache Kafka"), 2)));
		assertThat(SkillDictionary.gaps("Apache Kafka Streams", "Java", kafka)).as("overlapping, not nested")
			.containsExactly("Kafka Streams");
	}

	@Test
	void aVocabularyMatchHidesShorterDictionaryNamesInsideIt() {
		AtsVocabulary vocabulary = new AtsVocabulary(
				List.of(new AtsKeyword("Spring Boot", List.of("SpringBoot", "Spring framework"), 3)));

		assertThat(SkillDictionary.gaps("Spring Boot, Spring framework", "Java", vocabulary))
			.as("Spring is not reported inside a vocabulary match")
			.isEmpty();
		assertThat(SkillDictionary.gaps("Spring Boot, Spring", "Java", vocabulary)).containsExactly("Spring");
	}

	@Test
	void atEqualLengthTheVocabularyWins() {
		AtsVocabulary vocabulary = new AtsVocabulary(List.of(new AtsKeyword("Docker", List.of(), 2)));

		assertThat(SkillDictionary.gaps("Docker", "Java", vocabulary)).isEmpty();
		AtsVocabulary topics = new AtsVocabulary(List.of(new AtsKeyword("Kafka Topics", List.of(), 2)));
		assertThat(SkillDictionary.gaps("Apache Kafka Topics", "Java", topics))
			.as("overlapping at different starts, the dictionary's on the left")
			.isEmpty();
	}

	@Test
	void theResumeCheckIsLenient() {
		assertThat(gaps("Bash, C++ and Golang", "bash, C++17 and Go")).isEmpty();
		assertThat(gaps("Python, Java EE, Vue.js and Jest", "Python3, java ee, Vue3 and jest")).isEmpty();
		assertThat(gaps("Spring Boot and Spring", "spring boot")).isEmpty();
		assertThat(gaps("Golang", "go to market")).as("short forms count only in their exact spelling")
			.containsExactly("Golang");
		assertThat(gaps("Golang", "Gopher")).containsExactly("Golang");
		for (String resume : List.of("Led the Go-live", "a Go-To-Market plan", "the Go/No-Go call", "Java/Go")) {
			assertThat(gaps("Golang", resume)).as("a hyphen or slash touches the short form: %s", resume)
				.containsExactly("Golang");
		}
		assertThat(gaps("Golang", "Languages: Java, Go, SQL")).isEmpty();
	}

	@Test
	void englishPhrasesAreNotRestSkills() {
		assertThat(gaps("Rest assured, we offer a restful office.", "Java")).isEmpty();
		assertThat(gaps("REST Assured and Rest-Assured tests", "Java")).containsExactly("REST Assured");
	}

	@Test
	void sqlDialectsAreTheirOwnSkills() {
		assertThat(gaps("PL/SQL and T-SQL", "Java")).containsExactly("PL/SQL", "T-SQL");
		assertThat(gaps("PL/SQL and SQL", "SQL")).containsExactly("PL/SQL");
	}

	@Test
	void restApiSpellings() {
		assertThat(gaps("Rest API and Rest APIs, REST APIs, RESTful", "Java")).containsExactly("REST");
		assertThat(gaps("Rest API", "rest api")).isEmpty();
	}

	@Test
	void javaEnterpriseTerms() {
		assertThat(gaps("J2EE, Spring Data JPA, JPA, JDBC, Servlets, JSP and Oracle", "Python"))
			.containsExactly("Jakarta EE", "JDBC", "JPA", "JSP", "Oracle Database", "Servlets", "Spring Data JPA");
		assertThat(gaps("an oracle of wisdom", "Python")).isEmpty();
	}

	@Test
	void anEnglishWordIsNotASkill() {
		assertThat(gaps("We need a swift hire who can spark ideas and express them.", "Java")).isEmpty();
		assertThat(gaps("Swift and SwiftUI", "Java")).containsExactly("Swift", "SwiftUI");
		assertThat(gaps("Let's go with Go, R or C.", "Java")).isEmpty();
		assertThat(gaps("Golang, Express.js and Apache Spark", "Java")).containsExactly("Express.js", "Golang",
				"Spark");
		assertThat(gaps("We react quickly to an angular, svelte team; hibernate, swagger, a maven of airflow; "
				+ "rest, be agile, a tableau, a dart, a tailwind.", "Java"))
			.isEmpty();
		assertThat(gaps("React, Angular, Svelte, Hibernate, Swagger, Maven, Airflow, REST, Agile, Tableau, Dart",
				"Java"))
			.containsExactly("Agile", "Angular", "Apache Airflow", "Dart", "Hibernate", "Maven", "React", "REST",
					"Svelte", "Swagger", "Tableau");
	}

	@Test
	void commonJobDescriptionTerms() {
		assertThat(gaps("SQL, NoSQL (Mongo), RESTful microservices, CI/CD, Agile and Scrum, Tableau or Power BI, "
				+ "Dart and Perl", "Java"))
			.containsExactlyInAnyOrder("SQL", "NoSQL", "MongoDB", "REST", "Microservices", "CI/CD", "Agile", "Scrum",
					"Tableau", "Power BI", "Dart", "Perl");
	}

	@Test
	void noDescriptionOrNoReadableResume() {
		assertThat(gaps(null, "Java")).isEmpty();
		assertThat(gaps("  ", "Java")).isEmpty();
		assertThat(gaps("Terraform", null)).isEmpty();
		assertThat(gaps("Terraform", " \n\f 12 ")).isEmpty();
	}

	@Test
	void mostMentionsFirstThenTermIgnoringCase() {
		assertThat(gaps("Terraform, pytest, Ansible, Golang, Golang", "Java")).containsExactly("Golang", "Ansible",
				"pytest", "Terraform");
	}

	@Test
	void aSkillMatchesAsAWholeTerm() {
		assertThat(gaps("Kafkaesque processes and Dockerfile tweaks", "Java")).isEmpty();
		assertThat(gaps("C++17 and C++ and C#", "Java")).containsExactly("C#", "C++");
		assertThat(gaps("ASP.NET Core and .NET", "Java")).containsExactly(".NET", "ASP.NET");
	}

	@Test
	void aSkillIsInTheResumeByAnyName() {
		assertThat(gaps("Kubernetes and Kafka", "Ran K8s clusters with Apache Kafka")).isEmpty();
	}

	@Test
	void theSameInputsGiveTheSameList() {
		String description = "Golang, Terraform, Rust, Kafka, Rust";

		assertThat(gaps(description, "Java")).isEqualTo(gaps(description, "Java"))
			.containsExactly("Rust", "Golang", "Kafka", "Terraform");
	}

	@Test
	void theSeededVocabularyStillWinsOverTheDictionary() {
		AtsVocabulary seeded = new AtsVocabulary(TestProfiles.load().ats().keywords());

		assertThat(SkillDictionary.gaps("Java, Spring Boot, Kafka, Docker, Kubernetes, React and GraphQL", "Python",
				seeded))
			.isEmpty();
		assertThat(SkillDictionary.gaps("Java with Terraform and Golang", "Java", seeded)).containsExactly("Golang",
				"Terraform");
	}

	@Test
	void noNameAppearsTwice() {
		Map<String, String> owner = new HashMap<>();
		for (Skill skill : SkillDictionary.SKILLS) {
			for (String name : skill.names()) {
				// One entry may spell a name several ways (REST API, Rest API); two entries never share one.
				String previous = owner.put(name.toLowerCase(Locale.ROOT), skill.term());
				assertThat(previous == null || previous.equals(skill.term()))
					.as("%s is named by both %s and %s", name, previous, skill.term())
					.isTrue();
			}
		}
	}

	@Test
	void everyNameMatchesItselfAsAWholeTerm() {
		for (Skill skill : SkillDictionary.SKILLS) {
			for (String name : skill.names()) {
				assertThat(skill.namedIn(name)).as(name).isTrue();
				assertThat(skill.namedIn("Uses " + name + ", daily.")).as(name).isTrue();
				assertThat(skill.inResume(name.toLowerCase(Locale.ROOT))).as(name).isTrue();
			}
		}
	}

	@Test
	void everySkillIsReportedUnderItsTerm() {
		for (Skill skill : SkillDictionary.SKILLS) {
			for (String name : skill.names()) {
				assertThat(SkillDictionary.gaps("Uses " + name + ".", "Nothing here", NONE)).as(name)
					.containsExactly(skill.term());
			}
		}
	}

	@Test
	void caseSensitiveSkillsIgnoreLowerCaseProse() {
		List<Skill> cased = SkillDictionary.SKILLS.stream().filter(Skill::caseSensitive).toList();

		assertThat(cased).extracting(Skill::term)
			.contains("Swift", "Rust", "Spring", "Spark", "Flask", "React", "Angular", "Svelte", "Hibernate", "Swagger",
					"Maven", "Apache Airflow", "REST", "Agile");
		for (Skill skill : cased) {
			for (String name : skill.names()) {
				assertThat(skill.namedIn("we " + name.toLowerCase(Locale.ROOT) + " here")).as(name).isFalse();
				assertThat(skill.inResume("we " + name.toLowerCase(Locale.ROOT) + " here"))
					.as("lenient in a resume: %s", name)
					.isTrue();
			}
		}
	}

	@Test
	void noNameIsABareShortWord() {
		for (Skill skill : SkillDictionary.SKILLS) {
			for (String name : skill.names()) {
				assertThat(name.length() <= 2 && name.chars().allMatch(Character::isLetter))
					.as("%s is a one- or two-letter word", name)
					.isFalse();
			}
		}
	}

	@Test
	void theDictionaryIsCurated() {
		assertThat(SkillDictionary.SKILLS).hasSizeBetween(100, 200);
	}

	@Test
	void everySkillIsFoundByItsTerm() {
		SkillDictionary.SKILLS.forEach(skill -> assertThat(SkillDictionary.byTerm(skill.term())).containsSame(skill));
		assertThat(SkillDictionary.byTerm("Apache Kafka")).as("an alias is not a term").isEmpty();
	}

}
