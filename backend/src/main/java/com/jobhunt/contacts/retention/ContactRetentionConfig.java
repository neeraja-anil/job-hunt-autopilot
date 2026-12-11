package com.jobhunt.contacts.retention;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * The daily contact retention job exists only when {@code jobhunt.scheduler.enabled} is true: the daily {@code local}
 * instance, as for Run retention. Under {@code dev} and in tests nothing is scheduled.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty("jobhunt.scheduler.enabled")
class ContactRetentionConfig {

	@Bean
	ContactRetentionScheduler contactRetentionScheduler(ContactRetention retention) {
		return new ContactRetentionScheduler(retention);
	}

}
