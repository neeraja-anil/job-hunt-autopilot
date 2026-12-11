package com.jobhunt.sourcing.source;

import java.time.Duration;
import java.util.List;

import com.jobhunt.platform.http.OutboundHttp;

/** Test-only access to the four ATS adapters without their pause between requests, for integration tests. */
public final class AtsTestSources {

	private AtsTestSources() {
	}

	public static GreenhouseJobSource greenhouse(OutboundHttp http) {
		return new GreenhouseJobSource(http, Duration.ZERO);
	}

	public static LeverJobSource lever(OutboundHttp http) {
		return new LeverJobSource(http, Duration.ZERO);
	}

	public static AshbyJobSource ashby(OutboundHttp http) {
		return new AshbyJobSource(http, Duration.ZERO);
	}

	public static WorkableJobSource workable(OutboundHttp http) {
		return new WorkableJobSource(http, Duration.ZERO);
	}

	public static List<AtsBoardSource> all(OutboundHttp http) {
		return List.of(greenhouse(http), lever(http), ashby(http), workable(http));
	}

}
