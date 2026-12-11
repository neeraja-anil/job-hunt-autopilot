package com.jobhunt.pipeline.run;

import java.time.Clock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Scheduling exists only when {@code jobhunt.scheduler.enabled} is true: the daily {@code local} instance. Under
 * {@code dev} and in tests nothing is scheduled; {@code POST /api/runs} still works.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty("jobhunt.scheduler.enabled")
class SchedulerConfig {

	@Bean
	PipelineScheduler pipelineScheduler(RunExecutor runs, RunRetention retention, Clock clock) {
		return new PipelineScheduler(runs, retention, clock);
	}

}
