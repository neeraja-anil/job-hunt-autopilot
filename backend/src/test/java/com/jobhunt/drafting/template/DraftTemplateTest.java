package com.jobhunt.drafting.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The trusted template, its filling and the checks every draft passes (story 11, "Checks" row). */
class DraftTemplateTest {

	private static final Path MESSAGE_TEMPLATES = Path
		.of("../_bmad-output/specs/spec-job-hunt-autopilot/message-templates.md");

	/** The tests' copies of the example templates (config/templates/*.example.txt). */
	static final Path TEMPLATES = Path.of("src/test/resources/templates");

	@Test
	void theTemplateIsMessageTemplatesSection1Verbatim() throws IOException {
		String spec = Files.readString(MESSAGE_TEMPLATES);
		String section = spec.substring(spec.indexOf("## 1. Application email"), spec.indexOf("## 2."));
		Matcher subject = Pattern.compile("\\*\\*Subject:\\*\\* `([^`]+)`").matcher(section);
		assertThat(subject.find()).isTrue();
		Matcher body = Pattern.compile("```\\n(.*?)```", Pattern.DOTALL).matcher(section);
		assertThat(body.find()).isTrue();

		ApplicationEmailTemplate template = ApplicationEmailTemplate.load(TEMPLATES);

		assertThat(template.subject()).isEqualTo(subject.group(1));
		assertThat(template.body()).isEqualTo(body.group(1));
	}

	/** The test profile's {@code availability}. */
	private static final String AVAILABILITY = "can join immediately";

	@Test
	void fillsOnlyTheKnownPlaceholdersInOnePass() {
		Map<String, String> values = new HashMap<>(Map.of("company", "Acme {first_name}", "first_name", "Anu",
				"other", "x"));

		assertThat(Placeholders.fill("Hi {first_name} at {company}, {other} {unknown}", values))
			.isEqualTo("Hi Anu at Acme {first_name}, {other} {unknown}");
	}

	@Test
	void aFullyFilledTemplatePassesItsChecks() {
		ApplicationEmailTemplate template = ApplicationEmailTemplate.load(TEMPLATES);
		Map<String, String> values = values();

		String subject = Placeholders.fill(template.subject(), values);
		String body = Placeholders.fill(template.body(), values).stripTrailing();

		assertThat(DraftChecks.problems(subject, body, AVAILABILITY)).isEmpty();
		assertThat(subject).isEqualTo("Java Developer at Acme: Java/Spring Boot engineer, 3+ yrs, can join immediately");
		assertThat(body).startsWith("Hi Anu,\n\nI came across the Java Developer opening at Acme (posted on Himalayas)")
			.contains("- You're looking for Kafka: Apache Kafka and MQTT messaging.\n")
			.contains("I'm based in Kochi, open to remote work, and can join immediately.")
			.endsWith("Thanks,\nAsha Menon");
	}

	/** The placeholder row: the template's city and availability are the profile's, so it suits a candidate anywhere. */
	@Test
	void theBaseCityAndAvailabilityPlaceholdersAreFilledFromTheProfile() {
		ApplicationEmailTemplate template = ApplicationEmailTemplate.load(TEMPLATES, "can join in 30 days");
		Map<String, String> values = values();
		values.put("base_city", "Pune");
		values.put("availability", "can join in 30 days");

		String subject = Placeholders.fill(template.subject(), values);
		String body = Placeholders.fill(template.body(), values).stripTrailing();

		assertThat(DraftChecks.problems(subject, body, "can join in 30 days")).isEmpty();
		assertThat(subject).isEqualTo("Java Developer at Acme: Java/Spring Boot engineer, 3+ yrs, can join in 30 days");
		assertThat(body).contains("I'm based in Pune, open to remote work, and can join in 30 days.")
			.doesNotContain("Kochi", "can join immediately");
	}

	/** The literal row: a template that spells the city and availability out still loads and drafts as before. */
	@Test
	void aLiteralTemplateStillWorks(@TempDir Path dir) throws IOException {
		Files.writeString(dir.resolve(ApplicationEmailTemplate.FILE),
				Files.readString(TEMPLATES.resolve(ApplicationEmailTemplate.FILE))
					.replace("{base_city}", "Kochi")
					.replace("{availability}", AVAILABILITY));
		ApplicationEmailTemplate literal = ApplicationEmailTemplate.load(dir, AVAILABILITY);

		assertThat(Placeholders.fill(literal.subject(), values()))
			.isEqualTo(Placeholders.fill(ApplicationEmailTemplate.load(TEMPLATES).subject(), values()));
		assertThat(Placeholders.fill(literal.body(), values()))
			.isEqualTo(Placeholders.fill(ApplicationEmailTemplate.load(TEMPLATES).body(), values()));
	}

	/** The neither row: no phrase and no {@code {availability}} fails the draft's checks. */
	@Test
	void aTemplateWithNeitherThePhraseNorThePlaceholderFails() {
		ApplicationEmailTemplate neither = ApplicationEmailTemplate
			.parse("Subject: {role_title}, {availability}\n\nHi {first_name}, I'm based in {base_city}.");

		assertThat(DraftChecks.problems(Placeholders.fill(neither.subject(), values()),
				Placeholders.fill(neither.body(), values()), AVAILABILITY))
			.as("the subject's placeholder does not count")
			.containsExactly("the body does not say \"can join immediately\"");
	}

	@Test
	void signatureLinesFollowTheName() {
		Map<String, String> values = values();
		values.put("signature", "+91 98470 12345\nhttps://www.linkedin.com/in/asha-menon");

		String body = Placeholders.fill(ApplicationEmailTemplate.load(TEMPLATES).body(), values).stripTrailing();

		assertThat(body).endsWith("Thanks,\nAsha Menon\n+91 98470 12345\nhttps://www.linkedin.com/in/asha-menon");
	}

	@Test
	void aTemplateEditedWithoutTheAvailabilityPhraseFails() {
		ApplicationEmailTemplate broken = ApplicationEmailTemplate.parse("Subject: {role_title}\n\nHi {first_name}, bye.");

		assertThat(DraftChecks.problems(Placeholders.fill(broken.subject(), values()),
				Placeholders.fill(broken.body(), values()), AVAILABILITY))
			.containsExactly("the body does not say \"can join immediately\"");
	}

	/** Story 23's "Availability" rows: the phrase is the profile's, matched ignoring case and quoted when missing. */
	@Test
	void theAvailabilityPhraseIsTheProfiles() {
		String phrase = "can join in 30 days";

		assertThat(DraftChecks.problems("Role", "Hi, I am based in Pune and Can Join in 30 Days.", phrase)).isEmpty();
		assertThat(DraftChecks.problems("Role", "Hi, I am based in Pune and can join immediately.", phrase))
			.containsExactly("the body does not say \"can join in 30 days\"");
		assertThat(DraftChecks.problems("Role", null, phrase))
			.containsExactly("the body does not say \"can join in 30 days\"");
	}

	@Test
	void theAvailabilityPhraseMayBeWrappedOrDoubleSpaced() {
		assertThat(DraftChecks.problems("Role", "I'm based in Pune and can join\nin  30\r\n days.", "can join in 30 days"))
			.isEmpty();
		assertThat(DraftChecks.problems("Role", "I can join in 30 days.", "can  join\tin 30 days")).isEmpty();
		assertThat(DraftChecks.says("I can join in 3 0 days.", "can join in 30 days")).isFalse();
	}

	@Test
	void payWordsAndUnfilledPlaceholdersFail() {
		assertThat(DraftChecks.problems("Role at Salary Labs", "I can join immediately. CTC 9 LPA, ₹, {match_point_2}",
				AVAILABILITY))
			.containsExactly("it mentions pay (Salary, CTC, LPA, ₹)", "placeholders left unfilled: {match_point_2}");
		assertThat(DraftChecks.problems("Hi", "Hi Kalpana, I can join immediately.", AVAILABILITY)).as("whole words only")
			.isEmpty();
	}

	@Test
	void parsesTheSubjectLineAndBody() {
		ApplicationEmailTemplate parsed = ApplicationEmailTemplate.parse("Subject: S {company}\r\n\r\nLine 1\r\nLine 2\r\n");

		assertThat(parsed.subject()).isEqualTo("S {company}");
		assertThat(parsed.body()).isEqualTo("Line 1\nLine 2\n");
	}

	private static Map<String, String> values() {
		Map<String, String> values = new HashMap<>();
		values.put("role_title", "Java Developer");
		values.put("company", "Acme");
		values.put("first_name", "Anu");
		values.put("posted_on_source", " (posted on Himalayas)");
		values.put("match_point_1", "You're looking for Kafka: Apache Kafka and MQTT messaging.");
		values.put("match_point_2", "Relevant experience: Designs and builds REST APIs and microservices.");
		values.put("location_line", "open to remote work");
		values.put("signature", "");
		values.put("base_city", "Kochi");
		values.put("availability", AVAILABILITY);
		return values;
	}

}
