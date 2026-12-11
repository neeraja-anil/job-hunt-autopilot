package com.jobhunt.tracking.noresponse;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The No-response job is scheduled only when {@code jobhunt.scheduler.enabled} is true: the daily {@code local}
 * instance, as for Runs and retention. Under {@code dev} and in tests nothing is scheduled.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty("jobhunt.scheduler.enabled")
class NoResponseConfig {

	@Bean
	NoResponseScheduler noResponseScheduler(NoResponseJob job) {
		return new NoResponseScheduler(job);
	}

}
