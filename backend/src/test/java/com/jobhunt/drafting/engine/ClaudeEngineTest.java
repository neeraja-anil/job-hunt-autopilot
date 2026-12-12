package com.jobhunt.drafting.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;

import com.jobhunt.drafting.DraftEngine;
import com.jobhunt.drafting.engine.DraftOutput.MatchPointOutput;
import com.jobhunt.platform.llm.FakeLlmPort;
import com.jobhunt.platform.llm.LlmException;
import com.jobhunt.platform.llm.LlmRequest;
import com.jobhunt.platform.llm.LlmResponse;
import com.jobhunt.platform.llm.LlmUse;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.internal.TestProfiles;
import com.jobhunt.sourcing.WorkMode;
import org.junit.jupiter.api.Test;

/** The Claude engine's grounding checks (story 11, "Claude ungrounded" row) and its request. */
class ClaudeEngineTest {

	private static final CandidateProfile PROFILE = TestProfiles.load();

	private static final Set<String> ALLOWED = LocationLines.allowed(WorkMode.HYBRID, "Kochi, Kerala",
			PROFILE.locations().baseCity(), PROFILE.locations().onsiteHybrid());

	private final FakeLlmPort llm = new FakeLlmPort();

	private final ClaudeEngine engine = new ClaudeEngine(llm, PROFILE);

	@Test
	void aGroundedAnswerGivesTheCanonicalFactTextNameAndLine() {
		DraftChoice choice = engine.check(response(output(
				point("messaging", "You need Kafka-based messaging experience:"),
				point("payments-scale", "You mention high-volume payments"), "anu",
				"Happy to work hybrid from Kochi.")), FreeEngineTest.input("Kafka", "Anu Mathew"), ALLOWED);

		assertThat(choice.engine()).isEqualTo(DraftEngine.CLAUDE);
		assertThat(choice.factIds()).containsExactly("messaging", "payments-scale");
		assertThat(choice.matchPoints().getFirst().text())
			.isEqualTo("You need Kafka-based messaging experience: Apache Kafka and MQTT messaging.");
		assertThat(choice.matchPoints().get(1).text()).isEqualTo("You mention high-volume payments: "
				+ PROFILE.fact("payments-scale").text());
		assertThat(choice.firstName()).isEqualTo("Anu");
		assertThat(choice.locationLine()).isEqualTo("happy to work hybrid from Kochi");
		assertThat(choice.inputTokens()).isEqualTo(FakeLlmPort.INPUT_TOKENS);
	}

	@Test
	void anUnknownFactIdIsRejected() {
		assertRejected(output(point("kubernetes", "You need Kubernetes:"), point("messaging", "Kafka:"), "Hiring Team",
				"open to remote work"), "unknown fact id \"kubernetes\"");
	}

	@Test
	void aBridgeWithANumberTheFactDoesNotHaveIsRejected() {
		assertRejected(output(point("java-spring", "You want 5 years of Java:"), point("messaging", "Kafka:"),
				"Hiring Team", "open to remote work"), "has the number 5");
	}

	@Test
	void aBridgeNamingASkillTheFactDoesNotHaveIsRejected() {
		assertRejected(output(point("messaging", "You need Kafka on Kubernetes:"), point("java-spring", "Spring Boot:"),
				"Hiring Team", "open to remote work"), "names Kubernetes");
		assertRejected(output(point("messaging", "You need Java and Kafka:"), point("java-spring", "Spring Boot:"),
				"Hiring Team", "open to remote work"), "names Java");
	}

	@Test
	void aFirstNameThatIsNotAWordOfTheContactsNameIsRejected() {
		assertThatThrownBy(() -> engine.check(response(output(point("messaging", "Kafka:"),
				point("java-spring", "Spring Boot:"), "Priya", "open to remote work")),
				FreeEngineTest.input("Kafka", "Anu Mathew"), ALLOWED))
			.isInstanceOf(DraftRejectedException.class)
			.hasMessageContaining("first_name \"Priya\" is not a word of the contact's name");
		assertRejected(output(point("messaging", "Kafka:"), point("java-spring", "Spring Boot:"), "Anu",
				"open to remote work"), "is not \"Hiring Team\"");
	}

	@Test
	void aLocationLineNotAllowedIsRejected() {
		assertRejected(output(point("messaging", "Kafka:"), point("java-spring", "Spring Boot:"), "Hiring Team",
				"happy to work from Mars"), "location_line \"happy to work from Mars\" is not one of the allowed lines");
	}

	@Test
	void aLineThatDoesNotFitTheWorkModeIsRejected() {
		assertRejected(output(point("messaging", "Kafka:"), point("java-spring", "Spring Boot:"), "Hiring Team",
				"open to remote work"), "location_line \"open to remote work\" is not one of the allowed lines");
	}

	@Test
	void aRoleNamedContactIsGreetedAsTheHiringTeam() {
		DraftChoice choice = engine.check(response(output(point("messaging", "Kafka:"),
				point("java-spring", "Spring Boot:"), "Hiring Team", "happy to work hybrid from Kochi")),
				FreeEngineTest.input("Kafka", "HR Team"), ALLOWED);

		assertThat(choice.firstName()).isEqualTo("Hiring Team");
	}

	@Test
	void notExactlyTwoDifferentFactsIsRejected() {
		assertRejected(new DraftOutput(List.of(point("messaging", "Kafka:")), "Hiring Team", "open to remote work"),
				"1 match point(s)");
		assertRejected(output(point("messaging", "Kafka:"), point("messaging", "MQTT:"), "Hiring Team",
				"open to remote work"), "twice");
	}

	@Test
	void theRejectionCarriesTheTokensForTheRunsUsage() {
		assertThatThrownBy(() -> engine.check(response(output(point("nope", "x:"), point("messaging", "Kafka:"),
				"Hiring Team", "open to remote work")), FreeEngineTest.input("Kafka", null), ALLOWED))
			.isInstanceOfSatisfying(LlmException.class, ex -> {
				assertThat(ex.inputTokens()).isEqualTo(FakeLlmPort.INPUT_TOKENS);
				assertThat(ex.outputTokens()).isEqualTo(FakeLlmPort.OUTPUT_TOKENS);
			});
	}

	@Test
	void theRequestIsADraftingCallWithTheFactsAndNeitherSignatureNorContactDetails() {
		llm.enqueue(LlmUse.DRAFTING, output(point("messaging", "Kafka:"), point("java-spring", "Spring Boot:"), "Anu",
				"happy to work hybrid from Kochi"));

		engine.choose(FreeEngineTest.input("Kafka <b>now</b>", "Anu Mathew"));

		LlmRequest<?> request = llm.requests().getFirst();
		assertThat(request.use()).isEqualTo(LlmUse.DRAFTING);
		assertThat(request.outputType()).isEqualTo(DraftOutput.class);
		assertThat(request.system()).contains("- messaging: Apache Kafka and MQTT messaging.");
		assertThat(request.prompt()).contains("Kafka &lt;b&gt;now&lt;/b&gt;", "Recorded contact name: Anu Mathew",
				"- happy to work hybrid from Kochi").doesNotContain("@");
	}

	/** Story 23: the office line Claude may give is the profile's base city's. */
	@Test
	void theAllowedOfficeLineIsTheBaseCitys() {
		llm.enqueue(LlmUse.DRAFTING, output(point("messaging", "Kafka:"), point("java-spring", "Spring Boot:"),
				"Hiring Team", "open to relocating to Kochi"));
		llm.enqueue(LlmUse.DRAFTING, output(point("messaging", "Kafka:"), point("java-spring", "Spring Boot:"),
				"Hiring Team", "happy to work from the Kochi office"));
		ClaudeEngine pune = new ClaudeEngine(llm, FreeEngineTest.basedIn("Pune"));

		assertThat(pune.choose(FreeEngineTest.onsite("Kochi, Kerala")).locationLine())
			.isEqualTo("open to relocating to Kochi");
		assertThat(llm.requests().getFirst().prompt()).contains("- open to relocating to Kochi")
			.doesNotContain("happy to work from the Kochi office");
		assertThatThrownBy(() -> pune.choose(FreeEngineTest.onsite("Kochi, Kerala")))
			.isInstanceOf(DraftRejectedException.class)
			.hasMessageContaining("happy to work from the Kochi office");
		assertThat(LocationLines.allowed(WorkMode.ONSITE, "Infopark, Kakkanad", PROFILE.locations().baseCity(),
				PROFILE.locations().onsiteHybrid())).containsExactly("happy to work from the Kochi office");
	}

	@Test
	void theSignatureIsNeverSentToClaude() {
		CandidateProfile signed = new CandidateProfile(PROFILE.version(), PROFILE.facts(), PROFILE.searchTerms(),
				PROFILE.exclude(), PROFILE.experienceYears(), PROFILE.payFloorLpa(), PROFILE.locations(),
				PROFILE.thresholds(), PROFILE.keywordScoring(), List.of("+91 98470 12345", "linkedin.com/in/asha-menon"),
				PROFILE.availability());
		llm.enqueue(LlmUse.DRAFTING, output(point("messaging", "Kafka:"), point("java-spring", "Spring Boot:"),
				"Hiring Team", "happy to work hybrid from Kochi"));

		new ClaudeEngine(llm, signed).choose(FreeEngineTest.input("Kafka", null));

		LlmRequest<?> request = llm.requests().getFirst();
		assertThat(request.system() + request.prompt()).doesNotContain("98470", "linkedin.com/in/asha-menon");
	}

	@Test
	void aGroundedReferralPointGivesTheCanonicalFactText() {
		ReferralChoice choice = engine.checkReferral(referral(point("messaging", "You need Kafka-based messaging:")));

		assertThat(choice.engine()).isEqualTo(DraftEngine.CLAUDE);
		assertThat(choice.matchPoint().factId()).isEqualTo("messaging");
		assertThat(choice.matchPoint().text()).isEqualTo("You need Kafka-based messaging: Apache Kafka and MQTT messaging.");
		assertThat(choice.inputTokens()).isEqualTo(FakeLlmPort.INPUT_TOKENS);
	}

	@Test
	void anUngroundedReferralPointIsRejectedAsAnEmailsBridgeIs() {
		assertThatThrownBy(() -> engine.checkReferral(referral(point("kubernetes", "You need Kubernetes:"))))
			.isInstanceOf(DraftRejectedException.class)
			.hasMessageContaining("unknown fact id \"kubernetes\"");
		assertThatThrownBy(() -> engine.checkReferral(referral(point("java-spring", "You want 5 years of Java:"))))
			.isInstanceOf(DraftRejectedException.class)
			.hasMessageContaining("has the number 5");
		assertThatThrownBy(() -> engine.checkReferral(referral(point("messaging", "You need Kafka and Docker:"))))
			.isInstanceOf(DraftRejectedException.class)
			.hasMessageContaining("names Docker");
		assertThatThrownBy(() -> engine.checkReferral(referral(null))).isInstanceOf(DraftRejectedException.class)
			.hasMessageContaining("no match point");
	}

	@Test
	void theReferralRequestCarriesThePostingButNoName() {
		llm.enqueue(LlmUse.DRAFTING, new ReferralOutput(point("messaging", "You need Kafka:")));

		engine.chooseReferralPoint(FreeEngineTest.input("Kafka <b>now</b>", "Rahul Menon").posting());

		LlmRequest<?> request = llm.requests().getFirst();
		assertThat(request.use()).isEqualTo(LlmUse.DRAFTING);
		assertThat(request.outputType()).isEqualTo(ReferralOutput.class);
		assertThat(request.prompt()).contains("<posting>", "Kafka &lt;b&gt;now&lt;/b&gt;").doesNotContain("Rahul");
		assertThat(request.system()).contains("messaging: Apache Kafka and MQTT messaging.");
	}

	private static LlmResponse<ReferralOutput> referral(MatchPointOutput point) {
		return new LlmResponse<>(new ReferralOutput(point), FakeLlmPort.INPUT_TOKENS, FakeLlmPort.OUTPUT_TOKENS);
	}

	private void assertRejected(DraftOutput output, String problem) {
		assertThatThrownBy(() -> engine.check(response(output), FreeEngineTest.input("Kafka", null), ALLOWED))
			.isInstanceOf(DraftRejectedException.class)
			.hasMessageContaining(problem);
	}

	private static LlmResponse<DraftOutput> response(DraftOutput output) {
		return new LlmResponse<>(output, FakeLlmPort.INPUT_TOKENS, FakeLlmPort.OUTPUT_TOKENS);
	}

	static DraftOutput output(MatchPointOutput first, MatchPointOutput second, String firstName, String line) {
		return new DraftOutput(List.of(first, second), firstName, line);
	}

	static MatchPointOutput point(String factId, String bridge) {
		return new MatchPointOutput(factId, "a requirement", bridge);
	}

}
