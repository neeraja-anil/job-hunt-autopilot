package com.jobhunt.drafting.step;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.jobhunt.drafting.template.ApplicationEmailTemplate;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.internal.TestProfiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Startup fails when the application-email template does not say the profile's {@code availability} (story 23),
 * literally or through {@code {availability}}.
 */
class TemplateConfigTest {

	private static final CandidateProfile PROFILE = TestProfiles.load();

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(TemplateConfig.class)
		.withPropertyValues("jobhunt.templates.dir=src/test/resources/templates");

	@TempDir
	Path dir;

	@Test
	void theTestProfilesAvailabilityIsInTheTestTemplate() {
		runner.withBean(CandidateProfile.class, () -> PROFILE)
			.run(context -> assertThat(context).hasNotFailed().hasSingleBean(ApplicationEmailTemplate.class));
	}

	/** The placeholder row: the test template says {@code {availability}}, so any availability starts. */
	@Test
	void aTemplateWithTheAvailabilityPlaceholderStartsWithAnyAvailability() {
		runner.withBean(CandidateProfile.class, () -> available("can join in 30 days"))
			.run(context -> assertThat(context).hasNotFailed().hasSingleBean(ApplicationEmailTemplate.class));
	}

	/** The literal row: a template that says the profile's phrase word for word starts. */
	@Test
	void aTemplateThatSaysThePhraseLiterallyStarts() throws IOException {
		template("I'm based in Kochi, {location_line}, and can join immediately.");

		runner.withPropertyValues("jobhunt.templates.dir=" + dir)
			.withBean(CandidateProfile.class, () -> PROFILE)
			.run(context -> assertThat(context).hasNotFailed().hasSingleBean(ApplicationEmailTemplate.class));
	}

	/** The neither row: no phrase and no placeholder fails startup with the message naming both files. */
	@Test
	void anAvailabilityTheTemplateDoesNotSayFailsStartup() throws IOException {
		template("I'm based in {base_city}, {location_line}, and can join immediately.");

		runner.withPropertyValues("jobhunt.templates.dir=" + dir)
			.withBean(CandidateProfile.class, () -> available("can join in 30 days"))
			.run(context -> {
				assertThat(context).hasFailed();
				assertThat(context.getStartupFailure()).rootCause()
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("availability \"can join in 30 days\"")
					.hasMessageContaining("'availability' in config/candidate-profile.yaml")
					.hasMessageContaining("config/templates/application-email.txt")
					.hasMessageContaining("say it word for word or use the {availability} placeholder");
			});
	}

	private void template(String line) throws IOException {
		Files.writeString(dir.resolve(ApplicationEmailTemplate.FILE),
				"Subject: {role_title} at {company}, {availability}\n\nHi {first_name},\n\n" + line + "\n");
	}

	private static CandidateProfile available(String availability) {
		return new CandidateProfile(PROFILE.version(), PROFILE.facts(), PROFILE.searchTerms(), PROFILE.exclude(),
				PROFILE.experienceYears(), PROFILE.payFloorLpa(), PROFILE.locations(), PROFILE.thresholds(),
				PROFILE.keywordScoring(), PROFILE.signature(), PROFILE.ats(), availability);
	}

}
