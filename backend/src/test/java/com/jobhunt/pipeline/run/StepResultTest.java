package com.jobhunt.pipeline.run;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobhunt.pipeline.RunStatus;
import org.junit.jupiter.api.Test;

class StepResultTest {

	@Test
	void foldsToTheWorseStatusAndJoinsTheErrors() {
		StepResult partial = new StepResult(RunStatus.PARTIAL, "ANTHROPIC_API_KEY is not set");
		StepResult failed = new StepResult(RunStatus.FAILED, "Every source failed");

		assertThat(StepResult.SUCCESS.then(StepResult.SUCCESS)).isEqualTo(StepResult.SUCCESS);
		assertThat(StepResult.SUCCESS.then(partial)).isEqualTo(partial);
		assertThat(new StepResult(RunStatus.PARTIAL, null).then(StepResult.SUCCESS))
			.isEqualTo(new StepResult(RunStatus.PARTIAL, null));
		assertThat(failed.then(partial))
			.isEqualTo(new StepResult(RunStatus.FAILED, "Every source failed; ANTHROPIC_API_KEY is not set"));
		assertThat(partial.then(failed)).extracting(StepResult::status).isEqualTo(RunStatus.FAILED);
	}

}
