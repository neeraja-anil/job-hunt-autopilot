package com.jobhunt.drafting.step;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobhunt.drafting.template.ApplicationEmailTemplate;
import com.jobhunt.profile.CandidateProfile;
import com.jobhunt.profile.internal.TestProfiles;
import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Startup fails when the application-email template does not say the profile's {@code availability} (story 23). */
class TemplateConfigTest {

	private static final CandidateProfile PROFILE = TestProfiles.load();

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(TemplateConfig.class)
		.withPropertyValues("jobhunt.templates.dir=src/test/resources/templates");

	@Test
	void theTestProfilesAvailabilityIsInTheTestTemplate() {
		runner.withBean(CandidateProfile.class, () -> PROFILE)
			.run(context -> assertThat(context).hasNotFailed().hasSingleBean(ApplicationEmailTemplate.class));
	}

	@Test
	void anAvailabilityTheTemplateDoesNotSayFailsStartup() {
		runner.withBean(CandidateProfile.class, () -> available("can join in 30 days")).run(context -> {
			assertThat(context).hasFailed();
			assertThat(context.getStartupFailure()).rootCause()
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("availability \"can join in 30 days\"")
				.hasMessageContaining("'availability' in config/candidate-profile.yaml")
				.hasMessageContaining("config/templates/application-email.txt");
		});
	}

	private static CandidateProfile available(String availability) {
		return new CandidateProfile(PROFILE.version(), PROFILE.facts(), PROFILE.searchTerms(), PROFILE.exclude(),
				PROFILE.experienceYears(), PROFILE.payFloorLpa(), PROFILE.locations(), PROFILE.thresholds(),
				PROFILE.keywordScoring(), PROFILE.signature(), PROFILE.ats(), availability);
	}

}
