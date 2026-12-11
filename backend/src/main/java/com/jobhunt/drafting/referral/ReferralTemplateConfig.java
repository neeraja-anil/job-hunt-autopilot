package com.jobhunt.drafting.referral;

import java.nio.file.Path;

import com.jobhunt.drafting.template.ReferralTemplates;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The trusted referral templates, read once at startup from {@code jobhunt.templates.dir}; a missing file fails
 * startup. A bean, so tests can give others.
 */
@Configuration(proxyBeanMethods = false)
class ReferralTemplateConfig {

	/** A plain file-system path, relative to the working directory (not a Spring resource location). */
	@Bean
	ReferralTemplates referralTemplates(@Value("${jobhunt.templates.dir}") String dir) {
		return ReferralTemplates.load(Path.of(dir));
	}

}
