package com.jobhunt.drafting.step;

import java.nio.file.Path;

import com.jobhunt.drafting.template.ApplicationEmailTemplate;
import com.jobhunt.profile.CandidateProfile;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The trusted application-email template, read once at startup from {@code jobhunt.templates.dir}; a missing file, or
 * one whose body does not say the profile's {@code availability}, fails startup. A bean, so tests can give another.
 */
@Configuration(proxyBeanMethods = false)
class TemplateConfig {

	/** A plain file-system path, relative to the working directory (not a Spring resource location). */
	@Bean
	ApplicationEmailTemplate applicationEmailTemplate(@Value("${jobhunt.templates.dir}") String dir,
			CandidateProfile profile) {
		return ApplicationEmailTemplate.load(Path.of(dir), profile.availability());
	}

}
