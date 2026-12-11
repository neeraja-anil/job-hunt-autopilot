package com.jobhunt.resumes.store;

import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code jobhunt.resumes}.
 * @param dir the directory holding the stored PDFs, created on the first upload; a relative path resolves against the
 * working directory. Bound as text and turned into a {@link Path} here: Spring's own {@code Path} conversion goes
 * through its resource loader, which refuses a path starting with {@code ../}, as the host default does.
 */
@ConfigurationProperties("jobhunt.resumes")
public record ResumesProperties(String dir) {

	public ResumesProperties {
		if (dir == null || dir.isBlank()) {
			throw new IllegalArgumentException("jobhunt.resumes.dir must be set");
		}
	}

	/** {@link #dir} as an absolute, normalized path. */
	public Path path() {
		return Path.of(dir).toAbsolutePath().normalize();
	}

}
