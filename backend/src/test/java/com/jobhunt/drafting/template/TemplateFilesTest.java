package com.jobhunt.drafting.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.jobhunt.profile.internal.TestProfiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The templates directory: the owner's templates are not in git, so a missing one fails startup naming the file and
 * its example; the shipped examples are the tests' templates, so every template test covers them.
 */
class TemplateFilesTest {

	private static final Path EXAMPLES = Path.of("../config/templates");

	@TempDir
	Path dir;

	@Test
	void aMissingApplicationEmailTemplateNamesTheFileAndItsExample() {
		assertThatThrownBy(() -> ApplicationEmailTemplate.load(dir)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining(dir.resolve("application-email.txt").toAbsolutePath().normalize().toString())
			.hasMessageContaining("is missing: copy application-email.example.txt to application-email.txt")
			.hasMessageContaining("config/templates/");
	}

	@Test
	void aMissingReferralTemplateNamesTheFileAndItsExample() throws IOException {
		Files.writeString(dir.resolve("referral-note.txt"), "Hi {first_name}");

		assertThatThrownBy(() -> ReferralTemplates.load(dir)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("The referral-message template")
			.hasMessageContaining("copy referral-message.example.txt to referral-message.txt");
	}

	@Test
	void readsTheTemplatesFromTheDirectory() throws IOException {
		Files.writeString(dir.resolve("application-email.txt"), "Subject: S {company}\n\nBody\n");
		Files.writeString(dir.resolve("referral-note.txt"), "Note\n");
		Files.writeString(dir.resolve("referral-message.txt"), "Message\n\n");

		assertThat(ApplicationEmailTemplate.load(dir)).isEqualTo(new ApplicationEmailTemplate("S {company}", "Body\n"));
		assertThat(ReferralTemplates.load(dir)).isEqualTo(new ReferralTemplates("Note", "Message"));
	}

	@Test
	void aTemplateThatDoesNotSayTheAvailabilityFailsNamingBothFiles() throws IOException {
		Files.writeString(dir.resolve("application-email.txt"),
				"Subject: S\n\nI'm based in Pune and can join\nimmediately.\n");

		assertThat(ApplicationEmailTemplate.load(dir, "Can join  immediately").body()).as("wrapped, other case")
			.contains("can join\nimmediately");
		assertThatThrownBy(() -> ApplicationEmailTemplate.load(dir, "can join in 30 days"))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining(dir.resolve("application-email.txt").toAbsolutePath().normalize().toString())
			.hasMessageContaining("availability \"can join in 30 days\"")
			.hasMessageContaining("'availability' in config/candidate-profile.yaml")
			.hasMessageContaining("config/templates/application-email.txt");
	}

	@Test
	void theExampleProfileAndTemplateAgreeOnTheAvailability() throws IOException {
		ApplicationEmailTemplate example = ApplicationEmailTemplate
			.parse(Files.readString(EXAMPLES.resolve(TemplateFiles.example("application-email.txt"))));

		String availability = TestProfiles.loadShipped().availability();
		assertThat(DraftChecks.says(
				Placeholders.fill(example.body(), java.util.Map.of(Placeholders.AVAILABILITY, availability)),
				availability))
			.isTrue();
		assertThat(example.subject() + example.body()).as("the city and availability come from the profile")
			.contains("{base_city}", "{availability}")
			.doesNotContain("Kochi", "can join immediately");
		assertThat(Files.readString(DraftTemplateTest.TEMPLATES.resolve(ApplicationEmailTemplate.FILE)))
			.as("the tests' template is the shipped example, placeholders and all")
			.isEqualTo(Files.readString(EXAMPLES.resolve(TemplateFiles.example(ApplicationEmailTemplate.FILE))));
		assertThat(ApplicationEmailTemplate.load(DraftTemplateTest.TEMPLATES, TestProfiles.load().availability()))
			.as("the tests' profile and template").isNotNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "application-email.txt", "referral-note.txt", "referral-message.txt" })
	void eachShippedExampleIsTheTestsTemplate(String name) throws IOException {
		assertThat(EXAMPLES.resolve(TemplateFiles.example(name))).as("config/templates/ ships the example")
			.hasSameTextualContentAs(DraftTemplateTest.TEMPLATES.resolve(name));
	}

}
