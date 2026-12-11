package com.jobhunt.sourcing.source;

import java.time.Duration;

import com.jobhunt.platform.http.OutboundHttp;

/** Test-only access to the Infopark adapter without its pause between requests, for integration tests. */
public final class InfoparkTestSources {

	private InfoparkTestSources() {
	}

	public static InfoparkJobSource withoutRequestGap(OutboundHttp http) {
		return new InfoparkJobSource(http, Duration.ZERO);
	}

}
