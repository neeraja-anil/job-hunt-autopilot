package com.jobhunt.resumes.store;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

/**
 * The host defaults ({@code ../data/resumes}, {@code ../data/resumes-dev}) bind in a web application context, where
 * Spring's own {@code Path} conversion would refuse a path starting with {@code ../}.
 */
class ResumesPropertiesTest {

	@Test
	void aRelativeParentPathBindsInAWebContext() {
		new WebApplicationContextRunner().withUserConfiguration(ResumeFiles.class)
			.withPropertyValues("jobhunt.resumes.dir=../data/resumes")
			.run(context -> {
				assertThat(context).hasNotFailed();
				assertThat(context.getBean(ResumesProperties.class).path())
					.isEqualTo(Path.of("").toAbsolutePath().getParent().resolve("data/resumes"));
			});
	}

}
