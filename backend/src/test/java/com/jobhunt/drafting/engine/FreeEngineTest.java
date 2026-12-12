package com.jobhunt.drafting.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.internal.TestProfiles;
import com.jobhunt.sourcing.PostingForDrafting;
import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;

/** The free engine's fact ranking, bridges, fallback and first name (story 11). */
class FreeEngineTest {

	private static final CandidateProfile PROFILE = TestProfiles.load();

	private final FreeEngine engine = new FreeEngine(PROFILE);

	@Test
	void ranksFactsByTheMatchedSkillsTheyMentionWithTiesInProfileOrder() {
		DraftChoice choice = engine.choose(input("We build REST services with Spring Boot and Kafka.", null));

		assertThat(choice.engine()).isEqualTo(DraftEngine.FREE);
		// Each of java-spring, rest-microservices and messaging mentions one matched skill: profile order decides.
		assertThat(choice.factIds()).containsExactly("java-spring", "rest-microservices");
		assertThat(choice.matchPoints().getFirst().text()).isEqualTo("You're looking for Spring Boot: "
				+ PROFILE.fact("java-spring").text());
		assertThat(choice.matchPoints().get(1).text()).isEqualTo("You're looking for REST: "
				+ PROFILE.fact("rest-microservices").text());
		assertThat(choice.firstName()).isEqualTo("Hiring Team");
	}

	@Test
	void aFactMentioningMoreMatchedSkillsComesFirstAndItsBridgeNamesUpToThree() {
		DraftChoice choice = engine.choose(input(
				"Kafka and MQTT messaging; Java, Spring Boot, Hibernate, JPA and Spring Batch; Docker.", null));

		assertThat(choice.factIds()).containsExactly("java-spring", "messaging");
		assertThat(choice.matchPoints().getFirst().text())
			.startsWith("You're looking for Java, Spring Boot and JPA: Java 8, 17 and 21");
		assertThat(choice.matchPoints().get(1).text()).startsWith("You're looking for Kafka and MQTT: ");
	}

	@Test
	void withNoMatchedSkillTheJavaSpringAndRestFactsAreUsed() {
		DraftChoice nothing = engine.choose(input("A friendly team in a nice office.", null));
		DraftChoice noDescription = engine.choose(input(null, null));

		for (DraftChoice choice : List.of(nothing, noDescription)) {
			assertThat(choice.factIds()).containsExactly("java-spring", "rest-microservices");
			assertThat(choice.matchPoints()).allSatisfy(point -> assertThat(point.text()).startsWith("Relevant experience: "));
		}
	}

	@Test
	void oneRankedFactIsCompletedByTheFallback() {
		DraftChoice choice = engine.choose(input("Experience with Kafka is a must.", null));

		assertThat(choice.factIds()).containsExactly("messaging", "java-spring");
		assertThat(choice.matchPoints().get(1).text()).startsWith("Relevant experience: Java 8");
	}

	@Test
	void theFirstNameIsTheFirstWordOfTheContactsName() {
		assertThat(engine.choose(input("Spring Boot.", "Anu Mathew")).firstName()).isEqualTo("Anu");
		assertThat(engine.choose(input("Spring Boot.", "  ")).firstName()).isEqualTo("Hiring Team");
	}

	/** Story 23: the location line uses the profile's base city. */
	@Test
	void theLocationLineUsesTheProfilesBaseCity() {
		assertThat(new FreeEngine(PROFILE).choose(onsite("Infopark, Kakkanad")).locationLine())
			.isEqualTo("happy to work from the Kochi office");
		FreeEngine pune = new FreeEngine(basedIn("Pune"));
		assertThat(pune.choose(onsite("Pune, Maharashtra")).locationLine()).isEqualTo("happy to work from the Pune office");
		assertThat(pune.choose(onsite("Kochi, Kerala")).locationLine()).isEqualTo("open to relocating to Kochi");
	}

	/** The test profile with another {@code locations.base_city}. */
	static CandidateProfile basedIn(String city) {
		CandidateProfile.Locations locations = PROFILE.locations();
		return new CandidateProfile(PROFILE.version(), PROFILE.facts(), PROFILE.searchTerms(), PROFILE.exclude(),
				PROFILE.experienceYears(), PROFILE.payFloorLpa(),
				new CandidateProfile.Locations(locations.remote(), locations.onsiteHybrid(), locations.linkedinGeoIds(),
						city),
				PROFILE.thresholds(), PROFILE.keywordScoring(), PROFILE.signature(), PROFILE.ats(),
				PROFILE.availability());
	}

	/** An on-site posting at {@code location}. */
	static DraftInput onsite(String location) {
		return new DraftInput(new PostingForDrafting(UUID.randomUUID(), "Java Developer", "Acme", location,
				WorkMode.ONSITE, "Spring Boot.", 0), null);
	}

	@Test
	void namesSkillsInAList() {
		assertThat(FreeEngine.list(List.of("A"))).isEqualTo("A");
		assertThat(FreeEngine.list(List.of("A", "B"))).isEqualTo("A and B");
		assertThat(FreeEngine.list(List.of("A", "B", "C", "D"))).isEqualTo("A, B and C");
	}

	static DraftInput input(String description, String contactName) {
		return new DraftInput(new PostingForDrafting(UUID.randomUUID(), "Senior Backend Engineer - Java",
				"ThoughtMinds", "Kochi, Kerala", WorkMode.HYBRID, description, 0), contactName);
	}

}
