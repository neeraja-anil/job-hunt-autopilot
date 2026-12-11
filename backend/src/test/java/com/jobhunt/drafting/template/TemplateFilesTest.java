package com.jobhunt.drafting.template;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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

	@ParameterizedTest
	@ValueSource(strings = { "application-email.txt", "referral-note.txt", "referral-message.txt" })
	void eachShippedExampleIsTheTestsTemplate(String name) throws IOException {
		assertThat(EXAMPLES.resolve(TemplateFiles.example(name))).as("config/templates/ ships the example")
			.hasSameTextualContentAs(DraftTemplateTest.TEMPLATES.resolve(name));
	}

}
