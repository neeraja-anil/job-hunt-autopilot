package com.jobhunt.profile.internal;

import java.nio.file.Path;

import com.jobhunt.profile.CandidateProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Loads {@code jobhunt.profile.path} once, at startup, and publishes the immutable {@link CandidateProfile} bean. An
 * invalid file fails startup (AD-12). Editing the file takes effect on the next restart.
 */
@Configuration(proxyBeanMethods = false)
class ProfileConfiguration {

	private static final Logger log = LoggerFactory.getLogger(ProfileConfiguration.class);

	/** A plain file-system path, relative to the working directory (not a Spring resource location). */
	@Bean
	CandidateProfile candidateProfile(@Value("${jobhunt.profile.path}") String location) {
		Path path = Path.of(location);
		CandidateProfile profile = CandidateProfileLoader.load(path);
		log.info("Loaded candidate profile {} (version {}, {} search terms, {} facts, {} ATS keywords)",
				path.toAbsolutePath().normalize(), profile.version().substring(0, 12), profile.searchTerms().size(),
				profile.facts().size(), profile.ats().keywords().size());
		return profile;
	}

}
