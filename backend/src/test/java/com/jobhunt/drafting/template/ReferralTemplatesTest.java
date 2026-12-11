package com.jobhunt.drafting.template;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/** The trusted referral templates (story 14): message-templates.md §2 and §3 verbatim, their placeholders and checks. */
class ReferralTemplatesTest {

	private static final Path MESSAGE_TEMPLATES = Path
		.of("../_bmad-output/specs/spec-job-hunt-autopilot/message-templates.md");

	private static final ReferralTemplates TEMPLATES = ReferralTemplates.load(DraftTemplateTest.TEMPLATES);

	@Test
	void theNoteIsSection2AndTheMessageSection3Verbatim() throws IOException {
		String spec = Files.readString(MESSAGE_TEMPLATES);

		assertThat(TEMPLATES.note()).isEqualTo(codeBlock(spec, "## 2. Referral connection note", "## 3."));
		assertThat(TEMPLATES.message()).isEqualTo(codeBlock(spec, "## 3. Referral message", null));
	}

	@Test
	void eachTemplateHasOnlyItsPlaceholders() {
		assertThat(placeholders(TEMPLATES.note())).containsExactly("first_name", "role_title", "company");
		assertThat(placeholders(TEMPLATES.message())).containsExactly("first_name", "role_title", "company", "job_url",
				"match_point_1", "job_id");
		assertThat(Placeholders.ALL).contains("job_url", "job_id");
	}

	@Test
	void aFilledMessagePassesTheChecksWithoutTheAvailabilityPhrase() {
		String message = Placeholders.fill(TEMPLATES.message(), Map.of("first_name", "Rahul", "role_title",
				"Java Developer", "company", "Acme", "job_url", "https://example.com/jobs/1", "job_id", "26584",
				"match_point_1", "You're looking for Kafka: Apache Kafka and MQTT messaging."));

		assertThat(DraftChecks.referralProblems(TEMPLATES.note(), message)).as("the note's placeholders are flagged")
			.containsExactly("placeholders left unfilled: {first_name}, {role_title}, {company}");
		assertThat(DraftChecks.referralProblems(null, message)).isEmpty();
		assertThat(message).startsWith("Hi Rahul,\n\nThanks for connecting. I'm applying for the Java Developer role at"
				+ " Acme (https://example.com/jobs/1) and would")
			.contains("React/TypeScript frontends. You're looking for Kafka: Apache Kafka and MQTT messaging.\n\n")
			.contains("Job ID: 26584. No worries")
			.endsWith("Thanks,\nAsha")
			.doesNotContain("can join immediately");
	}

	@Test
	void payWordsFailAReferralDraft() {
		assertThat(DraftChecks.referralProblems("Hi, my CTC is fine", "Expected salary: 9 LPA"))
			.containsExactly("it mentions pay (CTC, salary, LPA)");
	}

	private static String codeBlock(String spec, String from, String to) {
		String section = to == null ? spec.substring(spec.indexOf(from))
				: spec.substring(spec.indexOf(from), spec.indexOf(to));
		Matcher block = Pattern.compile("```\\n(.*?)```", Pattern.DOTALL).matcher(section);
		assertThat(block.find()).as("a code block under %s", from).isTrue();
		return block.group(1).stripTrailing();
	}

	private static Set<String> placeholders(String text) {
		Set<String> found = new LinkedHashSet<>();
		Matcher matcher = Pattern.compile("\\{([a-z0-9_]+)}").matcher(text);
		while (matcher.find()) {
			found.add(matcher.group(1));
		}
		return found;
	}

}
