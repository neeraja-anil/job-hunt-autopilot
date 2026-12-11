package com.jobhunt.pipeline.run;

import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.jobhunt.pipeline.RunStatus;

/**
 * A step's effect on its Run.
 * @param status the Run's status as far as this step goes: {@code SUCCESS}, {@code PARTIAL} or {@code FAILED}
 * @param error the Run error this step contributes, or {@code null}
 */
record StepResult(RunStatus status, String error) {

	static final StepResult SUCCESS = new StepResult(RunStatus.SUCCESS, null);

	StepResult {
		Objects.requireNonNull(status, "status");
		if (status == RunStatus.RUNNING) {
			throw new IllegalArgumentException("a step ends with a final status");
		}
	}

	/** Both steps folded into the Run's: the worse status, and both errors, this one's first. */
	StepResult then(StepResult next) {
		RunStatus worse = severity(status) >= severity(next.status) ? status : next.status;
		String errors = Stream.of(error, next.error)
			.filter(Objects::nonNull)
			.collect(Collectors.collectingAndThen(Collectors.joining("; "), joined -> joined.isEmpty() ? null : joined));
		return new StepResult(worse, errors);
	}

	private static int severity(RunStatus status) {
		return switch (status) {
			case SUCCESS -> 0;
			case PARTIAL -> 1;
			case FAILED, RUNNING -> 2;
		};
	}

}
