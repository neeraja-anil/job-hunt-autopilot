package com.jobhunt.platform;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The single source of "now" (AD-1). Code outside {@code platform} injects this {@link Clock} instead of
 * calling {@code Instant.now()} or {@code Clock.systemUTC()}, so tests can fix time.
 */
@Configuration(proxyBeanMethods = false)
class ClockConfig {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

}
