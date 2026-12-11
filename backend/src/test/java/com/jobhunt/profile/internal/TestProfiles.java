package com.jobhunt.profile.internal;

import java.nio.file.Path;

import com.jobhunt.profile.CandidateProfile;

/** The test candidate profile, {@code src/test/resources/candidate-profile.yaml}, for tests without Spring. */
public final class TestProfiles {

	public static final Path PATH = Path.of("src/test/resources/candidate-profile.yaml");

	private TestProfiles() {
	}

	public static CandidateProfile load() {
		return CandidateProfileLoader.load(PATH);
	}

	/**
	 * The committed example profile, {@code config/candidate-profile.example.yaml}, read from {@code backend/}; the
	 * user's own {@code config/candidate-profile.yaml} is not in git, so no test reads it.
	 */
	public static CandidateProfile loadShipped() {
		return CandidateProfileLoader.load(CandidateProfileLoaderTest.SHIPPED);
	}

}
