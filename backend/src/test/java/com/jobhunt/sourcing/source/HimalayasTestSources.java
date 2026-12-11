package com.jobhunt.sourcing.source;

import java.time.Duration;

import com.jobhunt.platform.http.OutboundHttp;

/** Test-only access to the Himalayas adapter without its pause between requests, for integration tests. */
public final class HimalayasTestSources {

	private HimalayasTestSources() {
	}

	public static HimalayasJobSource withoutRequestGap(OutboundHttp http) {
		return new HimalayasJobSource(http, "", Duration.ZERO);
	}

}
