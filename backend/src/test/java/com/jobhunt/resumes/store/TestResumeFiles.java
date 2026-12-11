package com.jobhunt.resumes.store;

import java.nio.file.Path;

/** A {@link ResumeFiles} store in a test's own directory, for tests without Spring. */
public final class TestResumeFiles {

	private TestResumeFiles() {
	}

	public static ResumeFiles in(Path dir) {
		return new ResumeFiles(new ResumesProperties(dir.toString()));
	}

}
